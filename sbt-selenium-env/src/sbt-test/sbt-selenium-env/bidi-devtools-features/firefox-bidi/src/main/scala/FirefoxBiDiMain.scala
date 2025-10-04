package org.scalajs.test.bidi.firefox

import scala.scalajs.js

/**
 * Production class that demonstrates Firefox BiDi logging.
 * This class is tested by FirefoxBiDiLoggerTest in src/test/scala.
 */
class FirefoxBiDiLogger {
  
  /**
   * Logs messages to test Firefox BiDi console capture.
   * @return true if logging succeeded
   */
  def logFirefoxMessages(): Boolean = {
    js.Dynamic.global.console.log("Firefox BiDi: info message")
    js.Dynamic.global.console.warn("Firefox BiDi: warning message")
    true
  }
  
  /**
   * Processes data to test Firefox-specific BiDi functionality.
   * @param data list of strings to process
   * @return formatted string with pipe separators
   */
  def processData(data: List[String]): String = {
    data.mkString(" | ")
  }
  
  /**
   * Tests Firefox BiDi with navigation events.
   * @return navigation description
   */
  def testNavigation(): String = {
    "Firefox BiDi navigation event logged"
  }
}
