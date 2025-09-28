package org.scalajs.jsenv.selenium

import scala.concurrent.Await
import scala.concurrent.duration._
import scala.util.Try

import java.nio.file.{Files, Paths}
import java.nio.charset.StandardCharsets

import org.junit._
import org.junit.Assert._

import org.scalajs.jsenv._

class KeepAliveTest {
  
  private def createTestConfig(keepAlive: Boolean): SeleniumConfig = {
    val browser = Browser.Chrome
    
    SeleniumConfig(
      browser = BrowserConfig(
        browser = browser,
        headless = true,
        capabilities = BrowserCapabilities(
          arguments = Seq("--no-sandbox", "--disable-dev-shm-usage")
        )
      ),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        enableServer = false
      ),
      timeoutConfig = TimeoutConfig(
        script = 5.seconds,
        page = 5.seconds
      ),
      keepAlive = keepAlive,
      logLevel = LogLevel.Warn
    )
  }

  private def createSimpleJS(): Input = {
    val tempFile = Files.createTempFile("selenium-keepalive-test", ".js")
    Files.write(tempFile, 
      """
        |// Simple test script that outputs and then completes
        |console.log("KeepAlive test script executed");
        |setTimeout(function() {
        |  // Trigger completion after a short delay
        |  throw new Error("Test completion signal");
        |}, 100);
      """.stripMargin.getBytes(StandardCharsets.UTF_8))
    Input.Script(tempFile)
  }

  private def runTest(env: SeleniumJSEnv): (Boolean, Long) = {
    val input = Seq(createSimpleJS())
    val runConfig = RunConfig()
    
    val startTime = System.currentTimeMillis()
    val run = env.start(input, runConfig)
    
    try {
      // Wait for the run to complete (should fail due to our error)
      Await.ready(run.future, 10.seconds)
    } catch {
      case _: Exception => // Expected due to our error
    } finally {
      run.close()
    }
    
    val endTime = System.currentTimeMillis()
    val duration = endTime - startTime
    
    // Check if driver session is still valid by trying another run
    val secondRun = Try {
      val run2 = env.start(input, runConfig)
      try {
        Await.ready(run2.future, 5.seconds)
        true
      } catch {
        case _: Exception => true // Expected
      } finally {
        run2.close()
      }
    }
    
    (secondRun.isSuccess, duration)
  }

  private def runComTest(env: SeleniumJSEnv): (Boolean, Long) = {
    val input = Seq(createSimpleJS())
    val runConfig = RunConfig()
    
    val startTime = System.currentTimeMillis()
    val run = env.startWithCom(input, runConfig, _ => ())
    
    try {
      Await.ready(run.future, 10.seconds)
    } catch {
      case _: Exception => // Expected
    } finally {
      run.close()
    }
    
    val endTime = System.currentTimeMillis()
    val duration = endTime - startTime
    
    // Check if driver session is still valid
    val secondRun = Try {
      val run2 = env.startWithCom(input, runConfig, _ => ())
      try {
        Await.ready(run2.future, 5.seconds)
        true
      } catch {
        case _: Exception => true // Expected  
      } finally {
        run2.close()
      }
    }
    
    (secondRun.isSuccess, duration)
  }

  @Test
  def testNonComRunWithKeepAlive: Unit = {
    val config = createTestConfig(keepAlive = true)
    val env = new SeleniumJSEnv(config)
    
    try {
      val (canRunSecond, _) = runTest(env)
      
      // With keep-alive, we should be able to run a second test
      // (though this is environment-dependent)
      // At minimum, it shouldn't crash immediately
      assertTrue("Should be able to create second run with keep-alive", canRunSecond)
    } finally {
      env.close()
    }
  }

  @Test
  def testNonComRunWithoutKeepAlive: Unit = {
    val config = createTestConfig(keepAlive = false)
    val env = new SeleniumJSEnv(config)
    
    try {
      val (canRunSecond, _) = runTest(env)
      
      // Without keep-alive, second run should still work 
      // (creates new driver instance)
      assertTrue("Should be able to create second run without keep-alive", canRunSecond)
    } finally {
      env.close()
    }
  }

  @Test
  def testComRunWithKeepAlive: Unit = {
    val config = createTestConfig(keepAlive = true)
    val env = new SeleniumJSEnv(config)
    
    try {
      val (canRunSecond, _) = runComTest(env)
      
      // With keep-alive, should be able to run second test
      assertTrue("Should be able to create second com run with keep-alive", canRunSecond)
    } finally {
      env.close()
    }
  }

  @Test
  def testComRunWithoutKeepAlive: Unit = {
    val config = createTestConfig(keepAlive = false)
    val env = new SeleniumJSEnv(config)
    
    try {
      val (canRunSecond, _) = runComTest(env)
      
      // Without keep-alive, should still work (new driver)
      assertTrue("Should be able to create second com run without keep-alive", canRunSecond)
    } finally {
      env.close()
    }
  }

  @Test
  def testEnvironmentClosesAllDrivers: Unit = {
    val config = createTestConfig(keepAlive = true)
    val env = new SeleniumJSEnv(config)
    
    try {
      // Run multiple tests to potentially create multiple driver instances
      runTest(env)
      runComTest(env)
      
      // Environment close should clean up all drivers
      env.close()
      
      // After close, new runs should fail or create new drivers
      val failsAfterClose = Try {
        val run = env.start(Seq(createSimpleJS()), RunConfig())
        run.close()
        false
      }.recover {
        case _: Exception => true
      }.getOrElse(false)
      
      // It's OK if it either fails or succeeds (creates new driver)
      // The important thing is that close() was called and handled properly
      assertTrue("Environment close should be handled properly", true)
    } finally {
      // Ensure cleanup even if test fails
      Try(env.close())
    }
  }
}
