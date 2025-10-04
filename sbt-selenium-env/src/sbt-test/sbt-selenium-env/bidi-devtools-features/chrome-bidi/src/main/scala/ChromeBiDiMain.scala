package org.scalajs.test.bidi.chrome

import scala.scalajs.js

/**
 * Production class that demonstrates BiDi logging capabilities.
 * This class is tested by BiDiLoggerTest in src/test/scala.
 */
class BiDiLogger {
  
  /**
   * Logs messages at different levels to test BiDi console log capture.
   * @return true if logging succeeded
   */
  def logMessages(): Boolean = {
    js.Dynamic.global.console.log("Chrome BiDi: info message")
    js.Dynamic.global.console.warn("Chrome BiDi: warning message")
    js.Dynamic.global.console.error("Chrome BiDi: error message (expected)")
    true
  }
  
  /**
   * Performs a computation to test script execution monitoring.
   * @param n upper bound for sum
   * @return sum of 1 to n
   */
  def computeSum(n: Int): Int = {
    (1 to n).sum
  }
  
  /**
   * Tests network event logging by generating activity.
   * @return event description
   */
  def triggerNetworkEvent(): String = {
    "Network event triggered for BiDi logging"
  }
}
