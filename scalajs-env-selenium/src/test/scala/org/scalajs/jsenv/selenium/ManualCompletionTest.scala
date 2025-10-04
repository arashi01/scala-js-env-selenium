package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._

class ManualCompletionTest {

  @Test
  def testStrategyEnumValues(): Unit = {
    // Verify all strategy types are available
    assertNotNull("Auto strategy should exist", ModuleLoadStrategy.Auto)
    assertNotNull("Manual strategy should exist", ModuleLoadStrategy.Manual)
    
    // Test WaitForLoad creation with default timeout
    val defaultLoad = ModuleLoadStrategy.WaitForLoad()
    assertEquals("Default timeout should be 30 seconds", 30, defaultLoad.timeout)
    
    // Test WaitForLoad with custom timeout
    val customLoad = ModuleLoadStrategy.WaitForLoad(60)
    assertEquals("Custom timeout should be 60 seconds", 60, customLoad.timeout)
  }

  @Test
  def testDefaultConfiguration(): Unit = {
    import scala.concurrent.duration._
    
    val config = SeleniumConfig(
      browser = BrowserConfig(Browser.Chrome),
      moduleConfig = ModuleConfig(ModuleKind.ESModule),
      timeoutConfig = TimeoutConfig(30.seconds, 30.seconds)
    )
    
    assertEquals("Default strategy should be Auto", 
      ModuleLoadStrategy.Auto, 
      config.moduleLoadingStrategy)
  }

  @Test
  def testCustomStrategyConfiguration(): Unit = {
    import scala.concurrent.duration._
    
    val config = SeleniumConfig(
      browser = BrowserConfig(Browser.Chrome),
      moduleConfig = ModuleConfig(ModuleKind.ESModule),
      timeoutConfig = TimeoutConfig(30.seconds, 30.seconds),
      moduleLoadingStrategy = ModuleLoadStrategy.Manual
    )
    
    assertEquals("Strategy should be Manual", 
      ModuleLoadStrategy.Manual, 
      config.moduleLoadingStrategy)
  }

  @Test
  def testWaitForLoadConfiguration(): Unit = {
    import scala.concurrent.duration._
    
    // Test with default timeout
    val defaultConfig = SeleniumConfig(
      browser = BrowserConfig(Browser.Chrome),
      moduleConfig = ModuleConfig(ModuleKind.ESModule),
      timeoutConfig = TimeoutConfig(30.seconds, 30.seconds),
      moduleLoadingStrategy = ModuleLoadStrategy.WaitForLoad()
    )
    
    defaultConfig.moduleLoadingStrategy match {
      case ModuleLoadStrategy.WaitForLoad(timeout) =>
        assertEquals("Default timeout should be 30 seconds", 30, timeout)
      case other =>
        fail(s"Expected WaitForLoad but got $other")
    }
    
    // Test with custom timeout
    val customConfig = SeleniumConfig(
      browser = BrowserConfig(Browser.Chrome),
      moduleConfig = ModuleConfig(ModuleKind.ESModule),
      timeoutConfig = TimeoutConfig(30.seconds, 30.seconds),
      moduleLoadingStrategy = ModuleLoadStrategy.WaitForLoad(60)
    )
    
    customConfig.moduleLoadingStrategy match {
      case ModuleLoadStrategy.WaitForLoad(timeout) =>
        assertEquals("Custom timeout should be 60 seconds", 60, timeout)
      case other =>
        fail(s"Expected WaitForLoad but got $other")
    }
  }
  
  @Test(expected = classOf[IllegalArgumentException])
  def testWaitForLoadRejectsInvalidTimeout(): Unit = {
    // Should throw IllegalArgumentException for non-positive timeout
    ModuleLoadStrategy.WaitForLoad(0)
  }
  
  @Test(expected = classOf[IllegalArgumentException])
  def testWaitForLoadRejectsNegativeTimeout(): Unit = {
    // Should throw IllegalArgumentException for negative timeout
    ModuleLoadStrategy.WaitForLoad(-5)
  }

  @Test
  def testJSSetupGeneratesCorrectStrategyConfig(): Unit = {
    // Test that JSSetup generates the correct JavaScript for each strategy
    val autoSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.Auto)
    assertTrue("Auto setup file should exist", autoSetup.toFile.exists())
    
    val manualSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.Manual)
    assertTrue("Manual setup file should exist", manualSetup.toFile.exists())
    
    val waitForLoadSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad())
    assertTrue("WaitForLoad setup file should exist", waitForLoadSetup.toFile.exists())
    
    val waitForLoadCustomSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad(45))
    assertTrue("WaitForLoad with custom timeout setup file should exist", waitForLoadCustomSetup.toFile.exists())
    
    // Cleanup
    autoSetup.toFile.delete()
    manualSetup.toFile.delete()
    waitForLoadSetup.toFile.delete()
    waitForLoadCustomSetup.toFile.delete()
  }

  @Test
  def testJSSetupContainsManualCompletionAPI(): Unit = {
    import java.nio.file.Files
    import scala.collection.JavaConverters._
    
    val setupFile = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.Auto)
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
    import java.nio.file.Files
    import scala.collection.JavaConverters._
    
    // Test Manual strategy
    val manualSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.Manual)
    val manualContent = Files.readAllLines(manualSetup).asScala.mkString("\n")
    assertTrue("Manual strategy should set type to 'manual'", 
      manualContent.contains("{ type: 'manual' }"))
    manualSetup.toFile.delete()
    
    // Test WaitForLoad strategy with default timeout
    val waitLoadSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad())
    val waitLoadContent = Files.readAllLines(waitLoadSetup).asScala.mkString("\n")
    assertTrue("WaitForLoad strategy should set type to 'waitForLoad' with timeout", 
      waitLoadContent.contains("{ type: 'waitForLoad', timeout: 30 }"))
    waitLoadSetup.toFile.delete()
    
    // Test WaitForLoad strategy with custom timeout
    val customTimeoutSetup = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad(45))
    val customTimeoutContent = Files.readAllLines(customTimeoutSetup).asScala.mkString("\n")
    assertTrue("WaitForLoad strategy with custom timeout should set correct timeout value", 
      customTimeoutContent.contains("{ type: 'waitForLoad', timeout: 45 }"))
    customTimeoutSetup.toFile.delete()
  }

  @Test
  def testWaitForLoadTimeoutErrorGeneration(): Unit = {
    import java.nio.file.Files
    import scala.collection.JavaConverters._
    
    // Generate a setup file with a very short timeout
    val setupFile = JSSetup.setupFile(enableCom = false, Nil, ModuleLoadStrategy.WaitForLoad(2))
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
}
