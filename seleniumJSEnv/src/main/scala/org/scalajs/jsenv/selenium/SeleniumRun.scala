package org.scalajs.jsenv.selenium

import org.openqa.selenium._
import org.scalajs.jsenv._

import java.nio.file.Path
import java.util.concurrent.{ConcurrentLinkedQueue, ExecutorService, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicReference
import scala.annotation.tailrec
import scala.concurrent.{ExecutionContext, ExecutionContextExecutorService, Future}
import scala.concurrent.blocking
import scala.util.{Try, Success, Failure}
import scala.util.control.NonFatal
import scala.collection.JavaConverters._

private object SeleniumRun {
  private val pollingThreadCounter = new java.util.concurrent.atomic.AtomicInteger(0)

  private val callbackEc: ExecutionContext = ExecutionContext.global
  private val newline: String = System.lineSeparator()

  private def newPollingExecutor(): ExecutorService =
    Executors.newSingleThreadExecutor { runnable: Runnable =>
      val threadId = pollingThreadCounter.incrementAndGet()
      val thread = new Thread(runnable, s"selenium-jsenv-run-$threadId")
      thread.setDaemon(true)
      thread
    }

  object Registry {
    private val runs = new java.util.concurrent.ConcurrentHashMap[BaseRun, java.lang.Boolean]()

    def register(r: BaseRun): Unit = runs.put(r, java.lang.Boolean.TRUE)

    def unregister(r: BaseRun): Unit = runs.remove(r)

    def cleanupAll(): Unit = {
      runs.keySet().asScala.foreach(run => Try(run.close())) // Ignore any cleanup failures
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
      (driver, streams, materializer, server, biDiSession, executor) =>
        new BaseRun(driver, config, streams, materializer, server, biDiSession, executor),
      JSRun.failed _
    )

  def startWithCom(config: SeleniumConfig, input: Seq[Input], runConfig: RunConfig, onMessage: String => Unit): JSComRun =
    startInternal(config, input, runConfig, enableCom = true)(
      (driver, streams, materializer, server, biDiSession, executor) =>
        new ComRun(driver, config, streams, materializer, server, biDiSession, onMessage, executor),
      JSComRun.failed _
    )

  private type Ctor[T] = (WebDriver with JavascriptExecutor,
                          OutputStreams.Streams,
                          FileMaterializer,
                          Option[DevServer],
                          Option[BiDiSession],
                          ExecutionContextExecutorService) => T

  private def startInternal[T](config: SeleniumConfig, input: Seq[Input], runConfig: RunConfig, enableCom: Boolean)(
    newRun: Ctor[T], failed: Throwable => T): T = {
    validator.validate(runConfig)

    // Thread-safe resource tracking using AtomicReference
    val driverRef = new AtomicReference[Option[WebDriver with JavascriptExecutor]](None)
    val materializerRef = new AtomicReference[Option[FileMaterializer]](None)
    val devServerHandleRef = new AtomicReference[Option[DevServerManager.Handle]](None)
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
      val devServerOpt = if (effectiveConfig.moduleConfig.enableServer) {
        val outputDir = input.collectFirst { case Input.Script(path) => path.getParent; case Input.ESModule(path) => path.getParent }
          .getOrElse(java.nio.file.Paths.get("."))
        val handle = DevServerManager.start(
          outputDir,
          effectiveConfig.moduleConfig.nodeModulesPath,
          effectiveConfig.moduleConfig.serverPort,
          effectiveConfig.logger
        )
        devServerHandleRef.set(Some(handle))
        Some(handle.server)
      } else None

      val materializer: FileMaterializer = devServerOpt match {
        case Some(server) =>
          val webRoot = new java.net.URI("http", null, "localhost", server.getPort, "/", null, null).toURL
          new ServerDirFileMaterializer(server.getContentDir, webRoot)
        case None => new TempDirFileMaterializer()
      }
      materializerRef.set(Some(materializer))

      val pollingEc = ExecutionContext.fromExecutorService(newPollingExecutor())
      pollingEcRef.set(Some(pollingEc))

      // Create setup JS and inject environment variables/init script hooks
      val setupJsScript = Input.Script(JSSetup.setupFile(enableCom))
      val fullInput = setupJsScript +: input

      val importMapTag: Option[String] = devServerOpt.map { server =>
        val resolver = effectiveConfig.moduleConfig.moduleResolver
        val json = resolver.generateImportMap(server.getUrl)
        // Helpful diagnostics
        effectiveConfig.logger.info(s"Import map length: ${json.length}")
        effectiveConfig.logger.debug(s"Import map JSON (trimmed 1KB): ${json.take(1024)}")
        // Inline the import map to avoid any fetch-ordering issues
        s"<script type='importmap'>$json</script>"
      }

      val page = materializer.materialize("scalajsRun.html", htmlPage(fullInput, materializer, importMapTag, effectiveConfig))
      effectiveConfig.logger.debug(s"Materialized HTML page at $page")

      val driver = effectiveConfig.browser.browser.createDriver(effectiveConfig.browser).asInstanceOf[WebDriver with JavascriptExecutor]
      driverRef.set(Some(driver))
      // Apply configured timeouts if possible
      Try {
        val tm = driver.manage().timeouts()
        tm.pageLoadTimeout(java.time.Duration.ofMillis(effectiveConfig.timeoutConfig.page.toMillis))
        tm.scriptTimeout(java.time.Duration.ofMillis(effectiveConfig.timeoutConfig.script.toMillis))
        effectiveConfig.timeoutConfig.implicitWait.foreach { d =>
          tm.implicitlyWait(java.time.Duration.ofMillis(d.toMillis))
        }
      } // Ignore timeout configuration failures
      val streams = OutputStreams.prepare(runConfig)
      streamsRef.set(Some(streams))

      val biDiSession = BiDiSupport.initialize(driver, effectiveConfig, streams)
      biDiSessionRef.set(biDiSession)

      driver.navigate().to(page)
      effectiveConfig.logger.info(s"Selenium navigated to test page: $page")

      newRun(driver, streams, materializer, devServerOpt, biDiSession, pollingEc)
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

  private def htmlPage(fullInput: Seq[Input], materializer: FileMaterializer, importMapTag: Option[String], cfg: SeleniumConfig): String = {
    val usesDevServer = cfg.moduleConfig.enableServer
    
    // Check for unsupported input types
    fullInput.collectFirst { case _: Input.CommonJSModule => () }.foreach { _ =>
      throw new UnsupportedInputException(fullInput)
    }
    
    val tags = fullInput.map {
      case Input.Script(path) => makeTag(path, "text/javascript", materializer, usesDevServer)
      case Input.ESModule(path) => makeTag(path, "module", materializer, usesDevServer)
      case other =>
        cfg.logger.error(s"Unsupported input type: ${other.getClass.getSimpleName}. SeleniumJSEnv only supports Script and ESModule inputs.")
        throw new UnsupportedInputException(fullInput)
    }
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

   s"""
     |<html>
     |$head
     |  <body>
     |    $envScript
     |    $initScriptTag
     |    ${tags.mkString("\n    ")}
     |  </body>
     |</html>
     |""".stripMargin
  }

  private def makeTag(path: Path, tpe: String, materializer: FileMaterializer, usesDevServer: Boolean): String = {
    val url = materializer.materialize(path)
    s"<script type='$tpe' src='$url'></script>"
  }

  private sealed class BaseRun(
                                driver: WebDriver with JavascriptExecutor,
                                cfg: SeleniumConfig,
                                streams: OutputStreams.Streams,
                                materializer: FileMaterializer,
                                devServer: Option[DevServer],
                                biDiSession: Option[BiDiSession],
                                pollingEc: ExecutionContextExecutorService) extends JSRun {

    private val stopFlag = new java.util.concurrent.atomic.AtomicBoolean(false)

    private val intf = "this.scalajsSeleniumInternalInterface"

    SeleniumRun.Registry.register(this)

    private val handler = Future {
      waitForInterface()
      pollLoop()
    }(pollingEc)

    val future: Future[Unit] = handler.transform({ outcome: Try[Unit] =>
      SeleniumRun.cleanup(driver, streams, materializer, devServer, biDiSession, cfg.keepAlive, pollingEc)
      SeleniumRun.Registry.unregister(this)
      outcome
  })(SeleniumRun.callbackEc)

    def close(): Unit = stopFlag.set(true)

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
      try Thread.sleep(50) catch { case _: InterruptedException => () }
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
                              devServer: Option[DevServer],
                              biDiSession: Option[BiDiSession],
                              onMessage: String => Unit,
                              pollingEc: ExecutionContextExecutorService)
    extends BaseRun(driver, cfg, streams, materializer, devServer, biDiSession, pollingEc) with JSComRun {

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
                      devServer: Option[DevServer],
                      biDiSession: Option[BiDiSession],
                      keepAlive: Boolean,
                      executor: ExecutionContextExecutorService): Unit = {
    biDiSession.foreach(session => Try(session.close()))
    streams.close()
    materializer.close()
    if (!keepAlive || !driverSessionValid(driver)) driver.quit()
    devServer.foreach(_.close())
    shutdownExecutor(executor)
  }

  private def shutdownExecutor(executor: ExecutionContextExecutorService): Unit = {
    Try {
      executor.shutdown()
      if (!executor.awaitTermination(5, TimeUnit.SECONDS)) executor.shutdownNow()
    }
    ()
  }

  private def driverSessionValid(driver: WebDriver): Boolean =
    Try(driver.getWindowHandle).isSuccess

  private def consumer[A](f: A => Unit): java.util.function.Consumer[A] = (v: A) => f(v)

}
