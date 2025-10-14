package org.scalajs.jsenv.selenium

import org.openqa.selenium.WebDriver
import org.openqa.selenium.bidi.HasBiDi
import org.openqa.selenium.bidi.browsingcontext.NavigationInfo
import org.openqa.selenium.bidi.log.{ConsoleLogEntry, JavascriptLogEntry, LogLevel => BiDiLogLevel}
import org.openqa.selenium.bidi.module.{BrowsingContextInspector => SeleniumBrowsingContextInspector, LogInspector => SeleniumLogInspector, Network => SeleniumNetwork, Script => SeleniumScript}
import org.openqa.selenium.bidi.network.{BeforeRequestSent, FetchError, ResponseDetails}
import org.openqa.selenium.bidi.script.{ChannelValue, Message, RemoteValue}

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import java.util.Locale
import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.{Failure, Success, Try}

private[selenium] object BiDiSupport {

  private val ScalaJSMessageChannel = "__scalajs_send_message__"
  private val ScalaJSMessageBridge: String =
    """(channel) => {
      |  const global = typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : null);
      |  if (!global) {
      |    return;
      |  }
      |
      |  const safeChannel = typeof channel === 'function' ? channel : function noop() {};
      |
      |  global.__scalajs_send_message__ = function(message) {
      |    try {
      |      const payload = typeof message === 'string' ? message : JSON.stringify(message);
      |      safeChannel(payload);
      |    } catch (err) {
      |      if (typeof console !== 'undefined' && typeof console.warn === 'function') {
      |        console.warn('[SeleniumJSEnv][BiDi] Failed to deliver script message via channel', err);
      |      }
      |    }
      |  };
      |}
      |""".stripMargin

  private sealed trait CapabilityStatus {
    def isSupported: Boolean
  }

  private case object CapabilitySupported extends CapabilityStatus {
    val isSupported: Boolean = true
  }

  private final case class CapabilityPartial(note: String) extends CapabilityStatus {
    val isSupported: Boolean = true
  }

  private final case class CapabilityUnsupported(reason: String) extends CapabilityStatus {
    val isSupported: Boolean = false
  }

  private final case class BiDiFeatureMatrix(consoleLogs: CapabilityStatus,
                                             javaScriptExceptions: CapabilityStatus,
                                             networkEvents: CapabilityStatus,
                                             navigationEvents: CapabilityStatus,
                                             scriptEvents: CapabilityStatus,
                                             scriptMessaging: CapabilityStatus,
                                             preloadScripts: CapabilityStatus)

  private val chromiumMatrix = BiDiFeatureMatrix(
    consoleLogs = CapabilitySupported,
    javaScriptExceptions = CapabilitySupported,
    networkEvents = CapabilitySupported,
    navigationEvents = CapabilitySupported,
    scriptEvents = CapabilitySupported,
    scriptMessaging = CapabilitySupported,
    preloadScripts = CapabilitySupported
  )

  private val firefoxMatrix = BiDiFeatureMatrix(
    consoleLogs = CapabilitySupported,
    javaScriptExceptions = CapabilitySupported,
    networkEvents = CapabilitySupported,
    navigationEvents = CapabilityUnsupported("Firefox does not expose browsingContext.navigation events via Selenium's BiDi APIs yet"),
    scriptEvents = CapabilitySupported,
    scriptMessaging = CapabilitySupported,
    preloadScripts = CapabilitySupported
  )

  private val safariMatrix = {
    val message = "Safari does not have an implementation of WebDriver BiDi  is not available through Selenium"
    BiDiFeatureMatrix(
      consoleLogs = CapabilityUnsupported(message),
      javaScriptExceptions = CapabilityUnsupported(message),
      networkEvents = CapabilityUnsupported(message),
      navigationEvents = CapabilityUnsupported(message),
      scriptEvents = CapabilityUnsupported(message),
      scriptMessaging = CapabilityUnsupported(message),
      preloadScripts = CapabilityUnsupported(message)
    )
  }

  private def capabilityMatrixFor(browserConfig: BrowserConfig): BiDiFeatureMatrix = {
    canonicalBrowserKey(browserConfig) match {
      case "firefox" => firefoxMatrix
      case "safari" => safariMatrix
      case "edge" => chromiumMatrix
      case "chrome" => chromiumMatrix
      case "chromium" => chromiumMatrix
      case _ => chromiumMatrix
    }
  }

  private def canonicalBrowserKey(browserConfig: BrowserConfig): String = {
    val base = browserConfig.browser match {
      case Browser.Chrome => "chrome"
      case Browser.Edge => "edge"
      case Browser.Firefox => "firefox"
      case Browser.Safari => "safari"
      case Browser.Remote(_) =>
        browserConfig.capabilities.environment
          .get("browserName")
          .map(_.toLowerCase(Locale.ROOT))
          .getOrElse("remote")
    }

    base match {
      case "microsoftedge" | "msedge" => "edge"
      case "googlechrome" => "chrome"
      case other => other
    }
  }

  private def guardFeature(requested: Boolean,
                           status: CapabilityStatus,
                           featureLabel: String,
                           cfg: SeleniumConfig,
                           browserName: String): Boolean = {
    if (!requested) {
      false
    } else {
      status match {
        case CapabilitySupported => true
        case CapabilityPartial(note) =>
          cfg.logger.info(s"BiDi $featureLabel has limited support for $browserName: $note")
          true
        case CapabilityUnsupported(reason) =>
          cfg.logger.warn(s"BiDi $featureLabel not supported for $browserName: $reason")
          false
      }
    }
  }

  private[selenium] trait BiDiInspector extends AutoCloseable {
    def onConsoleEntry(consumer: ConsoleLogEntry => Unit): Unit

    def onJavaScriptLog(consumer: JavascriptLogEntry => Unit): Unit

    def onJavaScriptException(consumer: JavascriptLogEntry => Unit): Unit
  }

  private[selenium] trait NetworkModule extends AutoCloseable {
    def onBeforeRequestSent(consumer: BeforeRequestSent => Unit): Unit

    def onResponseStarted(consumer: ResponseDetails => Unit): Unit

    def onResponseCompleted(consumer: ResponseDetails => Unit): Unit

    def onFetchError(consumer: FetchError => Unit): Unit
  }

  private[selenium] trait NavigationModule extends AutoCloseable {
    def onNavigationStarted(consumer: NavigationInfo => Unit): Unit

    def onDomContentLoaded(consumer: NavigationInfo => Unit): Unit

    def onBrowsingContextLoaded(consumer: NavigationInfo => Unit): Unit

    def onNavigationCommitted(consumer: NavigationInfo => Unit): Unit

    def onNavigationAborted(consumer: NavigationInfo => Unit): Unit

    def onNavigationFailed(consumer: NavigationInfo => Unit): Unit
  }

  private[selenium] trait ScriptModule extends AutoCloseable {
    def addPreloadScript(functionDeclaration: String): String

    def addPreloadScript(functionDeclaration: String, arguments: java.util.List[ChannelValue]): String

    def removePreloadScript(id: String): Unit

    def onMessage(consumer: Message => Unit): Unit
  }

  private final class SeleniumBiDiInspector(driver: WebDriver) extends BiDiInspector {
    private val inspector = new SeleniumLogInspector(driver)

    def onConsoleEntry(consumer: ConsoleLogEntry => Unit): Unit =
      inspector.onConsoleEntry(javaConsumer(consumer))

    def onJavaScriptLog(consumer: JavascriptLogEntry => Unit): Unit =
      inspector.onJavaScriptLog(javaConsumer(consumer))

    def onJavaScriptException(consumer: JavascriptLogEntry => Unit): Unit =
      inspector.onJavaScriptException(javaConsumer(consumer))

    def close(): Unit = inspector.close()
  }

  private final class SeleniumNetworkModule(driver: WebDriver) extends NetworkModule {
    private val delegate = new SeleniumNetwork(driver)

    def onBeforeRequestSent(consumer: BeforeRequestSent => Unit): Unit =
      delegate.onBeforeRequestSent(javaConsumer(consumer))

    def onResponseStarted(consumer: ResponseDetails => Unit): Unit =
      delegate.onResponseStarted(javaConsumer(consumer))

    def onResponseCompleted(consumer: ResponseDetails => Unit): Unit =
      delegate.onResponseCompleted(javaConsumer(consumer))

    def onFetchError(consumer: FetchError => Unit): Unit =
      delegate.onFetchError(javaConsumer(consumer))

    def close(): Unit = delegate.close()
  }

  private final class SeleniumNavigationModule(driver: WebDriver) extends NavigationModule {
    private val delegate = new SeleniumBrowsingContextInspector(driver)

    def onNavigationStarted(consumer: NavigationInfo => Unit): Unit =
      delegate.onNavigationStarted(javaConsumer(consumer))

    def onDomContentLoaded(consumer: NavigationInfo => Unit): Unit =
      delegate.onDomContentLoaded(javaConsumer(consumer))

    def onBrowsingContextLoaded(consumer: NavigationInfo => Unit): Unit =
      delegate.onBrowsingContextLoaded(javaConsumer(consumer))

    def onNavigationCommitted(consumer: NavigationInfo => Unit): Unit =
      delegate.onNavigationCommitted(javaConsumer(consumer))

    def onNavigationAborted(consumer: NavigationInfo => Unit): Unit =
      delegate.onNavigationAborted(javaConsumer(consumer))

    def onNavigationFailed(consumer: NavigationInfo => Unit): Unit =
      delegate.onNavigationFailed(javaConsumer(consumer))

    def close(): Unit = delegate.close()
  }

  private final class SeleniumScriptModule(driver: WebDriver) extends ScriptModule {
    private val delegate = {
      val handles = Try(driver.getWindowHandles.asScala.toSet).getOrElse(Set.empty)
      if (handles.nonEmpty) new SeleniumScript(handles.asJava, driver)
      else new SeleniumScript(driver)
    }

    def addPreloadScript(functionDeclaration: String): String =
      delegate.addPreloadScript(functionDeclaration)

    def addPreloadScript(functionDeclaration: String, arguments: java.util.List[ChannelValue]): String =
      delegate.addPreloadScript(functionDeclaration, arguments)

    def removePreloadScript(id: String): Unit =
      delegate.removePreloadScript(id)

    def onMessage(consumer: Message => Unit): Unit =
      delegate.onMessage(javaConsumer(consumer))

    def close(): Unit = delegate.close()
  }

  object TestHooks {
    private val inspectorFactoryRef = new AtomicReference[Option[WebDriver => BiDiInspector]](None)
    private val networkFactoryRef = new AtomicReference[Option[WebDriver => NetworkModule]](None)
    private val navigationFactoryRef = new AtomicReference[Option[WebDriver => NavigationModule]](None)
    private val scriptFactoryRef = new AtomicReference[Option[WebDriver => ScriptModule]](None)
    private val availabilityOverride = new AtomicReference[Option[Boolean]](None)

    def withInspectorFactory[T](factory: WebDriver => BiDiInspector)(body: => T): T = {
      val previous = inspectorFactoryRef.getAndSet(Some(factory))
      try body
      finally inspectorFactoryRef.set(previous)
    }

    def withNetworkModuleFactory[T](factory: WebDriver => NetworkModule)(body: => T): T = {
      val previous = networkFactoryRef.getAndSet(Some(factory))
      try body
      finally networkFactoryRef.set(previous)
    }

    def withNavigationModuleFactory[T](factory: WebDriver => NavigationModule)(body: => T): T = {
      val previous = navigationFactoryRef.getAndSet(Some(factory))
      try body
      finally navigationFactoryRef.set(previous)
    }

    def withScriptModuleFactory[T](factory: WebDriver => ScriptModule)(body: => T): T = {
      val previous = scriptFactoryRef.getAndSet(Some(factory))
      try body
      finally scriptFactoryRef.set(previous)
    }

    def withBiDiAvailability[T](available: Boolean)(body: => T): T = {
      val previous = availabilityOverride.getAndSet(Some(available))
      try body
      finally availabilityOverride.set(previous)
    }

    private[selenium] def inspectorFactoryOverride: Option[WebDriver => BiDiInspector] = inspectorFactoryRef.get()

    private[selenium] def networkFactoryOverride: Option[WebDriver => NetworkModule] = networkFactoryRef.get()

    private[selenium] def navigationFactoryOverride: Option[WebDriver => NavigationModule] = navigationFactoryRef.get()

    private[selenium] def scriptFactoryOverride: Option[WebDriver => ScriptModule] = scriptFactoryRef.get()

    private[selenium] def biDiAvailabilityOverride: Option[Boolean] = availabilityOverride.get()
  }

  private def inspectorFor(driver: WebDriver): BiDiInspector =
    TestHooks.inspectorFactoryOverride.map(_(driver)).getOrElse(new SeleniumBiDiInspector(driver))

  private def networkModuleFor(driver: WebDriver): NetworkModule =
    TestHooks.networkFactoryOverride.map(_(driver)).getOrElse(new SeleniumNetworkModule(driver))

  private def navigationModuleFor(driver: WebDriver): NavigationModule =
    TestHooks.navigationFactoryOverride.map(_(driver)).getOrElse(new SeleniumNavigationModule(driver))

  private def scriptModuleFor(driver: WebDriver): ScriptModule =
    TestHooks.scriptFactoryOverride.map(_(driver)).getOrElse(new SeleniumScriptModule(driver))

  private def browserDisplayName(browserConfig: BrowserConfig): String = {
    val candidate = browserConfig.capabilities.environment.collectFirst {
      case (key, value) if key.equalsIgnoreCase("browserName") => value
    }
    candidate.getOrElse(browserConfig.browser.name)
  }

  private def isUnsupportedNavigationSubscription(err: Throwable): Boolean = {
    def messageContainsUnsupported(e: Throwable): Boolean = {
      val msg = Option(e.getMessage).map(_.toLowerCase(java.util.Locale.ROOT)).getOrElse("")
      msg.contains("not a valid event name") || msg.contains("does not support")
    }

    Iterator.iterate(err)(_.getCause).takeWhile(_ != null).exists(messageContainsUnsupported)
  }

  def initialize(driver: WebDriver,
                 cfg: SeleniumConfig,
                 streams: OutputStreams.Streams): Option[BiDiSession] = {
    if (!cfg.enableBiDi) {
      cfg.logger.debug("BiDi disabled in SeleniumConfig; skipping BiDi initialisation.")
      None
    } else driver match {
      case hasBiDi: HasBiDi =>
        val features = cfg.biDiConfig
        val wantsSomething =
          features.forwardConsoleLogs ||
            features.failOnJavaScriptErrors ||
            features.logNetworkEvents ||
            features.logNavigationEvents ||
            features.logScriptEvents ||
            features.captureScriptMessages ||
            features.preloadScripts.nonEmpty

        if (!wantsSomething) {
          cfg.logger.debug("BiDi enabled but no BiDi features requested; skipping wiring.")
          None
        } else {
          cfg.logger.info(
            s"Initialising Selenium BiDi observers (console=${features.forwardConsoleLogs}, failOnErrors=${features.failOnJavaScriptErrors}, network=${features.logNetworkEvents}, navigation=${features.logNavigationEvents}, scriptEvents=${features.logScriptEvents}, captureScriptMessages=${features.captureScriptMessages}, preloadScripts=${features.preloadScripts.nonEmpty})"
          )
          createSession(hasBiDi, cfg, streams, features)
        }
      case _ =>
        cfg.logger.warn("BiDi requested but WebDriver does not implement HasBiDi; falling back to JS bridge console/error handling.")
        None
    }
  }

  private[selenium] def createSession(hasBiDi: HasBiDi,
                                      cfg: SeleniumConfig,
                                      streams: OutputStreams.Streams,
                                      features: BiDiConfig): Option[BiDiSession] = {
    TestHooks.biDiAvailabilityOverride match {
      case Some(false) =>
        cfg.logger.warn("BiDi availability overridden to false; skipping BiDi observers.")
        return None
      case _ =>
        ()
    }

    val hasSession = TestHooks.biDiAvailabilityOverride match {
      case Some(true) => true
      case Some(false) => false
      case None => toScala(hasBiDi.maybeGetBiDi()).isDefined
    }

    if (!hasSession) {
      cfg.logger.warn("BiDi enabled but driver did not expose a websocket endpoint; skipping BiDi observers.")
      None
    } else {
      val driver = hasBiDi.asInstanceOf[WebDriver]
      val browserName = browserDisplayName(cfg.browser)
      val matrix = capabilityMatrixFor(cfg.browser)

      val forwardConsoleLogs = guardFeature(features.forwardConsoleLogs, matrix.consoleLogs, "console log forwarding", cfg, browserName)
      val failOnJavaScriptErrors = guardFeature(features.failOnJavaScriptErrors, matrix.javaScriptExceptions, "JavaScript error interception", cfg, browserName)
      val enableNetworkEvents = guardFeature(features.logNetworkEvents, matrix.networkEvents, "network event logging", cfg, browserName)
      val enableNavigationEvents = guardFeature(features.logNavigationEvents, matrix.navigationEvents, "navigation event logging", cfg, browserName)
      val enableScriptEvents = guardFeature(features.logScriptEvents, matrix.scriptEvents, "script event logging", cfg, browserName)
      val enableScriptMessages = guardFeature(features.captureScriptMessages, matrix.scriptMessaging, "script message capture", cfg, browserName)
      val preloadScriptsEnabled = guardFeature(features.preloadScripts.nonEmpty, matrix.preloadScripts, "preload scripts", cfg, browserName)
      val userPreloadScripts = if (preloadScriptsEnabled) features.preloadScripts else Seq.empty

      val needsScriptModule = enableScriptEvents || enableScriptMessages || userPreloadScripts.nonEmpty
      val anyFeatureEnabled =
        forwardConsoleLogs ||
          failOnJavaScriptErrors ||
          enableNetworkEvents ||
          enableNavigationEvents ||
          needsScriptModule

      if (!anyFeatureEnabled) {
        cfg.logger.info(s"BiDi features requested but unsupported for $browserName; skipping BiDi observers.")
        None
      } else {
        val inspector = inspectorFor(driver)
        val errorQueue = new ConcurrentLinkedQueue[BiDiSession.JavaScriptError]()
        val scriptQueue = new ConcurrentLinkedQueue[String]()
        val closers = scala.collection.mutable.ListBuffer[AutoCloseable](inspector)
        val onCloseActions = scala.collection.mutable.ListBuffer.empty[() => Unit]

        if (forwardConsoleLogs) {
          inspector.onConsoleEntry(entry => forwardConsoleEntry(entry, cfg.logger, streams))
          inspector.onJavaScriptLog(entry => forwardJavaScriptLog(entry, cfg.logger))
        }

        if (failOnJavaScriptErrors) {
          inspector.onJavaScriptException(entry => handleJavaScriptException(entry, cfg.logger, errorQueue))
        }

        if (enableNetworkEvents) {
          val networkModule = networkModuleFor(driver)
          closers += networkModule
          networkModule.onBeforeRequestSent(event => logNetworkBeforeRequest(event, cfg.logger))
          networkModule.onResponseStarted(event => logNetworkResponse("responseStarted", event, cfg.logger))
          networkModule.onResponseCompleted(event => logNetworkResponse("responseCompleted", event, cfg.logger))
          networkModule.onFetchError(event => logNetworkFetchError(event, cfg.logger))
        }

        if (enableNavigationEvents) {
          Try(navigationModuleFor(driver)) match {
            case Success(navigationModule) =>
              var registeredListeners = 0

              def register(stage: String)(body: NavigationModule => Unit): Unit = {
                Try(body(navigationModule)) match {
                  case Success(_) =>
                    registeredListeners += 1
                  case Failure(err) if isUnsupportedNavigationSubscription(err) =>
                    cfg.logger.info(
                      s"BiDi navigation event [$stage] not supported by $browserName; listener skipped."
                    )
                  case Failure(err) =>
                    cfg.logger.warn(
                      s"Failed to register BiDi navigation event listener [$stage]: ${err.getMessage}"
                    )
                }
              }

              register("navigationStarted")(_.onNavigationStarted(event => logNavigationEvent("navigationStarted", event, cfg.logger)))
              register("domContentLoaded")(_.onDomContentLoaded(event => logNavigationEvent("domContentLoaded", event, cfg.logger)))
              register("load")(_.onBrowsingContextLoaded(event => logNavigationEvent("load", event, cfg.logger)))
              register("navigationCommitted")(_.onNavigationCommitted(event => logNavigationEvent("navigationCommitted", event, cfg.logger)))
              register("navigationAborted")(_.onNavigationAborted(event => logNavigationEvent("navigationAborted", event, cfg.logger)))
              register("navigationFailed")(_.onNavigationFailed(event => logNavigationEvent("navigationFailed", event, cfg.logger)))

              if (registeredListeners > 0) {
                closers += navigationModule
              } else {
                Try(navigationModule.close())
                cfg.logger.info(
                  s"No BiDi navigation event listeners registered successfully for $browserName; navigation observers disabled."
                )
              }
            case Failure(err) =>
              cfg.logger.warn(s"Failed to initialise BiDi navigation module: ${err.getMessage}")
          }
        }

        if (needsScriptModule) {
          val scriptModule = scriptModuleFor(driver)
          closers += scriptModule

          val registeredPreloadIds = scala.collection.mutable.ListBuffer.empty[String]

          def registerPreload(functionDeclaration: String,
                              description: String,
                              arguments: Option[java.util.List[ChannelValue]] = None): Unit = {
            val normalized = normalisePreloadFunction(functionDeclaration)
            cfg.logger.debug(s"Registering BiDi preload script $description: ${previewSnippet(normalized)}")
            val result = arguments match {
              case Some(args) => Try(scriptModule.addPreloadScript(normalized, args))
              case None => Try(scriptModule.addPreloadScript(normalized))
            }
            result match {
              case Success(id) => registeredPreloadIds += id
              case Failure(err) =>
                cfg.logger.warn(s"Failed to register BiDi preload script $description: ${err.getMessage}")
            }
          }

          if (enableScriptMessages) {
            val channelArgs = java.util.Collections.singletonList(new ChannelValue(ScalaJSMessageChannel))
            registerPreload(ScalaJSMessageBridge, "[bridge]", Some(channelArgs))
          }

          if (userPreloadScripts.nonEmpty) {
            userPreloadScripts.zipWithIndex.foreach { case (code, idx) =>
              registerPreload(code, s"#${idx + 1}")
            }
          }

          if (registeredPreloadIds.nonEmpty) {
            onCloseActions += { () =>
              registeredPreloadIds.foreach { id =>
                Try(scriptModule.removePreloadScript(id)).failed.foreach { err =>
                  cfg.logger.warn(s"Failed to remove BiDi preload script [$id]: ${err.getMessage}")
                }
              }
            }
          }

          if (enableScriptEvents || enableScriptMessages) {
            scriptModule.onMessage { message =>
              if (enableScriptEvents) logScriptMessage(message, cfg.logger)
              if (enableScriptMessages) captureScalaJSMessage(message, scriptQueue)
            }
          }
        }

        Some(
          BiDiSession(
            closers = closers.toList,
            onClose = onCloseActions.toList,
            errorQueue = errorQueue,
            scriptQueue = scriptQueue,
            logger = cfg.logger
          )
        )
      }
    }
  }

  private def forwardConsoleEntry(entry: ConsoleLogEntry, logger: Logger, streams: OutputStreams.Streams): Unit = {
    val message = formatConsole(entry)
    logByLevel(entry.getLevel, message, logger)
    val target = Option(entry.getMethod).map(_.toLowerCase(java.util.Locale.ROOT))
    if (target.contains("error")) streams.err.println(message)
    else streams.out.println(message)
  }

  private def forwardJavaScriptLog(entry: JavascriptLogEntry, logger: Logger): Unit = {
    val message = formatJavaScript(entry)
    logByLevel(entry.getLevel, message, logger)
  }

  private def handleJavaScriptException(entry: JavascriptLogEntry,
                                        logger: Logger,
                                        queue: ConcurrentLinkedQueue[BiDiSession.JavaScriptError]): Unit = {
    val message = formatJavaScript(entry)
    logger.error(message)
    val stack = Option(entry.getStackTrace).map(_.toString)
    queue.offer(BiDiSession.JavaScriptError(entry.getText, stack))
  }

  private def logNetworkBeforeRequest(event: BeforeRequestSent, logger: Logger): Unit = {
    val request = Option(event.getRequest)
    val method = request.flatMap(r => Option(r.getMethod)).getOrElse("<unknown>")
    val url = request.flatMap(r => Option(r.getUrl)).getOrElse("<unknown>")
    val context = Option(event.getBrowsingContextId).getOrElse("<no-context>")
    logger.info(s"[BiDi.network.beforeRequestSent] $method $url (context=$context)")
  }

  private def logNetworkResponse(stage: String, event: ResponseDetails, logger: Logger): Unit = {
    val request = Option(event.getRequest)
    val method = request.flatMap(r => Option(r.getMethod)).getOrElse("<unknown>")
    val url = request.flatMap(r => Option(r.getUrl)).getOrElse("<unknown>")
    val response = Option(event.getResponseData)
    val status = response.map(_.getStatus).getOrElse(0)
    val statusText = response.flatMap(r => Option(r.getStatusText)).getOrElse("")
    val context = Option(event.getBrowsingContextId).getOrElse("<no-context>")
    logger.info(s"[BiDi.network.$stage] $method $url -> $status $statusText (context=$context)")
  }

  private def logNetworkFetchError(event: FetchError, logger: Logger): Unit = {
    val request = Option(event.getRequest)
    val method = request.flatMap(r => Option(r.getMethod)).getOrElse("<unknown>")
    val url = request.flatMap(r => Option(r.getUrl)).getOrElse("<unknown>")
    val context = Option(event.getBrowsingContextId).getOrElse("<no-context>")
    val errorText = Option(event.getErrorText).getOrElse("<no-details>")
    logger.warn(s"[BiDi.network.fetchError] $method $url (context=$context): $errorText")
  }

  private def logNavigationEvent(stage: String, info: NavigationInfo, logger: Logger): Unit = {
    val context = Option(info.getBrowsingContextId).getOrElse("<no-context>")
    val url = Option(info.getUrl).getOrElse("<unknown>")
    val navigationId = Option(info.getNavigationId).getOrElse("<no-nav>")
    logger.info(s"[BiDi.navigation.$stage] $url (context=$context, navigation=$navigationId)")
  }

  private def logScriptMessage(message: Message, logger: Logger): Unit = {
    val channel = Option(message.getChannel).getOrElse("<unknown>")
    val payload = messagePayloadAsString(message.getData)
    logger.info(s"[BiDi.script.message] channel=$channel payload=$payload")
  }

  private def captureScalaJSMessage(message: Message, queue: ConcurrentLinkedQueue[String]): Unit = {
    if (ScalaJSMessageChannel == message.getChannel) {
      val payload = messagePayloadAsString(message.getData)
      queue.offer(payload)
    }
  }

  private def normalisePreloadFunction(raw: String): String = {
    val trimmed = Option(raw).map(_.trim).getOrElse("")
    if (trimmed.isEmpty) "() => {}"
    else if (looksLikeFunction(trimmed)) trimmed
    else {
      val indented = trimmed.split('\n').mkString("\n  ")
      s"() => {\n  $indented\n}"
    }
  }

  private def looksLikeFunction(code: String): Boolean = {
    val lowered = code.dropWhile(_.isWhitespace)
    lowered.startsWith("function") ||
      lowered.startsWith("async function") ||
      lowered.startsWith("() =>") ||
      lowered.startsWith("async () =>") ||
      (lowered.startsWith("(") && lowered.contains("=>"))
  }

  private def previewSnippet(code: String, max: Int = 60): String = {
    val compact = code.replaceAll("\\s+", " ").trim
    if (compact.length <= max) compact else compact.take(max) + "…"
  }

  private def messagePayloadAsString(remoteValue: RemoteValue): String = {
    Option(remoteValue)
      .flatMap(rv => toScala(rv.getValue))
      .map(_.toString)
      .getOrElse(remoteValue match {
        case null => "<null>"
        case rv => rv.getType
      })
  }

  private def formatConsole(entry: ConsoleLogEntry): String = {
    val args = Option(entry.getArgs).map(_.asScala.toList).getOrElse(Nil).map(_.toString).mkString(", ")
    val prefix = "[console." + entry.getMethod + "] "
    if (args.isEmpty) prefix + entry.getText else prefix + entry.getText + " | args: " + args
  }

  private def formatJavaScript(entry: JavascriptLogEntry): String = {
    val base = "[javascript] " + entry.getText
    Option(entry.getStackTrace).fold(base)(stack => base + "\n" + stack.toString)
  }

  private[selenium] def logByLevel(level: BiDiLogLevel, message: String, logger: Logger): Unit = {
    def logDispatchByLevel: Map[BiDiLogLevel, (Logger, String) => Unit] = Map(
      BiDiLogLevel.DEBUG -> ((logger: Logger, msg: String) => logger.debug(msg)),
      BiDiLogLevel.INFO -> ((logger: Logger, msg: String) => logger.info(msg)),
      BiDiLogLevel.WARNING -> ((logger: Logger, msg: String) => logger.warn(msg)),
      BiDiLogLevel.ERROR -> ((logger: Logger, msg: String) => logger.error(msg))
    )
    Option(level).fold[Unit] {
      logger.debug("[BiDi:null] " + message)
    } { actualLevel =>
      val logAction = logDispatchByLevel
        .get(actualLevel)
        .map(handler => (msg: String) => handler(logger, msg))
        .getOrElse { (msg: String) => logger.debug(s"[BiDi:${actualLevel.name()}] $msg") }

      logAction(message)
    }
  }

  private def javaConsumer[A](f: A => Unit): Consumer[A] =
    new Consumer[A] {
      def accept(value: A): Unit = f(value)
    }

  private def toScala[A](optional: java.util.Optional[A]): Option[A] =
    if (optional.isPresent) Some(optional.get()) else None
}

