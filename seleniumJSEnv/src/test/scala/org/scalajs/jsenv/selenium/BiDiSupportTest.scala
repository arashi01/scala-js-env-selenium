package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._
import org.openqa.selenium.{By, WebDriver, WebElement}
import org.openqa.selenium.bidi.BiDi
import org.openqa.selenium.bidi.log.{ConsoleLogEntry, JavascriptLogEntry, LogLevel => BiDiLogLevel, StackTrace}
import org.openqa.selenium.logging.Logs

import java.io.{ByteArrayOutputStream, PrintStream}
import java.net.URL
import java.time.Duration
import java.util
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import scala.collection.mutable
import scala.concurrent.duration._

class BiDiSupportTest {

  @Test
  def initializeSkipsWhenDisabled(): Unit = {
    val logger = new RecordingLogger
    val captured = captureStreams()
    val config = baseConfig(logger).copy(enableBiDi = false)

    val session = BiDiSupport.initialize(new StubDriver, config, captured.streams)
    assertTrue("BiDi session should be empty when disabled", session.isEmpty)
    assertTrue("No log entries should be recorded", logger.allMessages.isEmpty)
  }

  @Test
  def initializeSkipsWhenNoFeaturesRequested(): Unit = {
    val logger = new RecordingLogger
    val captured = captureStreams()
    val config = baseConfig(logger).copy(
      enableBiDi = true,
      biDiConfig = biDiConfig(forwardConsole = false, failOnErrors = false)
    )

    val invoked = new AtomicBoolean(false)
    val session = BiDiSupport.TestHooks.withInspectorFactory { _ =>
      invoked.set(true)
      new CapturingInspector
    } {
      withBiDiAvailable {
        BiDiSupport.initialize(new StubDriver, config, captured.streams)
      }
    }

    assertTrue("Expected no BiDi session", session.isEmpty)
    assertFalse("Inspector factory should not be invoked when features disabled", invoked.get())
  }

  @Test
  def consoleEntriesForwardedToStreamsAndLogger(): Unit = {
    val logger = new RecordingLogger
    val captured = captureStreams()
    val config = baseConfig(logger).copy(
      enableBiDi = true,
      biDiConfig = biDiConfig(forwardConsole = true, failOnErrors = false)
    )

    val driver = new StubDriver
    val inspector = new CapturingInspector

    val maybeSession = withTestInspector(inspector) {
      withBiDiAvailable {
        BiDiSupport.initialize(driver, config, captured.streams)
      }
    }

    assertTrue("Expected BiDi session", maybeSession.isDefined)

    val consoleEntry = new ConsoleLogEntry(
      BiDiLogLevel.INFO,
      null,
      "hello from console",
      0L,
      "console",
      "log",
      null,
      null
    )
    inspector.emitConsole(consoleEntry)

    val outValue = captured.stdout.toString("UTF-8")
    assertTrue(outValue.contains("[console.log] hello from console"))
    assertTrue("stderr should stay empty", captured.stderr.toString("UTF-8").isEmpty)
    assertTrue("info level log expected", logger.infos.exists(_.contains("hello from console")))

    val errorEntry = new ConsoleLogEntry(
      BiDiLogLevel.ERROR,
      null,
      "explosion",
      0L,
      "console",
      "error",
      null,
      null
    )
    inspector.emitConsole(errorEntry)

    assertTrue("stderr should receive error", captured.stderr.toString("UTF-8").contains("explosion"))
    assertTrue("error log expected", logger.errors.exists(_.contains("explosion")))
  }

  @Test
  def javascriptExceptionsAreQueuedAndRaise(): Unit = {
    val logger = new RecordingLogger
    val captured = captureStreams()
    val config = baseConfig(logger).copy(
      enableBiDi = true,
      biDiConfig = biDiConfig(forwardConsole = false, failOnErrors = true)
    )

    val driver = new StubDriver
    val inspector = new CapturingInspector

    val session = withTestInspector(inspector) {
      withBiDiAvailable {
        BiDiSupport.initialize(driver, config, captured.streams)
      }
    }.getOrElse(sys.error("Expected session"))

    val entry = new JavascriptLogEntry(
      BiDiLogLevel.ERROR,
      null,
      "ReferenceError: missing",
      0L,
      "javascript",
      new StackTrace(Collections.emptyList())
    )
    inspector.emitException(entry)

    val errors = session.drainJavaScriptErrors()
    assertEquals(1, errors.size)
    assertEquals("ReferenceError: missing", errors.head.message)
    assertTrue("Stack trace should be present", errors.head.stackTrace.exists(_.contains("StackTrace")))

    assertTrue("Queue should drain", session.drainJavaScriptErrors().isEmpty)
    assertTrue("Error logger invoked", logger.errors.exists(_.contains("ReferenceError: missing")))
  }

