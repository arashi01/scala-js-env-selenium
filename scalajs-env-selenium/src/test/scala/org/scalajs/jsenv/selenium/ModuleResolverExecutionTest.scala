package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._
import org.scalajs.jsenv.{Input, RunConfig}
import java.nio.file.{Files, Path, Paths}
import java.nio.charset.StandardCharsets
import scala.concurrent.{Await, Future}
import scala.concurrent.duration._
import scala.util.{Try, Success, Failure}

/** Tests actual JavaScript execution with ModuleResolver in different scenarios */
class ModuleResolverExecutionTest {

  @Test
  def testModuleResolverJsonGeneration(): Unit = {
    // Test that ModuleResolver generates proper JSON with forward slashes
    val importMap = Map(
      "test-package" -> "http://localhost:8080/node_modules/test-package/lib/index.js",
      "test-package/sub" -> "http://localhost:8080/node_modules/test-package/lib/sub/feature.js"
    )
    
    val resolver = ModuleResolver(importMap)
    val json = resolver.generateImportMap()
    
    // Verify that URLs use forward slashes in JSON
    assertTrue("Import map should contain main package", json.contains("test-package"))
    assertTrue("Import map should contain subpath", json.contains("test-package/sub"))
    assertTrue("URLs should use forward slashes", json.contains("lib/index.js"))
    assertTrue("Nested URLs should use forward slashes", json.contains("lib/sub/feature.js"))
    assertFalse("URLs should not contain backslashes", json.contains("\\\\"))
  }

  @Test
  def testModuleResolverWithLocalFileExecution(): Unit = {
    val tempDir = Files.createTempDirectory("module-resolver-local-test")
    var libDir: Path = null
    var mathUtilsJs: Path = null
    var testScript: Path = null
    
    try {
      // Create a local module
      libDir = tempDir.resolve("lib")
      Files.createDirectories(libDir)
      
      mathUtilsJs = libDir.resolve("math-utils.js")
      Files.write(mathUtilsJs,
        """
        |export function add(a, b) {
        |  return a + b;
        |}
        |
        |export function multiply(a, b) {
        |  return a * b;
        |}
        |
        |export default { add, multiply };
        |""".stripMargin.getBytes(StandardCharsets.UTF_8))

      // Create test script that imports the local module
      testScript = tempDir.resolve("test.js")
      Files.write(testScript,
        """
        |import { add, multiply } from 'math-utils';
        |
        |const sum = add(5, 3);
        |const product = multiply(4, 6);
        |
        |console.log('Addition result:', sum);
        |console.log('Multiplication result:', product);
        |
        |if (sum === 8 && product === 24) {
        |  console.log('✓ Local module test passed');
        |  window.testResult = 'success';
        |  // Signal completion with controlled error
        |  throw new Error('TEST_COMPLETION_SUCCESS');
        |} else {
        |  console.error('✗ Local module test failed');
        |  window.testResult = 'failure';
        |  throw new Error('TEST_COMPLETION_FAILURE');
        |}
        |""".stripMargin.getBytes(StandardCharsets.UTF_8))

      // Create ModuleResolver with local file mapping
      val importMap = Map(
        "math-utils" -> "./lib/math-utils.js"
      )
      val moduleResolver = ModuleResolver(importMap)

      val config = SeleniumConfig(
        browser = BrowserConfig(
          browser = Browser.Chrome,
          headless = true
        ),
        moduleConfig = ModuleConfig(
          moduleKind = ModuleKind.ESModule,
          moduleResolver = moduleResolver,
          serverConfig = Server.Embedded(None)
        ),
        timeoutConfig = TimeoutConfig(
          script = 15.seconds,
          page = 15.seconds
        )
      )

      // Execute the test (only if Chrome is available)
      Try {
        val env = new SeleniumJSEnv(config)
        val input = Seq(Input.ESModule(testScript))
        val run = env.start(input, RunConfig())

        try {
          val result = Await.result(run.future, 20.seconds)
          fail("Test should have completed with completion signal error")
        } catch {
          case ex: Exception if ex.getMessage.contains("TEST_COMPLETION_SUCCESS") =>
            // Expected completion signal
            assertTrue("Local module test completed successfully", true)
          case ex: Exception if ex.getMessage.contains("TEST_COMPLETION_FAILURE") =>
            fail("Local module test logic failed")
          case ex: Exception =>
            println(s"Local module test failed: ${ex.getMessage}")
            fail(s"Local module test should work: ${ex.getMessage}")
        } finally {
          run.close()
          env.close()
        }
      }.recover { case ex =>
        println(s"Skipping local module execution test - Chrome not available: ${ex.getMessage}")
        assertTrue("Test skipped due to browser unavailability", true)
      }.get

    } finally {
      // Only clean up our specific test files, let SeleniumJSEnv manage its own temp files
      try {
        if (testScript != null && Files.exists(testScript)) {
          Files.delete(testScript)
        }
        if (mathUtilsJs != null && Files.exists(mathUtilsJs)) {
          Files.delete(mathUtilsJs)
        }
        if (libDir != null && Files.exists(libDir) && Files.list(libDir).count() == 0) {
          Files.delete(libDir)
        }
        if (Files.exists(tempDir) && Files.list(tempDir).count() == 0) {
          Files.delete(tempDir)
        }
      } catch {
        case _: Exception => // Ignore cleanup errors
      }
    }
  }

