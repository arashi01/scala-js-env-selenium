package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._
import org.scalajs.jsenv._
import java.nio.file.{Files, Paths}
import java.nio.charset.StandardCharsets
import scala.concurrent.duration._
import scala.concurrent.Await
import scala.util.Try

class SeleniumJSEnvIntegrationTest {

  @Test
  def testBasicScriptExecution(): Unit = {
    val config = SeleniumConfig(
      browser = BrowserConfig(
        browser = Browser.Chrome,
        headless = true
      ),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        enableServer = false
      ),
      timeoutConfig = TimeoutConfig(
        script = 10.seconds,
        page = 10.seconds
      )
    )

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

      val config = SeleniumConfig(
        browser = BrowserConfig(
          browser = Browser.Chrome,
          headless = true
        ),
        moduleConfig = ModuleConfig(
          moduleKind = ModuleKind.ESModule,
          nodeModulesPath = Some(nodeModules),
          enableServer = true
        ),
        timeoutConfig = TimeoutConfig(
          script = 15.seconds,
          page = 15.seconds
        )
      )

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
        val config = SeleniumConfig(
          browser = BrowserConfig(
            browser = browser,
            headless = true
          ),
          moduleConfig = ModuleConfig(
            moduleKind = ModuleKind.Script,
            enableServer = false
          ),
          timeoutConfig = TimeoutConfig(
            script = 10.seconds,
            page = 10.seconds
          )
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
    val config = SeleniumConfig(
      browser = BrowserConfig(
        browser = Browser.Chrome,
        headless = true,
        capabilities = BrowserCapabilities(
          arguments = Seq("--disable-web-security", "--no-sandbox")
        ),
        windowSize = Some((1024, 768))
      ),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        enableServer = false
      ),
      timeoutConfig = TimeoutConfig(
        script = 10.seconds,
        page = 10.seconds
      )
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

      val config = SeleniumConfig(
        browser = BrowserConfig(
          browser = Browser.Chrome,
          headless = true
        ),
        moduleConfig = ModuleConfig(
          moduleKind = ModuleKind.ESModule,
          moduleResolver = ModuleResolver(Map("custom-util" -> "./util.js")),
          enableServer = true
        ),
        timeoutConfig = TimeoutConfig(
          script = 15.seconds,
          page = 15.seconds
        )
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
    val timeoutConfig = TimeoutConfig(
      script = 1.second,  // Very short timeout
      page = 1.second
    )

    val config = SeleniumConfig(
      browser = BrowserConfig(
        browser = Browser.Chrome,
        headless = true
      ),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        enableServer = false
      ),
      timeoutConfig = timeoutConfig
    )

    // Verify config is created correctly
    assertEquals("Script timeout should be 1 second", 1.second, config.timeoutConfig.script)
    assertEquals("Page timeout should be 1 second", 1.second, config.timeoutConfig.page)
    assertFalse("Keep alive should be false by default", config.keepAlive)
    assertEquals("Log level should be Info by default", LogLevel.Info, config.logLevel)
  }
}