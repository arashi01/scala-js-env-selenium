package org.scalajs.test.esmodules

import org.junit.Test
import org.junit.Assert._
import scala.scalajs.js

// Import the JS facade objects from production code
// These contain the @JSImport declarations for npm packages
import org.scalajs.test.esmodules.{Lodash, UUIDv4, Nanoid}

/**
 * JUnit tests for ES Module imports with real npm packages.
 * Tests execute in real Chrome browser with ES modules.
 * Verifies that uuid, nanoid, and lodash-es npm packages are properly resolved and linked.
 */
class ESModuleImporterTest {
  
  @Test
  def testBrowserEnvironment(): Unit = {
    println("✓ ES Module test executing in real browser")
    
    // Verify we're in a browser
    val hasWindow = !js.isUndefined(js.Dynamic.global.window)
    assertTrue("Window should be available in browser", hasWindow)
    
    val hasNavigator = !js.isUndefined(js.Dynamic.global.navigator)
    assertTrue("Navigator should be available", hasNavigator)
    
    println("✓ Browser environment verified")
  }
  
  @Test
  def testLodashESImport(): Unit = {
    println("✓ Testing lodash-es npm package import")
    
    // Test lodash-es map function with real npm package
    val input = js.Array(1, 2, 3, 4)
    val result = Lodash.map[Int, Int](input, (x: Int) => x * 2)
    
    assertEquals("Lodash map should double values", 4, result.length)
    assertEquals("First element should be 2", 2, result(0))
    assertEquals("Second element should be 4", 4, result(1))
    assertEquals("Third element should be 6", 6, result(2))
    assertEquals("Fourth element should be 8", 8, result(3))
    
    println(s"✓ lodash-es import successful: [${result.mkString(", ")}]")
  }
  
  @Test
  def testUUIDImport(): Unit = {
    println("✓ Testing uuid npm package import")
    
    // Test UUID v4 generation from npm package
    val uuid = UUIDv4()
    
    assertNotNull("UUID should not be null", uuid)
    assertTrue("UUID should not be empty", uuid.nonEmpty)
    assertTrue("UUID should have hyphens", uuid.contains("-"))
    assertEquals("UUID should be 36 characters", 36, uuid.length)
    
    println(s"✓ uuid import successful: $uuid")
  }
  
  @Test
  def testNanoidImport(): Unit = {
    println("✓ Testing nanoid npm package import")
    
    // Test nanoid generation from npm package
    val id = Nanoid()
    
    assertNotNull("Nanoid should not be null", id)
    assertTrue("Nanoid should not be empty", id.nonEmpty)
    assertTrue("Nanoid should have reasonable length", id.length >= 20)
    
    println(s"✓ nanoid import successful: $id (length: ${id.length})")
  }
  
  @Test
  def testMultipleImportsIntegration(): Unit = {
    println("✓ Testing multiple npm package imports together")
    
    // Generate multiple IDs using different npm packages
    val uuid1 = UUIDv4()
    val uuid2 = UUIDv4()
    val nanoid1 = Nanoid()
    val nanoid2 = Nanoid()
    
    // Verify they're different
    assertFalse("UUIDs should be unique", uuid1 == uuid2)
    assertFalse("Nanoids should be unique", nanoid1 == nanoid2)
    
    // Test lodash with the IDs
    val ids = js.Array(uuid1, nanoid1, uuid2, nanoid2)
    val uppercased = Lodash.map[String, String](ids, (s: String) => s.toUpperCase())
    
    assertEquals("Should have 4 items", 4, uppercased.length)
    assertTrue("First should be uppercase", uppercased(0) == uuid1.toUpperCase())
    
    println("✓ Multiple npm package imports integration successful")
  }
}
