package org.scalajs.test.firefox

import scala.scalajs.js
import scala.scalajs.js.Dynamic.{global => g}

/**
 * Production class for detecting and testing Firefox browser features.
 * Tests browser detection, user agent parsing, and Firefox-specific APIs.
 */
object BrowserDetector {
  
  def detectBrowser(): String = {
    val userAgent = g.navigator.userAgent.asInstanceOf[String]
    if (userAgent.contains("Firefox")) "Firefox"
    else if (userAgent.contains("Chrome")) "Chrome"
    else if (userAgent.contains("Safari")) "Safari"
    else "Unknown"
  }
  
  def isFirefox(): Boolean = {
    detectBrowser() == "Firefox"
  }
  
  def getUserAgent(): String = {
    g.navigator.userAgent.asInstanceOf[String]
  }
  
  def hasWindow(): Boolean = {
    !js.isUndefined(g.window)
  }
  
  def hasNavigator(): Boolean = {
    !js.isUndefined(g.navigator)
  }
  
  def logBrowserInfo(): Unit = {
    println(s"✓ Browser: ${detectBrowser()}")
    println(s"✓ User Agent: ${getUserAgent()}")
    println(s"✓ Firefox: ${isFirefox()}")
  }
}
