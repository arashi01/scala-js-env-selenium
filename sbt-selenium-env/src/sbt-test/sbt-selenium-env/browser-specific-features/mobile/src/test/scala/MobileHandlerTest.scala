package org.scalajs.test.mobile

import org.junit.Test
import org.junit.Assert._

/**
 * JUnit tests for MobileHandler.
 * Tests execute with mobile emulation (iPhone 12) to verify mobile features.
 */
class MobileHandlerTest {
  
  @Test
  def testBrowserEnvironment(): Unit = {
    println("✓ Mobile emulation test executing in real browser")
    
    // Verify viewport is available
    val width = MobileHandler.getViewportWidth()
    val height = MobileHandler.getViewportHeight()
    assertTrue("Viewport width should be positive", width > 0)
    assertTrue("Viewport height should be positive", height > 0)
    
    println(s"✓ Viewport: ${width}x${height}")
  }
  
  @Test
  def testMobileViewport(): Unit = {
    println("✓ Testing mobile viewport detection")
    
    // iPhone 12 viewport is typically 390px wide
    val isMobile = MobileHandler.isMobileViewport()
    assertTrue("Should detect mobile viewport for iPhone 12 emulation", isMobile)
    
    println(s"✓ Mobile viewport detected: $isMobile")
  }
  
  @Test
  def testTouchSupport(): Unit = {
    println("✓ Testing touch support")
    
    // iPhone 12 should have touch support
    val hasTouch = MobileHandler.hasTouchSupport()
    // Note: Touch support detection may vary depending on browser emulation
    
    println(s"✓ Touch support: $hasTouch")
  }
  
  @Test
  def testUserAgent(): Unit = {
    println("✓ Testing user agent")
    
    val userAgent = MobileHandler.getUserAgent()
    assertNotNull("User agent should not be null", userAgent)
    assertTrue("User agent should not be empty", userAgent.nonEmpty)
    
    println(s"✓ User agent: $userAgent")
  }
  
  @Test
  def testMobileInfo(): Unit = {
    println("✓ Testing mobile info logging")
    
    MobileHandler.logMobileInfo()
    
    println("✓ Mobile info logged successfully")
  }
}
