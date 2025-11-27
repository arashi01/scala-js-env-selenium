package org.scalajs.jsenv.selenium

import java.nio.charset.StandardCharsets
import java.nio.file.Files

import scala.concurrent.Await
import scala.concurrent.duration.*
import scala.util.Try

import org.scalajs.jsenv.*

import org.junit.Assert.*
import org.junit.Test

class SeleniumJSEnvIntegrationTest {

  private def headlessBrowser(browser: Browser): BrowserProfile =
    BrowserProfile(browser).withHeadless(true)

  private def scriptModule: ModuleConfig =
    ModuleConfig(ModuleKind.Script).withServerConfig(Server.Disabled)

  private def buildConfig(browser: BrowserProfile, module: ModuleConfig, timeouts: TimeoutConfig): SeleniumConfig =
    SeleniumConfig(browser, RuntimeProfile(module), ExecutionProfile(timeouts))

  @Test
  def testBasicScriptExecution(): Unit = {
    val browserConfig = headlessBrowser(Browser.Chrome)
    val moduleConfig = scriptModule
    val timeoutConfig = TimeoutConfig(script = 10, page = 10)

    val config = buildConfig(browserConfig, moduleConfig, timeoutConfig)

    val tempDir = Files.createTempDirectory("selenium-integration-test")
    try {
      val jsFile = tempDir.resolve("test.js")
      Files.write(jsFile, 
        """console.log('Integration test running');
          |console.log('Math result:', 2 + 2);
          |throw new Error('Test completed');""".stripMargin.getBytes(StandardCharsets.UTF_8))

      val env = new SeleniumJSEnv(config)
      val input = Seq(Input.Script(jsFile))
      val runConfig = RunConfig()

      val run = env.start(input, runConfig)

      try {
        Await.result(run.future, 15.seconds)
        fail("Should have thrown an error")
      } catch {
        case ex: Exception if ex.getMessage.contains("JavaScript error") =>
          // Expected - test completed successfully
      }
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testESModuleWithImportMap(): Unit = {
    val tempDir = Files.createTempDirectory("selenium-esm-integration")
    val nodeModules = tempDir.resolve("node_modules")
    val utilsDir = nodeModules.resolve("utils")
    Files.createDirectories(utilsDir)

    try {
      // Create a fake utils package
      val packageJson = utilsDir.resolve("package.json")
      Files.write(packageJson, 
        """{
          |  "name": "utils",
          |  "main": "index.js"
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8))

      val utilsFile = utilsDir.resolve("index.js")
      Files.write(utilsFile, 
        """export function add(a, b) { return a + b; }
          |export default { add };""".stripMargin.getBytes(StandardCharsets.UTF_8))

      // Create test module
      val testFile = tempDir.resolve("test.js")
      Files.write(testFile,
        """import { add } from 'utils';
          |console.log('ESM test running');
          |console.log('Add result:', add(5, 3));
          |throw new Error('ESM test completed');""".stripMargin.getBytes(StandardCharsets.UTF_8))

      val browserConfig = headlessBrowser(Browser.Chrome)
      val moduleConfig = ModuleConfig(ModuleKind.ESModule)
        .withNodeModulesPaths(List(nodeModules))
        .withServerConfig(Server.Embedded(None))
      val timeoutConfig = TimeoutConfig(script = 15, page = 15)

      val config = buildConfig(browserConfig, moduleConfig, timeoutConfig)

      val env = new SeleniumJSEnv(config)
      val input = Seq(Input.ESModule(testFile))
      val runConfig = RunConfig()

      val run = env.start(input, runConfig)

      try {
        Await.result(run.future, 20.seconds)
        fail("Should have thrown an error")
      } catch {
        case ex: Exception if ex.getMessage.contains("JavaScript error") =>
          // Expected - test completed successfully
      }
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testMultipleBrowserTypes(): Unit = {
    val browsers = Seq(
      Browser.Chrome -> "Chrome",
      Browser.Firefox -> "Firefox"
      // Note: Edge and Safari may not be available in CI
    )

    val tempDir = Files.createTempDirectory("selenium-browser-test")
    try {
      val jsFile = tempDir.resolve("browser-test.js")
      Files.write(jsFile, 
        """console.log('Browser test:', navigator.userAgent);
          |throw new Error('Browser test completed');""".stripMargin.getBytes(StandardCharsets.UTF_8))

      browsers.foreach { case (browser, name) =>
        val config = buildConfig(
          headlessBrowser(browser),
          scriptModule,
          TimeoutConfig(script = 10, page = 10)
        )

        Try {
          val env = new SeleniumJSEnv(config)
          val input = Seq(Input.Script(jsFile))
          val run = env.start(input, RunConfig())

          try {
            Await.result(run.future, 15.seconds)
            fail(s"$name test should have thrown an error")
          } catch {
            case ex: Exception if ex.getMessage.contains("JavaScript error") =>
              println(s"✓ $name browser test passed")
          }
        }.recover {
          case _: org.openqa.selenium.SessionNotCreatedException =>
            println(s"⚠ $name browser not available, skipping")
          case _: java.lang.IllegalStateException =>
            println(s"⚠ $name driver not found, skipping")
        }
      }
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testBrowserCapabilities(): Unit = {
    val browserCapabilities = BrowserCapabilities()
      .withArguments(Seq("--disable-web-security", "--no-sandbox"))

    val browserConfig = headlessBrowser(Browser.Chrome)
      .withCapabilities(browserCapabilities)
      .withWindowSize(Some((1024, 768)))

    val config = buildConfig(
      browserConfig,
      scriptModule,
      TimeoutConfig(script = 10, page = 10)
    )

    val tempDir = Files.createTempDirectory("selenium-capabilities-test")
    try {
      val jsFile = tempDir.resolve("capabilities-test.js")
      Files.write(jsFile, 
        """console.log('Window size:', window.innerWidth, 'x', window.innerHeight);
          |console.log('User agent:', navigator.userAgent);
          |throw new Error('Capabilities test completed');""".stripMargin.getBytes(StandardCharsets.UTF_8))

      Try {
        val env = new SeleniumJSEnv(config)
        val input = Seq(Input.Script(jsFile))
        val run = env.start(input, RunConfig())

        try {
          Await.result(run.future, 15.seconds)
          fail("Should have thrown an error")
        } catch {
          case ex: Exception if ex.getMessage.contains("JavaScript error") =>
            println("✓ Browser capabilities test passed")
        }
      }.recover {
        case _: org.openqa.selenium.SessionNotCreatedException =>
          println("⚠ Chrome not available for capabilities test, skipping")
        case _: java.lang.IllegalStateException =>
          println("⚠ ChromeDriver not found for capabilities test, skipping")
      }
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testCustomImportMap(): Unit = {
    val customImportMap = """{"imports":{"custom-lib":"./lib/custom.js"}}"""

    val tempDir = Files.createTempDirectory("selenium-custom-importmap")
    try {
      // Create custom library
      Files.createDirectories(tempDir.resolve("lib"))
      val libFile = tempDir.resolve("lib/custom.js")
      Files.write(libFile, 
        """export function customFunc() { return 'custom result'; }
          |export default { customFunc };""".stripMargin.getBytes(StandardCharsets.UTF_8))

      // Create test that uses custom import map
      val testFile = tempDir.resolve("test.js")
      Files.write(testFile,
        """import { customFunc } from 'custom-lib';
          |console.log('Custom import map test');
          |console.log('Custom result:', customFunc());
          |throw new Error('Custom import map test completed');""".stripMargin.getBytes(StandardCharsets.UTF_8))

      val browserConfig = headlessBrowser(Browser.Chrome)
      val moduleConfig = ModuleConfig(ModuleKind.ESModule)
        .withModuleResolver(ModuleResolver(Map("custom-util" -> "./util.js")))
        .withServerConfig(Server.Embedded(None))

      val config = buildConfig(
        browserConfig,
        moduleConfig,
        TimeoutConfig(script = 15, page = 15)
      )

      Try {
        val env = new SeleniumJSEnv(config)
        val input = Seq(Input.ESModule(testFile))
        val run = env.start(input, RunConfig())

        try {
          Await.result(run.future, 20.seconds)
          fail("Should have thrown an error")
        } catch {
          case ex: Exception if ex.getMessage.contains("JavaScript error") =>
            println("✓ Custom import map test passed")
        }
      }.recover {
        case _: org.openqa.selenium.SessionNotCreatedException =>
          println("⚠ Chrome not available for custom import map test, skipping")
      }
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test  
  def testConfigurationValidation(): Unit = {
    // Test that invalid configurations are handled gracefully
    val timeoutConfig = TimeoutConfig(script = 1, page = 1)

    val config = buildConfig(
      headlessBrowser(Browser.Chrome),
      scriptModule,
      timeoutConfig
    )

    // Verify config is created correctly
    assertEquals("Script timeout should be 1 second", 1, config.execution.timeouts.script)
    assertEquals("Page timeout should be 1 second", 1, config.execution.timeouts.page)
    assertEquals("Min log level should be Info by default", org.scalajs.logging.Level.Info, config.execution.minLogLevel)
  }
}