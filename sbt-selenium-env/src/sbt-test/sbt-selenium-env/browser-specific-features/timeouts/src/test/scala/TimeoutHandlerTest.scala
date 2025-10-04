package org.scalajs.test.timeouts

import org.junit.Test
import org.junit.Assert._

/**
 * JUnit tests for TimeoutHandler.
 * Tests execute with custom timeout configuration (30s script, 45s page load, 5s implicit).
 */
class TimeoutHandlerTest {
  
  @Test
  def testBrowserEnvironment(): Unit = {
    println("✓ Timeout configuration test executing in real browser")
    
    // Verify we're in a browser
    assertTrue("Window should be available in browser", TimeoutHandler.hasWindow())
    
    println("✓ Browser environment verified")
  }
  
  @Test
  def testCurrentTime(): Unit = {
    println("✓ Testing current time")
    
    val time = TimeoutHandler.getCurrentTime()
    assertTrue("Current time should be positive", time > 0)
    
    println(s"✓ Current time: $time")
  }
  
  @Test
  def testPerformanceAPI(): Unit = {
    println("✓ Testing Performance API")
    
    val hasPerf = TimeoutHandler.hasPerformanceAPI()
    // Performance API should be available in modern browsers
    assertTrue("Performance API should be available", hasPerf)
    
    if (hasPerf) {
      val perfNow = TimeoutHandler.getPerformanceNow()
      assertTrue("Performance.now should be non-negative", perfNow >= 0)
      println(s"✓ Performance.now: $perfNow")
    }
  }
  
  @Test
  def testMeasureDelay(): Unit = {
    println("✓ Testing delay measurement")
    
    // Measure a small delay (10ms)
    val delay = TimeoutHandler.measureDelay(10)
    assertTrue("Delay should be at least 10ms", delay >= 10)
    
    println(s"✓ Measured delay: ${delay}ms")
  }
  
  @Test
  def testTimeoutInfo(): Unit = {
    println("✓ Testing timeout info logging")
    
    TimeoutHandler.logTimeoutInfo()
    
    println("✓ Timeout info logged successfully")
  }
}
