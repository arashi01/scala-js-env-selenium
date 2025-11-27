package org.scalajs.jsenv.selenium

import java.nio.file.{Files, Path}
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
import scala.concurrent.ExecutionContext
import scala.concurrent.ExecutionContextExecutorService
import scala.concurrent.Future
import scala.concurrent.blocking
import scala.jdk.CollectionConverters.*
import scala.util.Failure
import scala.util.Success
import scala.util.Try
import scala.util.control.NonFatal

import org.scalajs.jsenv.*
import org.scalajs.logging.Level as JSLevel
import org.scalajs.logging.Logger as JSLogger
import org.scalajs.logging.NullLogger as JSNullLogger

import org.openqa.selenium.*

private object SeleniumRun {
  private val pollingThreadCounter = new java.util.concurrent.atomic.AtomicInteger(0)

  private val callbackEc: ExecutionContext = ExecutionContext.global
  private val newline: String = System.lineSeparator()

  private def newPollingExecutor(): ExecutorService =
    Executors.newSingleThreadExecutor { (runnable: Runnable) =>
      val threadId = pollingThreadCounter.incrementAndGet()
      val thread = new Thread(runnable, s"selenium-jsenv-run-$threadId")
      thread.setDaemon(true)
      thread
    }

  object Registry {
    private val runs = new java.util.concurrent.ConcurrentHashMap[BaseRun, java.lang.Boolean]()
    private val shutdownHook = new Thread(() => cleanupAll(), "selenium-jsenv-emergency-shutdown")
    Try(Runtime.getRuntime.addShutdownHook(shutdownHook)) // Register emergency shutdown hook once

    private[SeleniumRun] def register(r: BaseRun): Unit = runs.put(r, java.lang.Boolean.TRUE)

    private[SeleniumRun] def unregister(r: BaseRun): Unit = runs.remove(r)

    def cleanupAll(): Unit = {
      runs.keySet().asScala.foreach(run => Try(run.close()))
      runs.clear()
      KeepAliveRegistry.cleanupAll()
    }
  }

  private object KeepAliveRegistry {
    private final case class Entry(driver: WebDriver, browserName: String)
    private val preservedDrivers = new ConcurrentLinkedQueue[Entry]()

    def register(driver: WebDriver, browserName: String, logger: JSLogger): Unit = {
      preservedDrivers.add(Entry(driver, browserName))
      logger.info(s"Execution keep-alive enabled — leaving $browserName WebDriver session open until SeleniumJSEnv shuts down.")
    }

    def cleanupAll(): Unit = {
      Iterator
        .continually(preservedDrivers.poll())
        .takeWhile(_ != null)
        .foreach { entry =>
          Try(entry.driver.quit()).recover {
            case t => System.err.println(s"Failed to close keep-alive ${entry.browserName} session: ${t.getMessage}")
          }
        }
    }
  }

  final class JSException(val message0: String, val stack: Option[String] = None)
    extends Exception(message0 + stack.fold("")(s => s"\n" + s))

  private lazy val validator = RunConfig.Validator()
    .supportsInheritIO()
    .supportsOnOutputStream()
    .supportsEnv()

  private def mergeLoggers(configLogger: JSLogger, runLogger: JSLogger): JSLogger = {
    val distinctActiveLoggers =
      List(configLogger, runLogger)
        .flatMap(logger => Option(logger))
        .filterNot(isNoOpLogger)
        .foldLeft(List.empty[JSLogger]) { (acc, logger) =>
          if (acc.exists(_ eq logger)) acc else acc :+ logger
        }

    distinctActiveLoggers match {
      case Nil => NoOpLogger
      case single :: Nil => single
      case head :: tail => new CompositeLogger(head, tail)
    }
  }

  private def isNoOpLogger(logger: JSLogger): Boolean =
    (logger eq null) || (logger eq NoOpLogger) || (logger eq JSNullLogger)

