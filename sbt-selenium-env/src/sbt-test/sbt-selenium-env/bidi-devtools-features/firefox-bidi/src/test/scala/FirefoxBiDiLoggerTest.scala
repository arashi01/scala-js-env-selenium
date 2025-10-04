package org.scalajs.test.bidi.firefox

import org.junit.Test
import org.junit.Assert._
import scala.scalajs.js

/**
 * JUnit tests for FirefoxBiDiLogger production class.
 * Tests execute in real Firefox browser with BiDi enabled.
 */
class FirefoxBiDiLoggerTest {
  
  @Test
  def testFirefoxBiDiLogging(): Unit = {
    println("✓ Firefox BiDi logging test executing in real browser")
    
    val logger = new FirefoxBiDiLogger()
    
    // Test Firefox-specific console logging
    val logResult = logger.logFirefoxMessages()
    assertTrue("Firefox logging should succeed", logResult)
    
    // Verify browser environment
    val hasConsole = !js.isUndefined(js.Dynamic.global.console)
    assertTrue("Console should be available in Firefox", hasConsole)
    
    println("✓ Firefox BiDi: console messages logged")
  }
  
  @Test
  def testDataProcessing(): Unit = {
    println("✓ Testing Firefox BiDi data processing")
    
    val logger = new FirefoxBiDiLogger()
    val data = List("firefox", "bidi", "test", "data")
    val result = logger.processData(data)
    
    assertEquals("Data should be formatted with pipe separators",
      "firefox | bidi | test | data", result)
    
    println(s"✓ Firefox BiDi data processing passed: result='$result'")
  }
  
  @Test
  def testNavigationEvents(): Unit = {
    println("✓ Testing Firefox BiDi navigation event logging")
    
    val logger = new FirefoxBiDiLogger()
    val navDesc = logger.testNavigation()
    
    assertNotNull("Navigation description should not be null", navDesc)
    assertTrue("Navigation description should mention Firefox BiDi",
      navDesc.contains("Firefox BiDi"))
    
    println(s"✓ Navigation event test passed: $navDesc")
  }
  
  @Test
  def testBrowserAPIs(): Unit = {
    println("✓ Testing Firefox browser APIs with BiDi")
    
    // Test Firefox browser environment
    val hasNavigator = !js.isUndefined(js.Dynamic.global.navigator)
    assertTrue("Navigator should be available", hasNavigator)
    
    val hasWindow = !js.isUndefined(js.Dynamic.global.window)
    assertTrue("Window should be available", hasWindow)
    
    // Test that we can access window properties
    val window = js.Dynamic.global.window
    assertNotNull("Window object should not be null", window)
    
    println("✓ Firefox browser APIs verified with BiDi enabled")
  }
}
