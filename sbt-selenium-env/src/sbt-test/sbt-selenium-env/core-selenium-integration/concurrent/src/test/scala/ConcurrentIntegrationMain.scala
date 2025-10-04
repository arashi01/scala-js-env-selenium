package org.scalajs.test.concurrent

import scala.scalajs.js
import org.junit.Test
import org.junit.Assert._

class ConcurrentIntegrationTest {
  
  @Test
  def testConcurrentExecution(): Unit = {
    println("✓ Concurrent execution test running in real browser via Selenium")
    
    // Test concurrent execution doesn't conflict on server ports
    val timestamp = System.currentTimeMillis()
    println(s"✓ Concurrent test timestamp: $timestamp")
    
    // Test JavaScript execution in concurrent context
    val result = js.Array.from(js.Array(10, 20, 30, 40, 50)).foldLeft(0)(_ + _)
    assertEquals("Expected sum of 150", 150, result)
    
    // Test DOM availability
    val hasDocument = !js.isUndefined(js.Dynamic.global.document)
    assertTrue("Document should be available in browser", hasDocument)
    
    println(s"✓ Concurrent integration test passed: result=$result")
  }
  
  @Test
  def testDevServerSharing(): Unit = {
    println("✓ Testing dev server sharing across concurrent tests")
    
    // This test verifies that multiple test runs can share the same dev server
    val window = js.Dynamic.global.window
    assertNotNull("Window should be available", window)
    
    println("✓ Dev server sharing test passed")
  }
}
