package org.scalajs.test.basic

import scala.scalajs.js
import org.junit.Test
import org.junit.Assert._

class BasicIntegrationTest {
  
  @Test
  def testBasicScalaJsExecution(): Unit = {
    println("✓ Basic Scala.js integration test executing in real browser via Selenium")
    
    // Test basic JavaScript interop
    val jsArray = js.Array(1, 2, 3, 4, 5)
    val sum = jsArray.foldLeft(0)(_ + _)
    assertEquals("Array sum should be 15", 15, sum)
    
    // Test DOM availability in browser
    val hasDocument = !js.isUndefined(js.Dynamic.global.document)
    assertTrue("Document object should be available in browser", hasDocument)
    
    // Test window object
    val hasWindow = !js.isUndefined(js.Dynamic.global.window)
    assertTrue("Window object should be available in browser", hasWindow)
    
    println(s"✓ Basic integration test passed: sum=$sum, hasDocument=$hasDocument, hasWindow=$hasWindow")
  }
  
  @Test
  def testDOMManipulation(): Unit = {
    println("✓ Testing DOM manipulation in real browser")
    
    val document = js.Dynamic.global.document
    val body = document.body
    assertNotNull("Body element should exist", body)
    
    // Create a test element
    val div = document.createElement("div")
    div.id = "test-div"
    div.textContent = "Selenium Test"
    body.appendChild(div)
    
    // Verify element was added
    val retrieved = document.getElementById("test-div")
    assertNotNull("Created element should be retrievable", retrieved)
    assertEquals("Element text should match", "Selenium Test", retrieved.textContent.asInstanceOf[String])
    
    println("✓ DOM manipulation test passed")
  }
}
