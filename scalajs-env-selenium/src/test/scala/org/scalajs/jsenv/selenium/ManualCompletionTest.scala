package org.scalajs.jsenv.selenium

import java.nio.file.Files

import scala.jdk.CollectionConverters.*

import org.junit.Assert.*
import org.junit.Test

class ManualCompletionTest {

  @Test
  def testStrategyEnumValues(): Unit = {
    // Verify all strategy types are available
    assertNotNull("Auto strategy should exist", ModuleLoadStrategy.Auto)
    assertNotNull("Manual strategy should exist", ModuleLoadStrategy.Manual)
    assertNotNull("WaitForLoad strategy should exist", ModuleLoadStrategy.WaitForLoad)
  }

  @Test
  def testDefaultConfiguration(): Unit = {

    val config = sampleConfig

    assertEquals(
      "Default strategy should be Auto",
      ModuleLoadStrategy.Auto,
      config.execution.moduleLoading
    )
  }

  @Test
  def testCustomStrategyConfiguration(): Unit = {
    val config = sampleConfig.configureExecution(_.withModuleLoading(ModuleLoadStrategy.Manual))

    assertEquals(
      "Strategy should be Manual",
      ModuleLoadStrategy.Manual,
      config.execution.moduleLoading
    )
  }

  @Test
  def testWaitForLoadConfiguration(): Unit = {
    val defaultConfig = sampleConfig.configureExecution(_.withModuleLoading(ModuleLoadStrategy.WaitForLoad))

    assertEquals("Strategy should be WaitForLoad", ModuleLoadStrategy.WaitForLoad, defaultConfig.execution.moduleLoading)
    assertEquals("Default module load timeout should be 30 seconds", 30, defaultConfig.execution.timeouts.moduleLoadWait)

    val customConfig = sampleConfig.configureExecution { exec =>
      exec
        .withModuleLoading(ModuleLoadStrategy.WaitForLoad)
        .configureTimeouts(_.withModuleLoadWait(60))
    }

    assertEquals("Strategy should be WaitForLoad", ModuleLoadStrategy.WaitForLoad, customConfig.execution.moduleLoading)
    assertEquals("Custom module load timeout should be 60 seconds", 60, customConfig.execution.timeouts.moduleLoadWait)
  }
  
  @Test(expected = classOf[IllegalArgumentException])
  def testWaitForLoadRejectsInvalidTimeout(): Unit = {
    // Should throw IllegalArgumentException for non-positive timeout
    TimeoutConfig(script = 30, page = 30, implicitWait = None, moduleLoadWait = 0)
  }
  
  @Test(expected = classOf[IllegalArgumentException])
  def testWaitForLoadRejectsNegativeTimeout(): Unit = {
    // Should throw IllegalArgumentException for negative timeout
    TimeoutConfig(script = 30, page = 30, implicitWait = None, moduleLoadWait = -5)
  }

  @Test
  def testJSSetupGeneratesCorrectStrategyConfig(): Unit = {
    // Test that JSSetup generates the correct JavaScript for each strategy
    val defaultTimeouts = TimeoutConfig(script = 30, page = 30)
    val customTimeouts = defaultTimeouts.copy(moduleLoadWait = 45)

    val autoSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.Auto, defaultTimeouts)
    assertTrue("Auto setup file should exist", autoSetup.toFile.exists())

