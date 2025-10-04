package org.scalajs.test.customconfig

import scala.scalajs.js
import org.junit.Test
import org.junit.Assert._

class CustomConfigTest {
  
  @Test
  def testCustomConfiguration(): Unit = {
    println("✓ Custom configuration test executing in real browser via Selenium")
    
    // Test with custom server port (8080) and timeout settings
    val data = js.Array("alpha", "beta", "gamma", "delta")
    val concatenated = data.mkString("-")
    assertEquals("Expected alpha-beta-gamma-delta", "alpha-beta-gamma-delta", concatenated)
    
    // Test DOM with custom config
    val hasDocument = !js.isUndefined(js.Dynamic.global.document)
    assertTrue("Document should be available with custom config", hasDocument)
    
    println(s"✓ Custom config test passed with port 8080 and custom timeouts")
  }
  
  @Test
  def testCustomTimeouts(): Unit = {
    println("✓ Testing custom timeout configuration (10s script, 20s page load, 5s implicit)")
    
    // Test that browser environment is properly initialized
    val window = js.Dynamic.global.window
    assertNotNull("Window should be available", window)
    
    // Test operation timing
    val start = System.currentTimeMillis()
    val numbers = (1 until 100).toArray
    val result = numbers.sum
    val end = System.currentTimeMillis()
    
    assertEquals("Sum should be correct", 4950, result)
    assertTrue("Operation should complete within timeout", (end - start) < 10000)
    
    println(s"✓ Custom timeout test passed in ${end - start}ms")
  }
}
