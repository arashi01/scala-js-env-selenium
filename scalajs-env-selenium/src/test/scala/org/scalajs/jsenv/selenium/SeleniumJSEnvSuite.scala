package org.scalajs.jsenv.selenium

import org.scalajs.jsenv.test.*

import org.junit.runner.RunWith

/**
 * Test suite for SeleniumJSEnv using the standard JSEnv test kit.
 * This validates our implementation against the JSEnv contract.
 */
@RunWith(classOf[JSEnvSuiteRunner])
class SeleniumJSEnvSuite extends JSEnvSuite(
  JSEnvSuiteConfig(SeleniumJSEnvSuite.createTestEnv())
    .withSupportsCommonJSModules(false) // Selenium/browsers cannot natively execute CommonJS modules
)

object SeleniumJSEnvSuite {
  /**
   * Creates a test JSEnv instance configured from environment variables
   * or using sensible defaults for CI environments.
   */
  def createTestEnv(): SeleniumJSEnv = {
    // Check environment for browser preference
    val browserName = sys.env.getOrElse("SJS_TEST_BROWSER", "firefox").toLowerCase

    val browser = browserName match {
      case "chrome" => Browser.Chrome
      case "edge" => Browser.Edge
      case "safari" => Browser.Safari
      case _ => Browser.Firefox
    }

    // Configure default timeouts for test environment
    import scala.concurrent.duration._
    val scriptTimeoutDuration = sys.env.get("SELENIUM_SCRIPT_TIMEOUT")
      .flatMap(s => scala.util.Try(s.toInt).toOption)
      .map(_.seconds)
      .getOrElse(30.seconds)

    val pageTimeoutDuration = sys.env.get("SELENIUM_PAGE_TIMEOUT")
      .flatMap(s => scala.util.Try(s.toInt).toOption)
      .map(_.seconds)
      .getOrElse(30.seconds)

    val scriptTimeout = math.max(1, math.ceil(scriptTimeoutDuration.toMillis / 1000.0).toInt)
    val pageTimeout = math.max(1, math.ceil(pageTimeoutDuration.toMillis / 1000.0).toInt)

    // Build configuration
    val config = SeleniumConfig(
      browser = BrowserConfig(
        browser = browser,
        headless = true,
        capabilities = BrowserCapabilities(
          arguments = Seq("--no-sandbox", "--disable-dev-shm-usage"))

      ),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.ESModule, // Default to ESModule for proper module support
        serverConfig = Server.Disabled // Keep simple for tests
      ),
      timeoutConfig = TimeoutConfig(
        script = scriptTimeout,
        page = pageTimeout
      ),
      minLogLevel = org.scalajs.logging.Level.Warn
    )

    SeleniumJSEnv(config)
  }
}