    val manualSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.Manual, defaultTimeouts)
    assertTrue("Manual setup file should exist", manualSetup.toFile.exists())

    val waitForLoadSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad, defaultTimeouts)
    assertTrue("WaitForLoad setup file should exist", waitForLoadSetup.toFile.exists())

    val waitForLoadCustomSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad, customTimeouts)
    assertTrue("WaitForLoad with custom timeout setup file should exist", waitForLoadCustomSetup.toFile.exists())
    
    // Cleanup
    autoSetup.toFile.delete()
    manualSetup.toFile.delete()
    waitForLoadSetup.toFile.delete()
    waitForLoadCustomSetup.toFile.delete()
  }

  @Test
  def testJSSetupContainsManualCompletionAPI(): Unit = {
    
  val setupFile = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.Auto, TimeoutConfig(script = 30, page = 30))
    val content = Files.readAllLines(setupFile).asScala.mkString("\n")
    
    // Check that the manual completion API methods are present
    assertTrue("Should contain completeNow function", 
      content.contains("window.__jsenv.completeNow"))
    assertTrue("Should contain manualCompletion function", 
      content.contains("window.__jsenv.manualCompletion"))
    assertTrue("Should contain waitBeforeCompletion function", 
      content.contains("window.__jsenv.waitBeforeCompletion"))
    
    // Cleanup
    setupFile.toFile.delete()
  }

  @Test
  def testJSSetupAppliesStrategyConfiguration(): Unit = {
    // Test Manual strategy
  val defaultTimeouts = TimeoutConfig(script = 30, page = 30)

  val manualSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.Manual, defaultTimeouts)
    val manualContent = Files.readAllLines(manualSetup).asScala.mkString("\n")
    assertTrue("Manual strategy should set type to 'manual'", 
      manualContent.contains("{ type: 'manual' }"))
    manualSetup.toFile.delete()
    
    // Test WaitForLoad strategy with default timeout
  val waitLoadSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad, defaultTimeouts)
    val waitLoadContent = Files.readAllLines(waitLoadSetup).asScala.mkString("\n")
    assertTrue("WaitForLoad strategy should set type to 'waitForLoad' with timeout", 
      waitLoadContent.contains("{ type: 'waitForLoad', timeout: 30 }"))
    waitLoadSetup.toFile.delete()
    
    // Test WaitForLoad strategy with custom timeout
  val customTimeoutSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad, defaultTimeouts.copy(moduleLoadWait = 45))
    val customTimeoutContent = Files.readAllLines(customTimeoutSetup).asScala.mkString("\n")
    assertTrue("WaitForLoad strategy with custom timeout should set correct timeout value", 
      customTimeoutContent.contains("{ type: 'waitForLoad', timeout: 45 }"))
    customTimeoutSetup.toFile.delete()
  }

  @Test
  def testWaitForLoadTimeoutErrorGeneration(): Unit = {
    // Generate a setup file with a very short timeout
  val setupFile = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad, TimeoutConfig(script = 30, page = 30, implicitWait = None, moduleLoadWait = 2))
    val content = Files.readAllLines(setupFile).asScala.mkString("\n")
    
    // Verify timeout logic is present
    assertTrue("Setup should contain timeout configuration", 
      content.contains("{ type: 'waitForLoad', timeout: 2 }"))
    
    // Verify timeout handler is present
    assertTrue("Setup should contain loadTimeoutSeconds variable", 
      content.contains("loadTimeoutSeconds"))
    
    assertTrue("Setup should contain setTimeout for timeout enforcement", 
      content.contains("setTimeout"))
    
    // Verify error creation on timeout
    assertTrue("Setup should create WaitForLoadTimeoutError on timeout", 
      content.contains("WaitForLoadTimeoutError"))
    
    assertTrue("Setup should include descriptive timeout error message", 
      content.contains("window.load event did not fire within"))
    
    // Verify listener cleanup on timeout
    assertTrue("Setup should remove event listener on timeout", 
      content.contains("removeEventListener"))
    
    assertTrue("Setup should push timeout error to errors array", 
      content.contains("errors.push"))
    
    // Cleanup
    setupFile.toFile.delete()
  }

  private def sampleConfig: SeleniumConfig =
    SeleniumConfig(
      browser = BrowserProfile(Browser.Chrome),
      runtime = RuntimeProfile(ModuleConfig(ModuleKind.ESModule)),
      execution = ExecutionProfile(TimeoutConfig(script = 30, page = 30))
    )
}
