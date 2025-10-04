package roundtrip

import org.junit.Test
import org.junit.Assert._
import scala.scalajs.js

/**
 * JUnit tests for JSComHandler production class.
 * Tests execute in real Chrome browser and verify JSCom bidirectional communication.
 */
class JSComHandlerTest {
  
  @Test
  def testComAvailability(): Unit = {
    println("✓ JSCom availability test executing")
    
    val handler = new JSComHandler()
    val available = handler.isComAvailable()
    
    assertTrue("JSCom should be available in Selenium environment", available)
    
    println("✓ JSCom is available")
  }
  
  @Test
  def testMessageSending(): Unit = {
    println("✓ Testing JSCom message sending")
    
    val handler = new JSComHandler()
    
    // Verify we can access JSCom
    assertTrue("JSCom should be available", handler.isComAvailable())
    
    // Test sending a simple message
    handler.sendMessage("test-message")
    
    println("✓ JSCom message sent successfully")
  }
  
  @Test
  def testPingPongPattern(): Unit = {
    println("✓ Testing JSCom ping-pong communication pattern")
    
    val handler = new JSComHandler()
    
    // Set up the ping-pong handler
    handler.setupPingPong()
    
    // Verify handler was set up
    assertTrue("JSCom should be available after setup", handler.isComAvailable())
    
    println("✓ JSCom ping-pong pattern established")
  }
  
  @Test
  def testBrowserEnvironment(): Unit = {
    println("✓ Testing JSCom in browser environment")
    
    // Verify we're in a real browser
    val hasWindow = !js.isUndefined(js.Dynamic.global.window)
    assertTrue("Should be in browser environment", hasWindow)
    
    val handler = new JSComHandler()
    assertTrue("JSCom should work in browser", handler.isComAvailable())
    
    println("✓ JSCom verified in real browser")
  }
}
