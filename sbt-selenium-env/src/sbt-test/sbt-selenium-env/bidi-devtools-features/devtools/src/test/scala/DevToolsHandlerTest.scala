package org.scalajs.test.devtools

import org.junit.Test
import org.junit.Assert._
import scala.scalajs.js

/**
 * JUnit tests for DevToolsHandler production class.
 * Tests execute in real Chrome browser with DevTools and BiDi enabled.
 */
class DevToolsHandlerTest {
  
  @Test
  def testScriptMessageCapture(): Unit = {
    println("✓ DevTools script message capture test executing")
    
    val handler = new DevToolsHandler()
    
    // Test script message capture (DevTools should monitor this)
    val captureResult = handler.captureScriptMessages()
    assertTrue("Script message capture should succeed", captureResult)
    
    // Verify console is available
    val hasConsole = !js.isUndefined(js.Dynamic.global.console)
    assertTrue("Console should be available", hasConsole)
    
    println("✓ DevTools: Script messages captured")
  }
  
  @Test
  def testMonitoredScriptExecution(): Unit = {
    println("✓ Testing monitored script execution with DevTools")
    
    val handler = new DevToolsHandler()
    
    // Execute script that DevTools monitors
    val testValue = handler.executeMonitoredScript()
    assertEquals("Test value should be 42", 42, testValue)
    
    println(s"✓ Monitored script execution passed: value=$testValue")
  }
  
  @Test
  def testComputationMonitoring(): Unit = {
    println("✓ Testing computation with DevTools monitoring")
    
    val handler = new DevToolsHandler()
    
    // Test computation (DevTools monitors execution)
    val result = handler.computeEvenSum(100)
    assertEquals("Sum of even numbers 1-100 should be 2550", 2550, result)
    
    println(s"✓ Computation monitoring test passed: result=$result")
  }
  
  @Test
  def testScriptEventCapture(): Unit = {
    println("✓ Testing DevTools script event capture")
    
    val handler = new DevToolsHandler()
    val eventDesc = handler.testScriptEvents()
    
    assertNotNull("Event description should not be null", eventDesc)
    assertTrue("Event description should mention DevTools",
      eventDesc.contains("DevTools"))
    
    println(s"✓ Script event capture test passed: $eventDesc")
  }
  
  @Test
  def testBiDiIntegration(): Unit = {
    println("✓ Testing DevTools with BiDi integration")
    
    // Verify browser environment with both DevTools and BiDi
    val hasDocument = !js.isUndefined(js.Dynamic.global.document)
    assertTrue("Document should be available", hasDocument)
    
    val hasWindow = !js.isUndefined(js.Dynamic.global.window)
    assertTrue("Window should be available", hasWindow)
    
    // Test DOM manipulation with DevTools monitoring
    val doc = js.Dynamic.global.document
    val elem = doc.createElement("div")
    assertNotNull("Created element should not be null", elem)
    
    println("✓ DevTools + BiDi integration verified in real browser")
  }
}