  @Test
  def sessionCloseWarnsWhenInspectorFails(): Unit = {
    val logger = new RecordingLogger
    val inspector = new CapturingInspector
    inspector.failOnClose.set(true)
    val session = BiDiSession(inspector, new java.util.concurrent.ConcurrentLinkedQueue[BiDiSession.JavaScriptError](), logger)

    session.close()
    assertTrue("Warn log expected", logger.warnings.exists(_.contains("Failed to close")))
  }

  private def withTestInspector[A](inspector: CapturingInspector)(body: => A): A =
    BiDiSupport.TestHooks.withInspectorFactory(_ => inspector)(body)

  private def withBiDiAvailable[A](body: => A): A =
    BiDiSupport.TestHooks.withBiDiAvailability(true)(body)

  private def captureStreams(): CapturedStreams = {
    val stdout = new ByteArrayOutputStream()
    val stderr = new ByteArrayOutputStream()
    new CapturedStreams(new OutputStreams.Streams(new PrintStream(stdout), new PrintStream(stderr)), stdout, stderr)
  }

  private def baseConfig(logger: Logger): SeleniumConfig = {
    val browserCfg = BrowserConfig(
      browser = Browser.Chrome,
      headless = true,
      enableBiDi = true
    )
    val moduleCfg = ModuleConfig(
      moduleKind = ModuleKind.Script,
      enableServer = false
    )
    val timeoutCfg = TimeoutConfig(
      script = 1.second,
      page = 1.second
    )
    SeleniumConfig(
      browser = browserCfg,
      moduleConfig = moduleCfg,
      timeoutConfig = timeoutCfg,
      keepAlive = false,
      enableBiDi = true,
      biDiConfig = biDiConfig(forwardConsole = true, failOnErrors = true),
      logger = logger
    )
  }

  private def biDiConfig(forwardConsole: Boolean, failOnErrors: Boolean): BiDiConfig =
    BiDiConfig(
      forwardConsoleLogs = forwardConsole,
      failOnJavaScriptErrors = failOnErrors,
      logNetworkEvents = false,
      logNavigationEvents = false,
      logScriptEvents = false,
      captureScriptMessages = false,
      preloadScripts = Seq.empty
    )

  private final class CapturedStreams(val streams: OutputStreams.Streams,
                                      val stdout: ByteArrayOutputStream,
                                      val stderr: ByteArrayOutputStream)

  private final class CapturingInspector extends BiDiSupport.BiDiInspector {
    private var consoleHandler: ConsoleLogEntry => Unit = _
    private var jsHandler: JavascriptLogEntry => Unit = _
    private var exceptionHandler: JavascriptLogEntry => Unit = _
    val failOnClose: AtomicBoolean = new AtomicBoolean(false)

    def onConsoleEntry(consumer: ConsoleLogEntry => Unit): Unit = consoleHandler = consumer
    def onJavaScriptLog(consumer: JavascriptLogEntry => Unit): Unit = jsHandler = consumer
    def onJavaScriptException(consumer: JavascriptLogEntry => Unit): Unit = exceptionHandler = consumer

    def emitConsole(entry: ConsoleLogEntry): Unit = consoleHandler(entry)
    def emitJavaScript(entry: JavascriptLogEntry): Unit = jsHandler(entry)
    def emitException(entry: JavascriptLogEntry): Unit = exceptionHandler(entry)

    def close(): Unit = {
      if (failOnClose.get()) throw new RuntimeException("boom")
    }
  }

  private final class RecordingLogger extends Logger {
    private val infosBuf = mutable.ListBuffer.empty[String]
    private val warningsBuf = mutable.ListBuffer.empty[String]
    private val errorsBuf = mutable.ListBuffer.empty[String]

