package org.scalajs.jsenv.selenium

import org.openqa.selenium._
import org.scalajs.jsenv._

import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{ConcurrentLinkedQueue, ExecutorService, Executors, TimeUnit}
import scala.annotation.tailrec
import scala.jdk.CollectionConverters._
import scala.concurrent.{ExecutionContext, ExecutionContextExecutorService, Future, blocking}
import scala.util.control.NonFatal
import scala.util.{Failure, Success, Try}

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
    }
  }

  final class JSException(val message0: String, val stack: Option[String] = None)
    extends Exception(message0 + stack.fold("")(s => s"\n" + s))

  private lazy val validator = RunConfig.Validator()
    .supportsInheritIO()
    .supportsOnOutputStream()
    .supportsEnv()

  def start(config: SeleniumConfig, input: Seq[Input], runConfig: RunConfig): JSRun =
    startInternal(config, input, runConfig, enableCom = false)(
      (driver, streams, materializer, serverHandle, biDiSession, executor) =>
        new BaseRun(driver, config, streams, materializer, serverHandle, biDiSession, executor),
      JSRun.failed
    )

  def startWithCom(config: SeleniumConfig, input: Seq[Input], runConfig: RunConfig, onMessage: String => Unit): JSComRun =
    startInternal(config, input, runConfig, enableCom = true)(
      (driver, streams, materializer, serverHandle, biDiSession, executor) =>
        new ComRun(driver, config, streams, materializer, serverHandle, biDiSession, onMessage, executor),
      JSComRun.failed
    )

  private type Ctor[T] =
    (WebDriver with JavascriptExecutor,
      OutputStreams.Streams,
      FileMaterializer,
      Option[DevServerPool.Handle],
      Option[BiDiSession],
      ExecutionContextExecutorService) => T

  private def startInternal[T](config: SeleniumConfig, input: Seq[Input], runConfig: RunConfig, enableCom: Boolean)(
    newRun: Ctor[T], failed: Throwable => T): T = {
    validator.validate(runConfig)

    val driverRef = new AtomicReference[Option[WebDriver with JavascriptExecutor]](None)
    val materializerRef = new AtomicReference[Option[FileMaterializer]](None)
    val devServerHandleRef = new AtomicReference[Option[DevServerPool.Handle]](None)
    val streamsRef = new AtomicReference[Option[OutputStreams.Streams]](None)
    val pollingEcRef = new AtomicReference[Option[ExecutionContextExecutorService]](None)
    val biDiSessionRef = new AtomicReference[Option[BiDiSession]](None)

    def cleanupOnFailure(): Unit = {
      biDiSessionRef.get().foreach(session => Try(session.close()))
      streamsRef.get().foreach(streams => Try(streams.close()))
      driverRef.get().foreach(driver => Try(driver.quit()))
      materializerRef.get().foreach(mat => Try(mat.close()))
      devServerHandleRef.get().foreach(handle => Try(handle.close()))
      pollingEcRef.get().foreach(exec => shutdownExecutor(exec))
    }

    Try {
      // Merge run-scoped aspects (env & logger) into a per-run effective config
      val mergedEnv = config.environmentVariables ++ runConfig.env // runConfig.env takes precedence
      // Adapt org.scalajs.logging.Logger to our internal Logger facade
      val adaptedLogger: Logger = new Logger {
        def info(msg: String): Unit = runConfig.logger.info(msg)

        def warn(msg: String): Unit = runConfig.logger.warn(msg)

        def error(msg: String): Unit = runConfig.logger.error(msg)

        def debug(msg: String): Unit = runConfig.logger.debug(msg)

        def trace(msg: String): Unit = runConfig.logger.debug(msg)
      }
      val effectiveConfig = config.copy(
        environmentVariables = mergedEnv,
        logger = adaptedLogger
      )
      effectiveConfig.logger.debug(s"Using Selenium driver provider: ${effectiveConfig.browser.driverProvider}")

      // Determine server configuration and setup materializer
      val (devServerHandleOpt, materializer) = effectiveConfig.moduleConfig.serverConfig match {
        case Server.Embedded(port) =>
          // Use embedded server with pooled lifecycle
          val outputDir = input.collectFirst {
            case Input.Script(path) => path.getParent
            case Input.ESModule(path) => path.getParent
          }.getOrElse(java.nio.file.Paths.get("."))

          val handle = DevServerPool.acquire(
            outputDir,
            effectiveConfig.moduleConfig.nodeModulesPath,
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
          effectiveConfig.logger.warn("HTTP server disabled - using file:// URLs with limited module support")
          val mat = new TempDirFileMaterializer()
          (None, mat)
      }

      materializerRef.set(Some(materializer))

      val pollingEc = ExecutionContext.fromExecutorService(newPollingExecutor())
      pollingEcRef.set(Some(pollingEc))

      // Create setup JS - will be handled specially in htmlPage to ensure it loads before ES modules
      val setupJsPath = JSSetup.setupFile(enableCom, Nil, effectiveConfig.moduleLoadingStrategy, effectiveConfig.timeoutConfig)

      val importMapTag: Option[String] = devServerHandleOpt.map { handle =>
        val resolver = effectiveConfig.moduleConfig.moduleResolver

        effectiveConfig.logger.info(s"Import map size: ${resolver.importMap.size}")

        // Inline the import map to avoid any fetch-ordering issues
        if (resolver.importMap.nonEmpty) {
          val json = resolver.generateImportMap(handle.url)
          effectiveConfig.logger.debug(s"Import map JSON (trimmed 2KB): ${json.take(2048)}")
          s"<script type='importmap'>$json</script>"
        } else ""
      }

      val page = materializer.materialize("scalajsRun.html", htmlPage(input, materializer, importMapTag, setupJsPath, effectiveConfig))
      effectiveConfig.logger.debug(s"Materialized HTML page at $page")

      val driver = effectiveConfig.browser.browser.createDriver(effectiveConfig.browser).asInstanceOf[WebDriver with JavascriptExecutor]
      driverRef.set(Some(driver))
      // Apply configured timeouts if possible
      Try {
        val tm = driver.manage().timeouts()
        tm.pageLoadTimeout(java.time.Duration.ofSeconds(effectiveConfig.timeoutConfig.page.toLong))
        tm.scriptTimeout(java.time.Duration.ofSeconds(effectiveConfig.timeoutConfig.script.toLong))
        effectiveConfig.timeoutConfig.implicitWait.foreach { seconds =>
          tm.implicitlyWait(java.time.Duration.ofSeconds(seconds.toLong))
        }
      } // Ignore timeout configuration failures
      val streams = OutputStreams.prepare(runConfig)
      streamsRef.set(Some(streams))

      val biDiSession = BiDiSupport.initialize(driver, effectiveConfig, streams)
      biDiSessionRef.set(biDiSession)

      driver.navigate().to(page)
      effectiveConfig.logger.info(s"Selenium navigated to test page: $page")

      newRun(driver, streams, materializer, devServerHandleRef.get(), biDiSession, pollingEc)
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
    val envScript = if (cfg.environmentVariables.nonEmpty) {
      val pairs = cfg.environmentVariables.map { case (k, v) =>
        val kk = Util.escapeJs(k)
        val vv = Util.escapeJs(v)
        s"window.__SCALAJS_ENV__ = window.__SCALAJS_ENV__ || {}; window.__SCALAJS_ENV__['$kk'] = '$vv';"
      }.mkString("\n        ")
      s"<script>\n        $pairs\n      </script>"
    } else ""

    val initScriptTag = cfg.initScript.fold("")(code => s"<script>\n      $code\n    </script>")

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
                                biDiSession: Option[BiDiSession],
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
      cleanup()
      outcome
    })(SeleniumRun.callbackEc)

    def close(): Unit = {
      stopFlag.set(true)
      cleanup()
    }

    private def cleanup(): Unit = {
      if (cleanedUp.compareAndSet(false, true)) {
        SeleniumRun.cleanup(driver, streams, materializer, devServerHandle, biDiSession, pollingEc)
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
      @tailrec
      def loop(): Unit = {
        if (!stopFlag.get() && !isInterfaceUp()) {
          pause()
          loop()
        }
      }

      loop()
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

      val errs = data.get("errors")
      if (!errs.isEmpty) {
        val first = errs.get(0)
        throw new JSException(s"JavaScript error: $first", None)
      }

      biDiSession.foreach { session =>
        session.drainScriptMessages().foreach(receivedMessage)
        session.drainJavaScriptErrors().headOption
          .foreach(error => throw new JSException(error.message, error.stackTrace))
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
                              biDiSession: Option[BiDiSession],
                              onMessage: String => Unit,
                              pollingEc: ExecutionContextExecutorService)
    extends BaseRun(driver, cfg, streams, materializer, devServerHandle, biDiSession, pollingEc) with JSComRun {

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
                      streams: OutputStreams.Streams,
                      materializer: FileMaterializer,
                      devServerHandle: Option[DevServerPool.Handle],
                      biDiSession: Option[BiDiSession],
                      executor: ExecutionContextExecutorService): Unit = {
    // Close BiDi session before quitting driver
    biDiSession.foreach(session => Try(session.close()))
    streams.close()
    materializer.close()
    // Always quit the driver to prevent browser leaks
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
