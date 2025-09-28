package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._

class ModuleResolverTest {

  @Test
  def testEmptyModuleResolver(): Unit = {
    val resolver = ModuleResolver.empty
    val json = resolver.generateImportMap()
    
    assertEquals("Empty ModuleResolver should generate empty import map", 
      """{"imports":{}}""", json)
  }

  @Test
  def testFromMap(): Unit = {
    val importMap = Map(
      "lodash" -> "https://cdn.skypack.dev/lodash",
      "uuid" -> "./vendor/uuid.js"
    )
    val resolver = ModuleResolver(importMap)
    val json = resolver.generateImportMap()
    
    assertTrue("Should contain lodash import", json.contains("lodash"))
    assertTrue("Should contain uuid import", json.contains("uuid"))
    assertTrue("Should contain lodash URL", json.contains("https://cdn.skypack.dev/lodash"))
    assertTrue("Should contain uuid URL", json.contains("http://localhost:8080/vendor/uuid.js"))
    assertTrue("Should be valid JSON format", json.startsWith("""{"imports":{"""))
    assertTrue("Should end JSON properly", json.endsWith("}}"))
  }

  @Test
  def testFromMapWithSpecialCharacters(): Unit = {
    val importMap = Map(
      "test\"quote" -> "https://example.com/test\"file.js",
      "test\nline" -> "https://example.com/test\nfile.js",
      "test\\slash" -> "https://example.com/test\\file.js"
    )
    val resolver = ModuleResolver(importMap)
    val json = resolver.generateImportMap()
    
    // Should properly escape quotes, newlines, and backslashes
    assertTrue("Should escape quotes", json.contains("\\\""))
    assertTrue("Should escape newlines", json.contains("\\n"))
    assertTrue("Should escape backslashes", json.contains("\\\\"))
    assertTrue("Should be valid JSON", json.startsWith("""{"imports":{"""))
  }

  @Test
  def testFromMapDetailed(): Unit = {
    val importMap = Map(
      "lodash" -> "https://cdn.skypack.dev/lodash",
      "uuid" -> "./vendor/uuid.js"
    )
    val resolver = ModuleResolver(importMap)
    val result = resolver.generateImportMap()
    
    assertTrue("Should contain lodash mapping", result.contains("\"lodash\":\"https://cdn.skypack.dev/lodash\""))
    assertTrue("Should contain uuid mapping with server URL", result.contains("\"uuid\":\"http://localhost:8080/vendor/uuid.js\""))
  }

  @Test
  def testEmptyMap(): Unit = {
    val resolver = ModuleResolver(Map.empty[String, String])
    val json = resolver.generateImportMap()
    
    assertEquals("Empty map should generate empty import map", 
      """{"imports":{}}""", json)
  }

  @Test
  def testSingleEntry(): Unit = {
    val resolver = ModuleResolver(Map("single" -> "https://example.com/single.js"))
    val json = resolver.generateImportMap()
    
    assertEquals("Single entry should be formatted correctly", 
      """{"imports":{"single":"https://example.com/single.js"}}""", json)
  }

  @Test
  def testMultipleEntries(): Unit = {
    val importMap = Map(
      "a" -> "https://example.com/a.js",
      "b" -> "https://example.com/b.js",
      "c" -> "https://example.com/c.js"
    )
    val resolver = ModuleResolver(importMap)
    val json = resolver.generateImportMap()
    
    // All entries should be present (order may vary)
    assertTrue("Should contain entry a", json.contains("\"a\":\"https://example.com/a.js\""))
    assertTrue("Should contain entry b", json.contains("\"b\":\"https://example.com/b.js\""))
    assertTrue("Should contain entry c", json.contains("\"c\":\"https://example.com/c.js\""))
    assertTrue("Should be valid JSON format", json.startsWith("""{"imports":{"""))
    assertTrue("Should end JSON properly", json.endsWith("}}"))
  }

  @Test
  def testScopedPackageNames(): Unit = {
    val importMap = Map(
      "@scope/package" -> "https://cdn.example.com/@scope/package/index.js",
      "regular-package" -> "https://cdn.example.com/regular-package/index.js"
    )
    val resolver = ModuleResolver(importMap)
    val json = resolver.generateImportMap()
    
    assertTrue("Should handle scoped package names", json.contains("@scope/package"))
    assertTrue("Should handle regular package names", json.contains("regular-package"))
    assertTrue("Should contain scoped package URL", 
      json.contains("https://cdn.example.com/@scope/package/index.js"))
  }

  @Test
  def testUtilEscaping(): Unit = {
    // Test that we're using Util.escapeJs for consistent escaping
    val importMap = Map(
      "test</script>" -> "https://example.com/test</script>.js",
      "test<!--" -> "https://example.com/test<!--.js"
    )
    val resolver = ModuleResolver(importMap)
    val json = resolver.generateImportMap()
    
    // Should escape HTML/script breaking sequences like Util.escapeJs does
    assertTrue("Should escape </script>", json.contains("<\\/script>"))
    assertTrue("Should escape <!--", json.contains("\\x3C!--"))
  }
}