    def info(msg: String): Unit = infosBuf += msg
    def warn(msg: String): Unit = warningsBuf += msg
    def error(msg: String): Unit = errorsBuf += msg
    def debug(msg: String): Unit = ()
    def trace(msg: String): Unit = ()

    def infos: List[String] = infosBuf.toList
    def warnings: List[String] = warningsBuf.toList
    def errors: List[String] = errorsBuf.toList
    def allMessages: List[String] = infos ++ warnings ++ errors
  }

  private final class StubDriver extends WebDriver with org.openqa.selenium.JavascriptExecutor with org.openqa.selenium.bidi.HasBiDi {
    def maybeGetBiDi(): java.util.Optional[BiDi] = java.util.Optional.empty()

    def get(url: String): Unit = ()
    def getCurrentUrl(): String = ""
    def getTitle(): String = ""
    def findElements(by: By): util.List[WebElement] = Collections.emptyList()
    def findElement(by: By): WebElement = throw new UnsupportedOperationException("findElement")
    def getPageSource(): String = ""
    def close(): Unit = ()
    def quit(): Unit = ()
    def getWindowHandles(): util.Set[String] = Collections.emptySet()
    def getWindowHandle(): String = ""

    def switchTo(): WebDriver.TargetLocator = new WebDriver.TargetLocator {
      def frame(index: Int): WebDriver = StubDriver.this
      def frame(name: String): WebDriver = StubDriver.this
      def frame(frameElement: WebElement): WebDriver = StubDriver.this
      def parentFrame(): WebDriver = StubDriver.this
      def window(name: String): WebDriver = StubDriver.this
      def defaultContent(): WebDriver = StubDriver.this
      def activeElement(): WebElement = throw new UnsupportedOperationException("activeElement")
      def alert(): org.openqa.selenium.Alert = throw new UnsupportedOperationException("alert")
      def newWindow(typeHint: org.openqa.selenium.WindowType): WebDriver = StubDriver.this
    }

    def navigate(): WebDriver.Navigation = new WebDriver.Navigation {
      def back(): Unit = ()
      def forward(): Unit = ()
      def to(url: String): Unit = ()
      def to(url: URL): Unit = ()
      def refresh(): Unit = ()
    }

    def manage(): WebDriver.Options = new WebDriver.Options {
      def addCookie(cookie: org.openqa.selenium.Cookie): Unit = ()
      def deleteCookieNamed(name: String): Unit = ()
      def deleteCookie(cookie: org.openqa.selenium.Cookie): Unit = ()
      def deleteAllCookies(): Unit = ()
      def getCookies(): util.Set[org.openqa.selenium.Cookie] = Collections.emptySet()
      def getCookieNamed(name: String): org.openqa.selenium.Cookie = null
      def timeouts(): WebDriver.Timeouts = new WebDriver.Timeouts {
        def implicitlyWait(duration: Duration): WebDriver.Timeouts = this
        def scriptTimeout(duration: Duration): WebDriver.Timeouts = this
        def pageLoadTimeout(duration: Duration): WebDriver.Timeouts = this
      }
      def window(): WebDriver.Window = new WebDriver.Window {
        def getSize(): org.openqa.selenium.Dimension = new org.openqa.selenium.Dimension(800, 600)
        def setSize(targetSize: org.openqa.selenium.Dimension): Unit = ()
        def getPosition(): org.openqa.selenium.Point = new org.openqa.selenium.Point(0, 0)
        def setPosition(targetPosition: org.openqa.selenium.Point): Unit = ()
        def maximize(): Unit = ()
        def minimize(): Unit = ()
        def fullscreen(): Unit = ()
      }
      def logs(): Logs = new Logs {
        def get(logType: String): org.openqa.selenium.logging.LogEntries = new org.openqa.selenium.logging.LogEntries(Collections.emptyList())
        def getAvailableLogTypes(): util.Set[String] = Collections.emptySet()
      }
    }

    def executeScript(script: String, args: AnyRef*): AnyRef = null
    def executeAsyncScript(script: String, args: AnyRef*): AnyRef = null
  }
}
