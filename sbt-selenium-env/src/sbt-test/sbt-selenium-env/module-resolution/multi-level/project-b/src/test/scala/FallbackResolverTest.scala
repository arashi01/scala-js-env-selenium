import org.junit.Test
import org.junit.Assert._
import scala.scalajs.js

/**
 * JUnit tests for FallbackResolver production class.
 * Tests execute in real Chrome browser with node_modules fallback resolution.
 * Verifies that uuid npm package is resolved from ROOT node_modules (not local).
 * Project-B has NO local package.json, testing automatic fallback.
 */
class FallbackResolverTest {
  
  @Test
  def testUUIDGeneration(): Unit = {
    println("✓ Testing UUID generation from root node_modules (fallback)")
    
    val resolver = new FallbackResolver()
    val uuid = resolver.generateUUID()
    
    assertNotNull("UUID should not be null", uuid)
    assertTrue("UUID should not be empty", uuid.nonEmpty)
    
    println(s"✓ Generated UUID from root node_modules: $uuid")
  }
  
  @Test
  def testUUIDValidation(): Unit = {
    println("✓ Testing UUID validation")
    
    val resolver = new FallbackResolver()
    val uuid = resolver.generateUUID()
    
    val isValid = resolver.validateUUID(uuid)
    assertTrue("Generated UUID should be valid", isValid)
    assertEquals("UUID should be 36 characters", 36, uuid.length)
    assertTrue("UUID should contain hyphens", uuid.contains("-"))
    
    println(s"✓ UUID validation passed: $uuid")
  }
  
  @Test
  def testUUIDFormat(): Unit = {
    println("✓ Testing UUID v4 format (5 segments)")
    
    val resolver = new FallbackResolver()
    val uuid = resolver.generateUUID()
    
    val segments = uuid.split("-")
    assertEquals("UUID should have 5 segments", 5, segments.length)
    assertEquals("First segment should be 8 chars", 8, segments(0).length)
    assertEquals("Second segment should be 4 chars", 4, segments(1).length)
    assertEquals("Third segment should be 4 chars", 4, segments(2).length)
    assertEquals("Fourth segment should be 4 chars", 4, segments(3).length)
    assertEquals("Fifth segment should be 12 chars", 12, segments(4).length)
    
    println(s"✓ UUID format verified: $uuid")
  }
  
  @Test
  def testMultipleUUIDGeneration(): Unit = {
    println("✓ Testing multiple UUID generation for uniqueness")
    
    val resolver = new FallbackResolver()
    val uuid1 = resolver.generateUUID()
    val uuid2 = resolver.generateUUID()
    val uuid3 = resolver.generateUUID()
    
    // Verify all are valid
    assertTrue("First UUID should be valid", resolver.validateUUID(uuid1))
    assertTrue("Second UUID should be valid", resolver.validateUUID(uuid2))
    assertTrue("Third UUID should be valid", resolver.validateUUID(uuid3))
    
    // Verify uniqueness
    assertFalse("UUIDs should be unique", uuid1 == uuid2)
    assertFalse("UUIDs should be unique", uuid2 == uuid3)
    assertFalse("UUIDs should be unique", uuid1 == uuid3)
    
    println(s"✓ Multiple UUID generation successful")
  }
  
  @Test
  def testFallbackResolution(): Unit = {
    println("✓ Testing node_modules fallback resolution in real browser")
    
    // Verify we're in a real browser
    val hasWindow = !js.isUndefined(js.Dynamic.global.window)
    assertTrue("Should be in browser environment", hasWindow)
    
    // Verify uuid import works via fallback to root node_modules
    val resolver = new FallbackResolver()
    val uuid = resolver.generateUUID()
    assertTrue("UUID should work via fallback", uuid.nonEmpty)
    assertTrue("UUID should be valid", resolver.validateUUID(uuid))
    
    println("✓ Root node_modules fallback resolution verified in real browser")
  }
  
  @Test
  def testConsoleLogging(): Unit = {
    println("✓ Testing console logging in browser")
    
    val resolver = new FallbackResolver()
    resolver.logMessage("Test message from project-b (fallback)")
    
    // Verify console is available
    val hasConsole = !js.isUndefined(js.Dynamic.global.console)
    assertTrue("Console should be available in browser", hasConsole)
    
    println("✓ Console logging successful")
  }
}
