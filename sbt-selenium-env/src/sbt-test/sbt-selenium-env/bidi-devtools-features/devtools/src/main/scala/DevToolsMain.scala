package org.scalajs.test.devtools

import scala.scalajs.js

/**
 * Production class that demonstrates DevTools integration with BiDi.
 * This class is tested by DevToolsHandlerTest in src/test/scala.
 */
class DevToolsHandler {
  
  /**
   * Logs script messages that should be captured by DevTools.
   * @return true if logging succeeded
   */
  def captureScriptMessages(): Boolean = {
    js.Dynamic.global.console.log("DevTools: Testing script message capture")
    true
  }
  
  /**
   * Executes JavaScript code that DevTools can monitor.
   * @return the test value
   */
  def executeMonitoredScript(): Int = {
    val testValue = 42
    js.Dynamic.global.console.log(s"DevTools: JavaScript execution test, value=$testValue")
    testValue
  }
  
  /**
   * Performs computation with DevTools monitoring.
   * @param max upper bound
   * @return sum of even numbers from 1 to max
   */
  def computeEvenSum(max: Int): Int = {
    (1 to max).filter(_ % 2 == 0).sum
  }
  
  /**
   * Tests script execution events.
   * @return event description
   */
  def testScriptEvents(): String = {
    "DevTools script execution events captured"
  }
}