  private final class CompositeLogger(primary: JSLogger, others: List[JSLogger]) extends JSLogger {
    private val secondaries = others.filterNot(_ eq primary)

    override def log(level: JSLevel, message: => String): Unit = {
      val evaluated = message
      primary.log(level, evaluated)
      secondaries.foreach(_.log(level, evaluated))
    }

    override def trace(t: => Throwable): Unit = {
      val evaluated = t
      primary.trace(evaluated)
      secondaries.foreach(_.trace(evaluated))
    }

    override def time(title: String, nanos: Long): Unit = {
      primary.time(title, nanos)
      secondaries.foreach(_.time(title, nanos))
    }
  }

  def start(config: SeleniumConfig, input: Seq[Input], runConfig: RunConfig): JSRun =
    startInternal(config, input, runConfig, enableCom = false)(
      (driver, streams, materializer, serverHandle, executor) =>
        new BaseRun(driver, config, streams, materializer, serverHandle, executor),
      JSRun.failed
    )

  def startWithCom(config: SeleniumConfig, input: Seq[Input], runConfig: RunConfig, onMessage: String => Unit): JSComRun =
    startInternal(config, input, runConfig, enableCom = true)(
      (driver, streams, materializer, serverHandle, executor) =>
        new ComRun(driver, config, streams, materializer, serverHandle, onMessage, executor),
      JSComRun.failed
    )

  private type Ctor[T] =
    (WebDriver with JavascriptExecutor,
      OutputStreams.Streams,
      FileMaterializer,
      Option[DevServerPool.Handle],
      ExecutionContextExecutorService) => T

