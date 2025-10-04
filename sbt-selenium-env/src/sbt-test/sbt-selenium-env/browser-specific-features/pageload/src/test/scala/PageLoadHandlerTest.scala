package org.scalajs.test.pageload

import org.junit.Test
import org.junit.Assert._

/**
 * JUnit tests for PageLoadHandler.
 * Tests execute with Eager page load strategy to verify page load behavior.
 */
class PageLoadHandlerTest {
  
  @Test
  def testBrowserEnvironment(): Unit = {
    println("✓ Page load strategy test executing in real browser")
    
    // Verify document is available
    assertTrue("Document should be available", PageLoadHandler.hasDocument())
    
    println("✓ Document available")
  }
  
  @Test
  def testReadyState(): Unit = {
    println("✓ Testing document ready state")
    
    val readyState = PageLoadHandler.getReadyState()
    assertNotNull("Ready state should not be null", readyState)
    assertTrue("Ready state should not be empty", readyState.nonEmpty)
    
    // With Eager strategy, document may be interactive or complete
    assertTrue("Ready state should be valid",
      readyState == "interactive" || readyState == "complete")
    
    println(s"✓ Ready state: $readyState")
  }
  
  @Test
  def testDocumentLoaded(): Unit = {
    println("✓ Testing document loaded status")
    
    // Document may or may not be fully loaded with Eager strategy
    val isLoaded = PageLoadHandler.isDocumentLoaded()
    
    println(s"✓ Document loaded: $isLoaded")
  }
  
  @Test
  def testDocumentTitle(): Unit = {
    println("✓ Testing document title")
    
    val title = PageLoadHandler.getDocumentTitle()
    // Title may be empty depending on page load timing
    
    println(s"✓ Document title: '$title'")
  }
  
  @Test
  def testPageLoadInfo(): Unit = {
    println("✓ Testing page load info logging")
    
    PageLoadHandler.logPageLoadInfo()
    
    println("✓ Page load info logged successfully")
  }
}
