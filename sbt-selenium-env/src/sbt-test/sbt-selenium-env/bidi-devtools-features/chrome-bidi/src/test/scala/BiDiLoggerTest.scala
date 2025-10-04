package org.scalajs.test.bidi.chrome

import org.junit.Test
import org.junit.Assert._
import scala.scalajs.js

/**
 * JUnit tests for BiDiLogger production class.
 * Tests execute in real Chrome browser with BiDi enabled.
 */
class BiDiLoggerTest {
  
  @Test
  def testBiDiLogging(): Unit = {
    println("✓ Chrome BiDi logging test executing in real browser")
    
    val logger = new BiDiLogger()
    
    // Test console logging (BiDi should capture these)
    val logResult = logger.logMessages()
    assertTrue("Logging should succeed", logResult)
    
    // Test that we're running in a real browser environment
    val hasConsole = !js.isUndefined(js.Dynamic.global.console)
    assertTrue("Console should be available in browser", hasConsole)
    
    println("✓ Chrome BiDi: console messages logged and captured")
  }
  
  @Test
  def testScriptExecution(): Unit = {
    println("✓ Testing script execution with BiDi monitoring")
    
    val logger = new BiDiLogger()
    
    // Test computation (BiDi should monitor script execution)
    val result = logger.computeSum(10)
    assertEquals("Sum of 1 to 10 should be 55", 55, result)
    
    println(s"✓ Script execution test passed: result=$result")
  }
  
  @Test
  def testNetworkEventLogging(): Unit = {
    println("✓ Testing network event logging")
    
    val logger = new BiDiLogger()
    val eventDesc = logger.triggerNetworkEvent()
    
    assertNotNull("Event description should not be null", eventDesc)
    assertTrue("Event description should mention network", 
      eventDesc.contains("Network"))
    
    println(s"✓ Network event logging test passed: $eventDesc")
  }
  
  @Test
  def testDOMAvailability(): Unit = {
    println("✓ Testing DOM availability with BiDi enabled")
    
    // Verify we're in a real browser with DOM
    val hasDocument = !js.isUndefined(js.Dynamic.global.document)
    assertTrue("Document should be available", hasDocument)
    
    val hasWindow = !js.isUndefined(js.Dynamic.global.window)
    assertTrue("Window should be available", hasWindow)
    
    println("✓ DOM availability verified in BiDi-enabled browser")
  }
}