  private def startInternal[T](config: SeleniumConfig, input: Seq[Input], runConfig: RunConfig, enableCom: Boolean)(
    newRun: Ctor[T], failed: Throwable => T): T = {
    validator.validate(runConfig)

    val driverRef = new AtomicReference[Option[WebDriver with JavascriptExecutor]](None)
    val materializerRef = new AtomicReference[Option[FileMaterializer]](None)
    val devServerHandleRef = new AtomicReference[Option[DevServerPool.Handle]](None)
    val streamsRef = new AtomicReference[Option[OutputStreams.Streams]](None)
    val pollingEcRef = new AtomicReference[Option[ExecutionContextExecutorService]](None)

    def cleanupOnFailure(): Unit = {
      streamsRef.get().foreach(streams => Try(streams.close()))
      driverRef.get().foreach(driver => Try(driver.quit()))
      materializerRef.get().foreach(mat => Try(mat.close()))
      devServerHandleRef.get().foreach(handle => Try(handle.close()))
      pollingEcRef.get().foreach(exec => shutdownExecutor(exec))
    }

    Try {
      // Merge run-scoped aspects (env & logger) into a per-run effective config
      val mergedEnv = config.runtime.environmentVariables ++ runConfig.env // runConfig.env takes precedence
      val mergedLogger = mergeLoggers(config.logger, runConfig.logger)
      val filteredLogger = FilteringLogger(mergedLogger, config.execution.minLogLevel)
      LoggingConfig.configureDependencyLogging(filteredLogger, config.execution.httpLogLevel, config.execution.seleniumLogLevel)
      val effectiveRuntime = config.runtime.withEnvironmentVariables(mergedEnv)
      val effectiveConfig = config.copy(
        runtime = effectiveRuntime,
        logger = filteredLogger
      )
      if (effectiveConfig.execution.keepAlive) {
        val env = scala.sys.env
        val isCI = env.contains("CI") || env.contains("GITHUB_ACTIONS")
        val baseMsg = s"Execution keep-alive is enabled for ${effectiveConfig.browser.browser.name}."
        if (isCI)
          filteredLogger.warn(baseMsg + " CI-like environment variables detected; browsers will remain running until the build exits.")
        else
          filteredLogger.info(baseMsg + " Close the browser manually or call SeleniumJSEnv.close() to terminate it.")
      }
      effectiveConfig.logger.debug(s"Using Selenium driver provider: ${effectiveConfig.browser.driverProvider}")

      // Determine server configuration and setup materializer
      val (devServerHandleOpt, materializer) = effectiveConfig.runtime.module.serverConfig match {
        case Server.Embedded(port) =>
          // Use embedded server with pooled lifecycle
          val outputDir = input.collectFirst {
            case Input.Script(path) => path.getParent
            case Input.ESModule(path) => path.getParent
          }.getOrElse(java.nio.file.Paths.get("."))

          val handle = DevServerPool.acquire(
            outputDir,
            effectiveConfig.runtime.module.nodeModulesPaths,
            port,
            effectiveConfig.logger
          )
          devServerHandleRef.set(Some(handle))

          val webRoot = new java.net.URI("http", null, "localhost", handle.port, "/", null, null).toURL
          val mat = new ServerDirFileMaterializer(handle.server.getContentDir, webRoot)
          (Some(handle), mat)

        case Server.External(baseUrl) =>
          // Use external server - no lifecycle management needed
          effectiveConfig.logger.info(s"Using external server at $baseUrl")
          // For external servers, we still need a content directory for the materializer
          // but the server is user-managed
          val outputDir = input.collectFirst {
            case Input.Script(path) => path.getParent
            case Input.ESModule(path) => path.getParent
          }.getOrElse(java.nio.file.Paths.get("."))

          val webRoot = new java.net.URI(baseUrl).toURL
          val mat = new ServerDirFileMaterializer(outputDir, webRoot)
          (None, mat)

        case Server.Disabled =>
          // No server - use file:// URLs (limited ESM support)
          effectiveConfig.logger.warn("HTTP server disabled — using file:// URLs with limited ES module support. Consider enabling HTTP server for full functionality.")
          val (materializerRoot, deleteRoot) = effectiveConfig.runtime.module.materializedFileDirectory match {
            case Some(dir) =>
              Files.createDirectories(dir)
              (dir, false)
            case None =>
              val fallback = Files.createTempDirectory("selenium-materializer-")
              (fallback, true)
          }
          val mat = new TempDirFileMaterializer(materializerRoot, deleteRoot)
          (None, mat)
      }

      materializerRef.set(Some(materializer))

      val pollingEc = ExecutionContext.fromExecutorService(newPollingExecutor())
      pollingEcRef.set(Some(pollingEc))

      val setupJsPath = JSSetup.setupFile(
        enableCom,
        Nil,
        effectiveConfig.execution.moduleLoading,
        effectiveConfig.execution.timeouts
      )

      val importMapTag: Option[String] = devServerHandleOpt.map { handle =>
        val resolver = effectiveConfig.runtime.module.moduleResolver

        effectiveConfig.logger.info(s"ES module import map contains ${resolver.importMap.size} mapping(s)")

        // Inline the import map to avoid any fetch-ordering issues
        if (resolver.importMap.nonEmpty) {
          val json = resolver.generateImportMap(handle.url)
          effectiveConfig.logger.debug(s"Import map JSON (first 2KB): ${json.take(2048)}")
          s"<script type='importmap'>$json</script>"
        } else ""
      }

      val page = materializer.materialize("scalajsRun.html", htmlPage(input, materializer, importMapTag, setupJsPath, effectiveConfig))
      effectiveConfig.logger.debug(s"Materialised HTML test page at $page")

      effectiveConfig.logger.debug(s"Creating Selenium WebDriver for ${effectiveConfig.browser.browser.name}")
      val driver = effectiveConfig.browser.browser.createDriver(effectiveConfig.browser, effectiveConfig.logger).asInstanceOf[WebDriver with JavascriptExecutor]
      driverRef.set(Some(driver))
      effectiveConfig.logger.info(s"Selenium WebDriver created successfully: ${effectiveConfig.browser.browser.name}")
      
      // Apply configured timeouts if possible
      Try {
        val tm = driver.manage().timeouts()
        tm.pageLoadTimeout(java.time.Duration.ofSeconds(effectiveConfig.execution.timeouts.page.toLong))
        tm.scriptTimeout(java.time.Duration.ofSeconds(effectiveConfig.execution.timeouts.script.toLong))
        effectiveConfig.execution.timeouts.implicitWait.foreach { seconds =>
          tm.implicitlyWait(java.time.Duration.ofSeconds(seconds.toLong))
        }
        effectiveConfig.logger.debug(s"WebDriver timeouts configured: page=${effectiveConfig.execution.timeouts.page}s, script=${effectiveConfig.execution.timeouts.script}s" +
          effectiveConfig.execution.timeouts.implicitWait.fold("")(w => s", implicit=$w" + "s"))
      }.recover {
        case ex =>
          effectiveConfig.logger.warn(s"Failed to configure WebDriver timeouts: ${ex.getMessage}")
      }
      val streams = OutputStreams.prepare(runConfig)
      streamsRef.set(Some(streams))

      driver.navigate().to(page)
      effectiveConfig.logger.info(s"Selenium navigated to test page: $page")

      newRun(driver, streams, materializer, devServerHandleRef.get(), pollingEc)
    } match {
      case Success(result) => result
      case Failure(NonFatal(t)) =>
        cleanupOnFailure()
        failed(t)
      case Failure(t) =>
        cleanupOnFailure()
        throw t // Re-throw fatal errors
    }
  }

