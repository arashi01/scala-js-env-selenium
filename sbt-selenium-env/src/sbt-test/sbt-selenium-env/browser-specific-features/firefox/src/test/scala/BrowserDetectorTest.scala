package org.scalajs.test.firefox

import org.junit.Test
import org.junit.Assert._

/**
 * JUnit tests for BrowserDetector.
 * Tests execute in Firefox browser to verify browser detection and Firefox-specific features.
 */
class BrowserDetectorTest {
  
  @Test
  def testBrowserEnvironment(): Unit = {
    println("✓ Firefox test executing in real browser")
    
    // Verify we're in a browser
    assertTrue("Window should be available in browser", BrowserDetector.hasWindow())
    assertTrue("Navigator should be available", BrowserDetector.hasNavigator())
    
    println("✓ Browser environment verified")
  }
  
  @Test
  def testFirefoxDetection(): Unit = {
    println("✓ Testing Firefox detection")
    
    // Verify Firefox is detected
    val browser = BrowserDetector.detectBrowser()
    assertEquals("Should detect Firefox browser", "Firefox", browser)
    assertTrue("isFirefox() should return true", BrowserDetector.isFirefox())
    
    println(s"✓ Firefox detected: $browser")
  }
  
  @Test
  def testUserAgent(): Unit = {
    println("✓ Testing user agent")
    
    val userAgent = BrowserDetector.getUserAgent()
    assertNotNull("User agent should not be null", userAgent)
    assertTrue("User agent should not be empty", userAgent.nonEmpty)
    assertTrue("User agent should contain Firefox", userAgent.contains("Firefox"))
    
    println(s"✓ User agent: $userAgent")
  }
  
  @Test
  def testBrowserInfo(): Unit = {
    println("✓ Testing browser info logging")
    
    // This should log browser information
    BrowserDetector.logBrowserInfo()
    
    println("✓ Browser info logged successfully")
  }
}
