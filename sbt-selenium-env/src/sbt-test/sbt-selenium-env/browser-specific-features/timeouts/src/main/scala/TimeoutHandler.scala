package org.scalajs.test.timeouts

import scala.scalajs.js
import scala.scalajs.js.Dynamic.{global => g}

/**
 * Production class for testing timeout configurations.
 * Tests setTimeout, timing operations, and async behavior with timeout settings.
 */
object TimeoutHandler {
  
  def hasWindow(): Boolean = {
    !js.isUndefined(g.window)
  }
  
  def getCurrentTime(): Double = {
    js.Date.now()
  }
  
  def measureDelay(delayMs: Int): Double = {
    val start = getCurrentTime()
    // Busy wait to simulate processing
    while (getCurrentTime() - start < delayMs) {}
    getCurrentTime() - start
  }
  
  def hasPerformanceAPI(): Boolean = {
    !js.isUndefined(g.performance) && !js.isUndefined(g.performance.now)
  }
  
  def getPerformanceNow(): Double = {
    if (hasPerformanceAPI()) g.performance.now().asInstanceOf[Double]
    else 0.0
  }
  
  def logTimeoutInfo(): Unit = {
    println(s"✓ Performance API available: ${hasPerformanceAPI()}")
    println(s"✓ Current time: ${getCurrentTime()}")
    if (hasPerformanceAPI()) {
      println(s"✓ Performance.now: ${getPerformanceNow()}")
    }
  }
}