  private def htmlPage(fullInput: Seq[Input], materializer: FileMaterializer, importMapTag: Option[String],
                       setupJsPath: Path, cfg: SeleniumConfig): String = {
    // Check for unsupported input types
    fullInput.collectFirst { case _: Input.CommonJSModule => () }.foreach { _ =>
      throw new UnsupportedInputException(fullInput)
    }

    // Separate ES modules from regular scripts to control load order
    val (esModules, regularScripts) = fullInput.partition {
      case Input.ESModule(_) => true
      case _ => false
    }

    cfg.logger.debug(s"Loading ${regularScripts.size} script(s) and ${esModules.size} ES module(s)")

    // Create setup tag - MUST load before ES modules to provide window.__jsenv API
    val setupTag = makeTag(setupJsPath, "text/javascript", materializer)

    // Generate tags for regular scripts and ES modules
    val regularScriptTags = regularScripts.map {
      case Input.Script(path) => makeTag(path, "text/javascript", materializer)
      case other =>
        cfg.logger.error(s"Unsupported input type: ${other.getClass.getSimpleName}. SeleniumJSEnv only supports Script and ESModule inputs.")
        throw new UnsupportedInputException(fullInput)
    }

    val esModuleTags = esModules.map {
      case Input.ESModule(path) => makeTag(path, "module", materializer)
      case other =>
        cfg.logger.error(s"Unsupported input type: ${other.getClass.getSimpleName}. SeleniumJSEnv only supports Script and ESModule inputs.")
        throw new UnsupportedInputException(fullInput)
    }

    // Environment variables injection
    val envScript = if (cfg.runtime.environmentVariables.nonEmpty) {
      cfg.logger.debug(s"Injecting ${cfg.runtime.environmentVariables.size} environment variable(s) into test page")
      val pairs = cfg.runtime.environmentVariables.map { case (k, v) =>
        val kk = Util.escapeJs(k)
        val vv = Util.escapeJs(v)
        s"window.__SCALAJS_ENV__ = window.__SCALAJS_ENV__ || {}; window.__SCALAJS_ENV__['$kk'] = '$vv';"
      }.mkString("\n        ")
      s"<script>\n        $pairs\n      </script>"
    } else ""

    val initScriptTag = cfg.runtime.initScript.fold("") { code =>
      cfg.logger.debug(s"Including initialisation script (${code.length} bytes)")
      s"<script>\n      $code\n    </script>"
    }

    val head =
      s"""
         |  <head>
         |    <meta charset="UTF-8">
         |    ${importMapTag.getOrElse("")}
         |  </head>
         |""".stripMargin

    // CRITICAL ORDER:
    // 1. envScript - environment variables
    // 2. initScriptTag - initialization code
    // 3. setupTag - JSSetup providing window.__jsenv API
    // 4. regularScriptTags - regular scripts
    // 5. esModuleTags - ES modules (may have top-level imports that block)
    val bodyScripts = List(
      envScript,
      initScriptTag,
      setupTag,
      regularScriptTags.mkString("\n    "),
      esModuleTags.mkString("\n    ")
    ).filter(_.nonEmpty).mkString("\n    ")

    s"""
       |<html>
       |$head
       |  <body>
       |    $bodyScripts
       |  </body>
       |</html>
       |""".stripMargin
  }

