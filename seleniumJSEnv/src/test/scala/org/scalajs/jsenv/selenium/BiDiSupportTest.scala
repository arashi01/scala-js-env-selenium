package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._
import org.junit.Assert.fail
import org.openqa.selenium.{JavascriptExecutor, WebDriver}

import BiDiSupport.TestHooks
import org.openqa.selenium.bidi.script.ChannelValue

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import scala.collection.mutable
import scala.concurrent.duration._

class BiDiSupportTest {

  @Test
  def initializeSkipsWhenDisabled(): Unit = {
    val logger = new RecordingLogger
    val cfg0 = baseConfig(logger)
    val disabledConfig = cfg0.copy(
      enableBiDi = false,
      browser = cfg0.browser.copy(enableBiDi = false),
      biDiConfig = BiDiConfig.Disabled
    )

    withDriver(disabledConfig) { (driver, streams) =>
      val session = BiDiSupport.initialize(driver, disabledConfig, streams.streams)
      assertTrue("BiDi session should be empty when disabled", session.isEmpty)
      assertTrue("No log entries should be recorded", logger.allMessages.isEmpty)
    }
  }

  @Test
  def initializeSkipsWhenNoFeaturesRequested(): Unit = {
    val logger = new RecordingLogger
    val cfg0 = baseConfig(logger)
    val config = cfg0.copy(biDiConfig = BiDiConfig.Disabled)

    withDriver(config) { (driver, streams) =>
      val sessionOpt = BiDiSupport.initialize(driver, config, streams.streams)
      assertTrue("Expected no BiDi session when no features requested", sessionOpt.isEmpty)
      assertTrue("No log entries expected", logger.allMessages.isEmpty)
    }
  }

  @Test
  def consoleEntriesForwardedToStreamsAndLogger(): Unit = {
    val logger = new RecordingLogger
    val cfg0 = baseConfig(logger)
    val config = cfg0.copy(
      biDiConfig = biDiConfig(forwardConsole = true, failOnErrors = false)
    )

    withInitializedSession(config) { (session, driver, streams) =>
      val executor = driver.asInstanceOf[JavascriptExecutor]

      executor.executeScript("console.log('hello from console');")
      executor.executeScript("console.error('explosion');")

      eventually("stdout should contain console.log output") {
        streams.stdout.toString("UTF-8").contains("hello from console")
      }

      eventually("stderr should contain console.error output") {
        streams.stderr.toString("UTF-8").contains("explosion")
      }

      eventually("info logger should capture console log") {
        logger.infos.exists(_.contains("hello from console"))
      }

      eventually("error logger should capture console error") {
        logger.errors.exists(_.contains("explosion"))
      }

    }
  }

  @Test
  def javascriptExceptionsAreQueuedAndRaise(): Unit = {
    val logger = new RecordingLogger
    val cfg0 = baseConfig(logger)
    val config = cfg0.copy(
      biDiConfig = biDiConfig(forwardConsole = false, failOnErrors = true)
    )

    withInitializedSession(config) { (session, driver, _) =>
      val executor = driver.asInstanceOf[JavascriptExecutor]
      executor.executeScript(
        """
          |window.setTimeout(function() {
          |  throw new Error('boom');
          |}, 0);
          |""".stripMargin
      )

      val errors = waitForResult("Expected JavaScript error to be queued") {
        val drained = session.drainJavaScriptErrors()
        if (drained.nonEmpty) Some(drained) else None
      }

      assertTrue("Should record at least one JavaScript error", errors.nonEmpty)
      assertTrue("Error message should mention boom", errors.head.message.contains("boom"))

    }
  }

  @Test
  def preloadScriptsAreWrappedAsFunctions(): Unit = {
    val logger = new RecordingLogger
    val cfg0 = baseConfig(logger)
    val preloadSnippets = Seq(
      "window.testPreload1 = 'wrapped';",
      "() => { window.testPreload2 = 'already-function'; }"
    )
    val config = cfg0.copy(
      biDiConfig = biDiConfig(preloadScripts = preloadSnippets)
    )

    val stub = new StubScriptModule

    TestHooks.withBiDiAvailability(true) {
      TestHooks.withScriptModuleFactory(_ => stub) {
        withDriver(config) { (driver, streams) =>
          val sessionOpt = BiDiSupport.initialize(driver, config, streams.streams)
          assertTrue("Expected BiDi session with preload scripts", sessionOpt.isDefined)
          try {
            assertEquals("Should register one preload entry per snippet", preloadSnippets.size, stub.addedScripts.size)
            assertTrue(
              "First preload script should be wrapped as arrow function",
              stub.addedScripts.head.trim.startsWith("() =>") && stub.addedScripts.head.contains("window.testPreload1")
            )
            assertTrue(
              "Existing function declarations should be preserved",
              stub.addedScripts(1).contains("window.testPreload2") && stub.addedScripts(1).trim.startsWith("() =>")
            )
          } finally {
            sessionOpt.foreach(_.close())
          }
        }
      }
    }

    assertEquals("All registered preload scripts should be removed on close", stub.addedScripts.size, stub.removedScripts.size)
  }