private[selenium] final class BiDiSession private(closers: List[AutoCloseable],
                                                  onClose: List[() => Unit],
                                                  errorQueue: ConcurrentLinkedQueue[BiDiSession.JavaScriptError],
                                                  scriptQueue: ConcurrentLinkedQueue[String],
                                                  logger: Logger)
  extends AutoCloseable {

  def drainJavaScriptErrors(): List[BiDiSession.JavaScriptError] = {
    @tailrec
    def loop(acc: List[BiDiSession.JavaScriptError]): List[BiDiSession.JavaScriptError] = {
      val next = errorQueue.poll()
      if (next eq null) acc.reverse
      else loop(next :: acc)
    }

    loop(Nil)
  }

  def drainScriptMessages(): List[String] = {
    @tailrec
    def loop(acc: List[String]): List[String] = {
      val next = scriptQueue.poll()
      if (next eq null) acc.reverse
      else loop(next :: acc)
    }

    loop(Nil)
  }

  override def close(): Unit = {
    onClose.foreach { action =>
      Try(action()).failed.foreach(err => logger.warn("Failed to execute BiDi cleanup action: " + err.getMessage))
    }

    closers.reverse.foreach { closeable =>
      Try(closeable.close()).failed.foreach(err => logger.warn("Failed to close BiDi resource cleanly: " + err.getMessage))
    }
  }
}

private[selenium] object BiDiSession {
  final case class JavaScriptError(message: String, stackTrace: Option[String])

  def apply(inspector: BiDiSupport.BiDiInspector,
            queue: ConcurrentLinkedQueue[JavaScriptError],
            logger: Logger): BiDiSession =
    new BiDiSession(List(inspector), Nil, queue, new ConcurrentLinkedQueue[String](), logger)

  def apply(closers: List[AutoCloseable],
            onClose: List[() => Unit],
            errorQueue: ConcurrentLinkedQueue[JavaScriptError],
            scriptQueue: ConcurrentLinkedQueue[String],
            logger: Logger): BiDiSession =
    new BiDiSession(closers, onClose, errorQueue, scriptQueue, logger)
}