  private def makeTag(path: Path, tpe: String, materializer: FileMaterializer): String = {
    val url = materializer.materialize(path)
    s"<script type='$tpe' src='$url'></script>"
  }

  private sealed class BaseRun(
                                driver: WebDriver with JavascriptExecutor,
                                cfg: SeleniumConfig,
                                streams: OutputStreams.Streams,
                                materializer: FileMaterializer,
                                devServerHandle: Option[DevServerPool.Handle],
                                pollingEc: ExecutionContextExecutorService) extends JSRun {

    private[this] val stopFlag = new java.util.concurrent.atomic.AtomicBoolean(false)

    private[this] val intf = "this.scalajsSeleniumInternalInterface"

    private[this] val cleanedUp = new java.util.concurrent.atomic.AtomicBoolean(false)

    SeleniumRun.Registry.register(this)

    private[this] val handler = Future {
      waitForInterface()
      pollLoop()
    }(pollingEc)

    val future: Future[Unit] = handler.transform((outcome: Try[Unit]) => {
      cleanup(forceDriverQuit = false)
      outcome
    })(SeleniumRun.callbackEc)

    def close(): Unit = {
      stopFlag.set(true)
      cleanup(forceDriverQuit = true)
    }

    private def cleanup(forceDriverQuit: Boolean): Unit = {
      if (cleanedUp.compareAndSet(false, true)) {
        val preserveDriver = cfg.execution.keepAlive && !forceDriverQuit
        SeleniumRun.cleanup(driver, cfg, streams, materializer, devServerHandle, pollingEc, preserveDriver)
        SeleniumRun.Registry.unregister(this)
      }
    }

    protected final val COMPLETE_TOKEN = "::scalajs::complete::"

    protected def sendAll(): Unit = ()

    protected def receivedMessage(msg: String): Unit = {
      if (msg == COMPLETE_TOKEN) stopFlag.set(true)
    }

    private final def isInterfaceUp(): Boolean =
      driver.executeScript(s"return !!$intf;").asInstanceOf[Boolean]

    private def waitForInterface(): Unit = {
      val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
      @tailrec
      def loop(): Unit = {
        if (!stopFlag.get()) {
          if (isInterfaceUp()) return

          checkSetupStatus().foreach { err =>
            throw new IllegalStateException(s"JavaScript setup failed before interface initialised: $err")
          }

          if (System.nanoTime() > deadlineNanos)
            throw new IllegalStateException("Timed out waiting for Selenium JS bridge initialisation")

          pause()
          loop()
        }
      }

      loop()
    }

    private def checkSetupStatus(): Option[String] = {
      val raw = driver.executeScript(
        "return window.__seleniumSetupStatus ? { ok: !!window.__seleniumSetupStatus.ok, error: window.__seleniumSetupStatus.error || null } : null;"
      )

      raw match {
        case map: java.util.Map[?, ?] @unchecked =>
          val okValue = Option(map.get("ok")).exists {
            case b: java.lang.Boolean => b.booleanValue()
            case other => other != null && other.toString == "true"
          }
          if (okValue) None
          else Some(Option(map.get("error")).map(_.toString).getOrElse("Unknown setup error"))
        case _ => None
      }
    }

    private def pollLoop(): Unit = {
      @tailrec
      def iterate(): Unit = {
        if (!stopFlag.get()) {
          fetchAndProcess()
          if (!stopFlag.get()) {
            pause()
            iterate()
          }
        }
      }

      iterate()
    }

    private def pause(): Unit = blocking {
      try Thread.sleep(50) catch {
        case _: InterruptedException => ()
      }
    }

    private final def fetchAndProcess(): Unit = {
      val data = driver
        .executeScript(s"return $intf.fetch();")
        .asInstanceOf[java.util.Map[String, java.util.List[String]]]

      data.get("consoleLog").forEach(consumer { msg =>
        cfg.logger.info(msg)
        streams.out.print(msg + newline)
      })
      data.get("consoleError").forEach(consumer { msg =>
        cfg.logger.error(msg)
        streams.err.print(msg + newline)
      })
      data.get("msgs").forEach(consumer(receivedMessage))

      val capturedErrors = Option(data.get("errors")).map(_.asScala.toList).getOrElse(Nil)
      if (capturedErrors.nonEmpty) {
        capturedErrors.foreach(err => cfg.logger.error(s"JavaScript error: $err"))
        if (cfg.execution.failOnJavaScriptErrors) {
          val first = capturedErrors.headOption.getOrElse("Unknown JavaScript error")
          throw new JSException(s"JavaScript error: $first", None)
        }
      }

      sendAll()
    }

    // No-op now; executor handled in future completion
  }

