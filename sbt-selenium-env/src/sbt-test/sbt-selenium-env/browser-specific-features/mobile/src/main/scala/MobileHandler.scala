package org.scalajs.test.mobile

import scala.scalajs.js
import scala.scalajs.js.Dynamic.{global => g}

/**
 * Production class for testing mobile emulation features.
 * Tests mobile device detection, viewport size, and touch events.
 */
object MobileHandler {
  
  def getViewportWidth(): Int = {
    g.window.innerWidth.asInstanceOf[Int]
  }
  
  def getViewportHeight(): Int = {
    g.window.innerHeight.asInstanceOf[Int]
  }
  
  def isMobileViewport(): Boolean = {
    getViewportWidth() <= 768
  }
  
  def getUserAgent(): String = {
    g.navigator.userAgent.asInstanceOf[String]
  }
  
  def hasTouchSupport(): Boolean = {
    !js.isUndefined(g.window.ontouchstart) || g.navigator.maxTouchPoints.asInstanceOf[Int] > 0
  }
  
  def logMobileInfo(): Unit = {
    println(s"✓ Viewport: ${getViewportWidth()}x${getViewportHeight()}")
    println(s"✓ Mobile viewport: ${isMobileViewport()}")
    println(s"✓ Touch support: ${hasTouchSupport()}")
  }
}