  @Test
  def preloadScriptsExecuteBeforePageScripts(): Unit = {
    val logger = new RecordingLogger
    val cfg0 = baseConfig(logger)
    val config = cfg0.copy(
      biDiConfig = biDiConfig(preloadScripts = Seq("window.preloadFlag = 'preload-ready';"))
    )

    withInitializedSession(config) { (_, driver, _) =>
      val executor = driver.asInstanceOf[JavascriptExecutor]
      val pageScript =
        """
          |<!DOCTYPE html>
          |<html>
          |  <head>
          |    <meta charset="utf-8" />
          |    <script>
          |      window.pageObservedPreload = typeof window.preloadFlag === 'undefined' ? null : window.preloadFlag;
          |    </script>
          |  </head>
          |  <body></body>
          |</html>
          |""".stripMargin
      val tempFile = Files.createTempFile("bidi-preload-test", ".html")
      try {
        Files.write(tempFile, pageScript.getBytes(StandardCharsets.UTF_8))
        val url = tempFile.toUri.toString
        driver.navigate().to(url)

        eventually("Preload script should set window.preloadFlag") {
          val value = executor.executeScript("return window.preloadFlag;")
          value == "preload-ready"
        }

        val observed = executor.executeScript("return window.pageObservedPreload;")
        assertEquals("Page script should observe preload flag", "preload-ready", observed)
      } finally {
        Files.deleteIfExists(tempFile)
      }
    }
  }

  private def withInitializedSession(config: SeleniumConfig)(
      body: (BiDiSession, WebDriver, CapturedStreams) => Unit): Unit = {
    withDriver(config) { (driver, streams) =>
      val sessionOpt = BiDiSupport.initialize(driver, config, streams.streams)
      assertTrue("Expected BiDi session", sessionOpt.isDefined)
      try body(sessionOpt.get, driver, streams)
      finally sessionOpt.foreach(_.close())
    }
  }

  private def withDriver[A](config: SeleniumConfig)(body: (WebDriver, CapturedStreams) => A): A = {
    val driver = config.browser.browser.createDriver(config.browser)
    val streams = captureStreams()
    try {
      driver.get("about:blank")
      body(driver, streams)
    } finally {
      driver.quit()
    }
  }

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
      script = 5.seconds,
      page = 5.seconds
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

  private def biDiConfig(forwardConsole: Boolean = false,
                         failOnErrors: Boolean = false,
                         logNetwork: Boolean = false,
                         logNavigation: Boolean = false,
                         logScript: Boolean = false,
                         captureMessages: Boolean = false,
                         preloadScripts: Seq[String] = Seq.empty): BiDiConfig =
    BiDiConfig(
      forwardConsoleLogs = forwardConsole,
      failOnJavaScriptErrors = failOnErrors,
      logNetworkEvents = logNetwork,
      logNavigationEvents = logNavigation,
      logScriptEvents = logScript,
      captureScriptMessages = captureMessages,
      preloadScripts = preloadScripts
    )

  private final class CapturedStreams(val streams: OutputStreams.Streams,
                                      val stdout: ByteArrayOutputStream,
                                      val stderr: ByteArrayOutputStream)

  private final class StubScriptModule extends BiDiSupport.ScriptModule {
    val addedScripts: mutable.ListBuffer[String] = mutable.ListBuffer.empty[String]
    val removedScripts: mutable.ListBuffer[String] = mutable.ListBuffer.empty[String]
    val addedWithArgs: mutable.ListBuffer[(String, java.util.List[ChannelValue])] = mutable.ListBuffer.empty

    def addPreloadScript(functionDeclaration: String): String = {
      addedScripts += functionDeclaration
      s"stub-preload-${addedScripts.size}"
    }

    def addPreloadScript(functionDeclaration: String, arguments: java.util.List[ChannelValue]): String = {
      addedScripts += functionDeclaration
      addedWithArgs += ((functionDeclaration, arguments))
      s"stub-preload-${addedScripts.size}"
    }

    def removePreloadScript(id: String): Unit = removedScripts += id

    def onMessage(consumer: org.openqa.selenium.bidi.script.Message => Unit): Unit = ()

    def close(): Unit = ()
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

  private def eventually(message: String,
                         timeout: FiniteDuration = 10.seconds,
                         interval: FiniteDuration = 100.millis)(condition: => Boolean): Unit = {
    val deadline = System.nanoTime() + timeout.toNanos
    var satisfied = condition
    while (!satisfied && System.nanoTime() < deadline) {
      Thread.sleep(interval.toMillis)
      satisfied = condition
    }
    assertTrue(message, satisfied)
  }

  private def waitForResult[T](message: String,
                               timeout: FiniteDuration = 10.seconds,
                               interval: FiniteDuration = 100.millis)(attempt: => Option[T]): T = {
    val deadline = System.nanoTime() + timeout.toNanos
    var result = attempt
    while (result.isEmpty && System.nanoTime() < deadline) {
      Thread.sleep(interval.toMillis)
      result = attempt
    }
    result.getOrElse(fail(message).asInstanceOf[T])
  }
}