  private final class ComRun(
                              driver: WebDriver with JavascriptExecutor,
                              cfg: SeleniumConfig,
                              streams: OutputStreams.Streams,
                              materializer: FileMaterializer,
                              devServerHandle: Option[DevServerPool.Handle],
                              onMessage: String => Unit,
                              pollingEc: ExecutionContextExecutorService)
    extends BaseRun(driver, cfg, streams, materializer, devServerHandle, pollingEc) with JSComRun {

    private[this] val sendQueue = new ConcurrentLinkedQueue[String]

    def send(msg: String): Unit = sendQueue.offer(msg)

    override protected def receivedMessage(msg: String): Unit = {
      super.receivedMessage(msg)
      if (msg != COMPLETE_TOKEN) onMessage(msg)
    }

    @tailrec
    override protected def sendAll(): Unit = {
      val msg = sendQueue.poll()
      if (msg != null) {
        driver.executeScript(s"this.scalajsSeleniumInternalInterface.send(arguments[0]);", msg)
        sendAll()
      }
    }
  }

  private def cleanup(driver: WebDriver,
                      cfg: SeleniumConfig,
                      streams: OutputStreams.Streams,
                      materializer: FileMaterializer,
                      devServerHandle: Option[DevServerPool.Handle],
                      executor: ExecutionContextExecutorService,
                      preserveDriver: Boolean): Unit = {
    streams.close()
    materializer.close()
    if (preserveDriver)
      KeepAliveRegistry.register(driver, cfg.browser.browser.name, cfg.logger)
    else
      driver.quit()
    // Release the server handle (decrements ref count, may trigger cleanup)
    devServerHandle.foreach(handle => Try(handle.close()))
    shutdownExecutor(executor)
  }

  private def shutdownExecutor(executor: ExecutionContextExecutorService): Unit = {
    Try {
      executor.shutdown()
      // First wait for graceful termination
      if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
        // Force shutdown and wait again
        executor.shutdownNow()
        // Give forced tasks time to cancel
        if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
          // Log if tasks are still running but continue anyway
          System.err.println("Warning: ExecutorService did not terminate within timeout")
        }
      }
    }
    ()
  }

  private def consumer[A](f: A => Unit): java.util.function.Consumer[A] = (v: A) => f(v)

}
