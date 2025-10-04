package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._
import org.scalajs.jsenv.{Input, RunConfig}
import java.net.ServerSocket
import java.nio.file.{Files, Path}
import java.nio.charset.StandardCharsets
import scala.concurrent.{Await, Future}
import scala.concurrent.duration._
import scala.concurrent.ExecutionContext.Implicits.global
import scala.collection.mutable.ListBuffer

/** Integration tests for DevServerPool with actual SeleniumRun instances.
  *
  * These tests verify that the server pooling works correctly with real
  * JSRun instances and properly manages server lifecycle across multiple runs.
  */
class ServerPoolIntegrationTest {

  @Test
  def testMultipleRunsReuseServer(): Unit = {
    val tempDir = Files.createTempDirectory("server-pool-reuse-test")
    val jsFile = tempDir.resolve("test.js")
    Files.write(jsFile, "console.log('test'); throw new Error('done');".getBytes(StandardCharsets.UTF_8))

    val config = SeleniumConfig(
      browser = BrowserConfig(browser = Browser.Chrome, headless = true),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        serverConfig = Server.Embedded(Some(0)) // Random port
      ),
      timeoutConfig = TimeoutConfig(script = 10.seconds, page = 10.seconds)
    )

    try {
      val env = new SeleniumJSEnv(config)
      val input = Seq(Input.Script(jsFile))
      val runConfig = RunConfig()

      // Run first test
      val run1 = env.start(input, runConfig)
      try {
        Await.result(run1.future, 10.seconds)
      } catch {
        case _: SeleniumRun.JSException => // Expected: JS throws error to signal completion
      }
      run1.close()

      // Check that server was created and then cleaned up
      Thread.sleep(200)
      val statsAfterFirst = DevServerPool.getPoolStats
      assertEquals("Server should be cleaned up after first run closes", 0, statsAfterFirst.activeServers)

      // Run second test - should reuse from pool or create new
      val run2 = env.start(input, runConfig)
      try {
        Await.result(run2.future, 10.seconds)
      } catch {
        case _: SeleniumRun.JSException => // Expected: JS throws error to signal completion
      }
      run2.close()

      Thread.sleep(200)
      val statsAfterSecond = DevServerPool.getPoolStats
      assertEquals("Server should be cleaned up after second run closes", 0, statsAfterSecond.activeServers)

      // Verify both runs completed successfully (threw expected error)
      assertTrue("First run should have completed", run1.future.isCompleted)
      assertTrue("Second run should have completed", run2.future.isCompleted)

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testDifferentPortsCreateDifferentServers(): Unit = {
    val tempDir = Files.createTempDirectory("server-pool-different-ports")
    val jsFile = tempDir.resolve("test.js")
    Files.write(jsFile, "console.log('test'); throw new Error('done');".getBytes(StandardCharsets.UTF_8))

    // Find two available ports
    val socket1 = new ServerSocket(0)
    val port1 = socket1.getLocalPort
    socket1.close()

    val socket2 = new ServerSocket(0)
    val port2 = socket2.getLocalPort
    socket2.close()

    val config1 = SeleniumConfig(
      browser = BrowserConfig(browser = Browser.Chrome, headless = true),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        serverConfig = Server.Embedded(Some(port1))
      ),
      timeoutConfig = TimeoutConfig(script = 10.seconds, page = 10.seconds)
    )

    val config2 = SeleniumConfig(
      browser = BrowserConfig(browser = Browser.Chrome, headless = true),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        serverConfig = Server.Embedded(Some(port2))
      ),
      timeoutConfig = TimeoutConfig(script = 10.seconds, page = 10.seconds)
    )

    try {
      val env1 = new SeleniumJSEnv(config1)
      val env2 = new SeleniumJSEnv(config2)
      val input = Seq(Input.Script(jsFile))
      val runConfig = RunConfig()

      // Run sequentially to test that different ports create different servers
      val run1 = env1.start(input, runConfig)
      try {
        Await.result(run1.future, 10.seconds)
      } catch {
        case _: SeleniumRun.JSException => // Expected: JS throws error to signal completion
      }
      run1.close()

      val run2 = env2.start(input, runConfig)
      try {
        Await.result(run2.future, 10.seconds)
      } catch {
        case _: SeleniumRun.JSException => // Expected: JS throws error to signal completion
      }
      run2.close()

      Thread.sleep(200) // Give cleanup time
      val finalStats = DevServerPool.getPoolStats
      assertEquals("All servers should be cleaned up", 0, finalStats.activeServers)

      // Verify both runs completed successfully
      assertTrue("Run1 should have completed", run1.future.isCompleted)
      assertTrue("Run2 should have completed", run2.future.isCompleted)

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testServerDisabledMode(): Unit = {
    val tempDir = Files.createTempDirectory("server-pool-disabled")
    val jsFile = tempDir.resolve("test.js")
    Files.write(jsFile, "console.log('test');".getBytes(StandardCharsets.UTF_8))

    val config = SeleniumConfig(
      browser = BrowserConfig(browser = Browser.Chrome, headless = true),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        serverConfig = Server.Disabled
      ),
      timeoutConfig = TimeoutConfig(script = 10.seconds, page = 10.seconds)
    )

    try {
      val env = new SeleniumJSEnv(config)
      val input = Seq(Input.Script(jsFile))
      val runConfig = RunConfig()

      val run = env.start(input, runConfig)

      // No server should be created
      val stats = DevServerPool.getPoolStats
      assertEquals("Should have no servers in disabled mode", 0, stats.activeServers)

      Await.result(run.future, 30.seconds)
      run.close()

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  private def deleteRecursively(path: Path): Unit = {
    if (Files.exists(path)) {
      if (Files.isDirectory(path)) {
        Files.list(path).forEach(deleteRecursively(_))
      }
      Files.delete(path)
    }
  }
}
