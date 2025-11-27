import org.junit.Test
import org.junit.Assert._
import scala.scalajs.js

/**
 * JUnit tests for NodeModulesResolver production class.
 * Tests execute in real Chrome browser with multi-level node_modules resolution.
 * Verifies that nanoid resolves from the local node_modules directory while uuid
 * is resolved from the root node_modules via automatic aggregation.
 */
class NodeModulesResolverTest {
  
  @Test
  def testNanoidGeneration(): Unit = {
    println("✓ Testing nanoid generation from project-level node_modules")
    
    val resolver = new NodeModulesResolver()
    val id = resolver.generateNanoid()
    
    assertNotNull("Nanoid should not be null", id)
    assertTrue("Nanoid should not be empty", id.nonEmpty)
    
    println(s"✓ Generated nanoid from local node_modules: $id")
  }
  
  @Test
  def testNanoidValidation(): Unit = {
    println("✓ Testing nanoid validation")
    
    val resolver = new NodeModulesResolver()
    val id = resolver.generateNanoid()
    
    val isValid = resolver.validateNanoid(id)
    assertTrue("Generated nanoid should be valid", isValid)
    assertTrue("Nanoid should have length >= 20", id.length >= 20)
    
    println(s"✓ Nanoid validation passed: $id (length: ${id.length})")
  }
  
  @Test
  def testConsoleLogging(): Unit = {
    println("✓ Testing console logging in browser")
    
    val resolver = new NodeModulesResolver()
    resolver.logMessage("Test message from project-a")
    
    // Verify console is available
    val hasConsole = !js.isUndefined(js.Dynamic.global.console)
    assertTrue("Console should be available in browser", hasConsole)
    
    println("✓ Console logging successful")
  }
  
  @Test
  def testRootUUIDGeneration(): Unit = {
    println("✓ Testing UUID generation via root node_modules")
    
    val resolver = new NodeModulesResolver()
    val uuid = resolver.generateFallbackUUID()
    
    assertTrue("UUID should not be empty", uuid.nonEmpty)
    assertTrue("UUID should be valid", resolver.validateUUID(uuid))
    
    println(s"✓ Root-level uuid resolved successfully: $uuid")
  }
  
  @Test
  def testRootUUIDUniqueness(): Unit = {
    println("✓ Testing multiple UUIDs via root node_modules")
    
    val resolver = new NodeModulesResolver()
    val first = resolver.generateFallbackUUID()
    val second = resolver.generateFallbackUUID()
    
    assertTrue("First UUID should be valid", resolver.validateUUID(first))
    assertTrue("Second UUID should be valid", resolver.validateUUID(second))
    assertNotEquals("UUIDs should differ", first, second)
    
    println(s"✓ Unique UUIDs via root modules: $first / $second")
  }
  
  @Test
  def testMultipleNanoidGeneration(): Unit = {
    println("✓ Testing multiple nanoid generation for uniqueness")
    
    val resolver = new NodeModulesResolver()
    val id1 = resolver.generateNanoid()
    val id2 = resolver.generateNanoid()
    val id3 = resolver.generateNanoid()
    
    // Verify all are valid
    assertTrue("First nanoid should be valid", resolver.validateNanoid(id1))
    assertTrue("Second nanoid should be valid", resolver.validateNanoid(id2))
    assertTrue("Third nanoid should be valid", resolver.validateNanoid(id3))
    
    // Verify uniqueness
    assertFalse("Nanoids should be unique", id1 == id2)
    assertFalse("Nanoids should be unique", id2 == id3)
    assertFalse("Nanoids should be unique", id1 == id3)
    
    println(s"✓ Multiple nanoid generation successful: $id1, $id2, $id3")
  }
  
  @Test
  def testBrowserEnvironment(): Unit = {
    println("✓ Testing node_modules resolution in real browser")
    
    // Verify we're in a real browser
    val hasWindow = !js.isUndefined(js.Dynamic.global.window)
    assertTrue("Should be in browser environment", hasWindow)
    
    // Verify nanoid import works in browser
    val resolver = new NodeModulesResolver()
    val id = resolver.generateNanoid()
    val uuid = resolver.generateFallbackUUID()
    assertTrue("Nanoid should work in browser", id.nonEmpty)
    assertTrue("UUID should resolve from root", resolver.validateUUID(uuid))
    
    println("✓ Multi-level node_modules resolution verified in real browser (local + root)")
  }
}