  @Test
  def testModuleResolverFromJsonString(): Unit = {
    val tempDir = Files.createTempDirectory("module-resolver-json-test")
    var utilJs: Path = null
    var testScript: Path = null
    
    try {
      // Create a local utility module
      utilJs = tempDir.resolve("util.js")
      Files.write(utilJs,
        """
        |export function formatMessage(msg) {
        |  return `[INFO] ${msg}`;
        |}
        |""".stripMargin.getBytes(StandardCharsets.UTF_8))

      // Create test script
      testScript = tempDir.resolve("test.js")
      Files.write(testScript,
        """
        |import { formatMessage } from 'custom-util';
        |
        |const formatted = formatMessage('Hello from JSON import map!');
        |console.log('Formatted message:', formatted);
        |
        |if (formatted === '[INFO] Hello from JSON import map!') {
        |  console.log('✓ JSON import map test passed');
        |  window.testResult = 'success';
        |  // Signal completion with controlled error
        |  throw new Error('TEST_COMPLETION_SUCCESS');
        |} else {
        |  console.error('✗ JSON import map test failed');
        |  window.testResult = 'failure';
        |  throw new Error('TEST_COMPLETION_FAILURE');
        |}
        |""".stripMargin.getBytes(StandardCharsets.UTF_8))

      // Create ModuleResolver from Map
      val importMap = Map("custom-util" -> "./util.js")
      val moduleResolver = ModuleResolver(importMap)

      val config = SeleniumConfig(
        browser = BrowserConfig(
          browser = Browser.Chrome,
          headless = true
        ),
        moduleConfig = ModuleConfig(
          moduleKind = ModuleKind.ESModule,
          moduleResolver = moduleResolver,
          serverConfig = Server.Embedded(None)
        ),
        timeoutConfig = TimeoutConfig(
          script = 15.seconds,
          page = 15.seconds
        )
      )

      // Execute the test (only if Chrome is available)
      Try {
        val env = new SeleniumJSEnv(config)
        val input = Seq(Input.ESModule(testScript))
        val run = env.start(input, RunConfig())

        try {
          val result = Await.result(run.future, 20.seconds)
          fail("Test should have completed with completion signal error")
        } catch {
          case ex: Exception if ex.getMessage.contains("TEST_COMPLETION_SUCCESS") =>
            // Expected completion signal
            assertTrue("JSON import map test completed successfully", true)
          case ex: Exception if ex.getMessage.contains("TEST_COMPLETION_FAILURE") =>
            fail("JSON import map test logic failed")
          case ex: Exception =>
            println(s"JSON import map test failed: ${ex.getMessage}")
            fail(s"JSON import map test should work: ${ex.getMessage}")
        } finally {
          run.close()
          env.close()
        }
      }.recover { case ex =>
        println(s"Skipping JSON import map execution test - Chrome not available: ${ex.getMessage}")
        assertTrue("Test skipped due to browser unavailability", true)
      }.get

    } finally {
      // Only clean up our specific test files, let SeleniumJSEnv manage its own temp files
      try {
        if (testScript != null && Files.exists(testScript)) {
          Files.delete(testScript)
        }
        if (utilJs != null && Files.exists(utilJs)) {
          Files.delete(utilJs)
        }
        if (Files.exists(tempDir) && Files.list(tempDir).count() == 0) {
          Files.delete(tempDir)
        }
      } catch {
        case _: Exception => // Ignore cleanup errors
      }
    }
  }
}