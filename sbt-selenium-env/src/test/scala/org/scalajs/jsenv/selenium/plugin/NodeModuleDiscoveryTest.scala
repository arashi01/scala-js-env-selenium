package org.scalajs.jsenv.selenium.plugin

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

import org.scalajs.jsenv.selenium.plugin.TestUtilities.TestLogger

import org.junit.Assert.*
import org.junit.Test

class NodeModuleDiscoveryTest {

  @Test
  def testEmptyNodeModules(): Unit = {
    val logger = new TestLogger
    val importMap = NodeModuleDiscovery.generateImportMap(None, logger)

    assertTrue("Empty import map should be empty", importMap.isEmpty)
    assertTrue(
      "Should log no node_modules directory",
      logger.messages.exists(_.contains("No node_modules directory specified"))
    )
  }

  @Test
  def testNonExistentNodeModules(): Unit = {
    val logger = new TestLogger
    val nonExistentDir = new File("/tmp/non-existent-" + System.currentTimeMillis())
    val importMap = NodeModuleDiscovery.generateImportMap(Some(nonExistentDir), logger)

    assertTrue("Import map should be empty for non-existent directory", importMap.isEmpty)
    assertTrue(
      "Should warn about non-existent directory",
      logger.messages.exists(_.contains("does not exist"))
    )
  }

  @Test
  def testSimplePackageResolution(): Unit = {
    val tempDir = Files.createTempDirectory("node-module-discovery-test")
    val nodeModules = tempDir.resolve("node_modules")
    val lodashDir = nodeModules.resolve("lodash")
    Files.createDirectories(lodashDir)

    try {
      // Create package.json
      val packageJson = lodashDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "lodash",
          |  "main": "lodash.js"
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      // Create main file
      val mainFile = lodashDir.resolve("lodash.js")
      Files.write(mainFile, "export default {};".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      assertTrue("Import map should contain lodash", importMap.contains("lodash"))
      assertEquals(
        "Should map to correct path",
        "node_modules/lodash/lodash.js",
        importMap("lodash")
      )
      assertTrue(
        "Should log scanning message",
        logger.messages.exists(_.contains("Scanning node_modules"))
      )
    } finally {
      // Cleanup
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testModuleFieldPreference(): Unit = {
    val tempDir = Files.createTempDirectory("node-module-discovery-test")
    val nodeModules = tempDir.resolve("node_modules")
    val packageDir = nodeModules.resolve("test-pkg")
    Files.createDirectories(packageDir)

    try {
      // Create package.json with both main and module
      val packageJson = packageDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "test-pkg",
          |  "main": "dist/cjs/index.js",
          |  "module": "dist/esm/index.js"
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      // Create both files
      Files.createDirectories(packageDir.resolve("dist/cjs"))
      Files.createDirectories(packageDir.resolve("dist/esm"))
      Files.write(packageDir.resolve("dist/cjs/index.js"), "module.exports = {};".getBytes(StandardCharsets.UTF_8))
      Files.write(packageDir.resolve("dist/esm/index.js"), "export default {};".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      assertTrue("Import map should contain test-pkg", importMap.contains("test-pkg"))
      assertEquals(
        "Should prefer module field",
        "node_modules/test-pkg/dist/esm/index.js",
        importMap("test-pkg")
      )
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testStringExportsField(): Unit = {
    val tempDir = Files.createTempDirectory("node-module-discovery-test")
    val nodeModules = tempDir.resolve("node_modules")
    val packageDir = nodeModules.resolve("simple-exports")
    Files.createDirectories(packageDir)

    try {
      // Create package.json with string exports
      val packageJson = packageDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "simple-exports",
          |  "exports": "./lib/index.js"
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      // Create export file
      Files.createDirectories(packageDir.resolve("lib"))
      Files.write(packageDir.resolve("lib/index.js"), "export default {};".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      assertTrue("Import map should contain simple-exports", importMap.contains("simple-exports"))
      assertEquals(
        "Should use exports field",
        "node_modules/simple-exports/lib/index.js",
        importMap("simple-exports")
      )
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testFlatExportsMapping(): Unit = {
    val tempDir = Files.createTempDirectory("node-module-discovery-test")
    val nodeModules = tempDir.resolve("node_modules")
    val packageDir = nodeModules.resolve("multi-exports")
    Files.createDirectories(packageDir)

    try {
      // Create package.json with flat exports mapping
      val packageJson = packageDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "multi-exports",
          |  "exports": {
          |    ".": "./index.js",
          |    "./utils": "./lib/utils.js"
          |  }
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      // Create export files
      Files.write(packageDir.resolve("index.js"), "export default {};".getBytes(StandardCharsets.UTF_8))
      Files.createDirectories(packageDir.resolve("lib"))
      Files.write(packageDir.resolve("lib/utils.js"), "export const utils = {};".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      assertTrue("Import map should contain main export", importMap.contains("multi-exports"))
      assertEquals(
        "Should map main export correctly",
        "node_modules/multi-exports/index.js",
        importMap("multi-exports")
      )
      assertTrue("Import map should contain subpath export", importMap.contains("multi-exports/utils"))
      assertEquals(
        "Should map subpath export correctly",
        "node_modules/multi-exports/lib/utils.js",
        importMap("multi-exports/utils")
      )
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testScopedPackages(): Unit = {
    val tempDir = Files.createTempDirectory("node-module-discovery-test")
    val nodeModules = tempDir.resolve("node_modules")
    val scopeDir = nodeModules.resolve("@scope")
    val packageDir = scopeDir.resolve("package")
    Files.createDirectories(packageDir)

    try {
      // Create scoped package
      val packageJson = packageDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "@scope/package",
          |  "main": "index.js"
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      Files.write(packageDir.resolve("index.js"), "export default {};".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      assertTrue("Import map should contain scoped package", importMap.contains("@scope/package"))
      assertEquals(
        "Should map scoped package correctly",
        "node_modules/@scope/package/index.js",
        importMap("@scope/package")
      )
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testComplexConditionalExports(): Unit = {
    val tempDir = Files.createTempDirectory("node-module-discovery-test")
    val nodeModules = tempDir.resolve("node_modules")
    val packageDir = nodeModules.resolve("complex-exports")
    Files.createDirectories(packageDir)

    try {
      // Create package.json with conditional exports
      val packageJson = packageDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "complex-exports",
          |  "exports": {
          |    ".": {
          |      "import": "./esm/index.js",
          |      "require": "./cjs/index.js",
          |      "default": "./lib/index.js"
          |    },
          |    "./feature": "./lib/feature.js"
          |  }
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      // Create files for different conditions
      Files.createDirectories(packageDir.resolve("esm"))
      Files.createDirectories(packageDir.resolve("cjs"))
      Files.createDirectories(packageDir.resolve("lib"))

      Files.write(packageDir.resolve("esm/index.js"), "export default {};".getBytes(StandardCharsets.UTF_8))
      Files.write(packageDir.resolve("cjs/index.js"), "module.exports = {};".getBytes(StandardCharsets.UTF_8))
      Files.write(packageDir.resolve("lib/index.js"), "export default {};".getBytes(StandardCharsets.UTF_8))
      Files.write(packageDir.resolve("lib/feature.js"), "export const feature = {};".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      // Our enhanced NodeModuleDiscovery should handle these patterns
      assertTrue("Import map should contain the package", importMap.contains("complex-exports"))
      assertTrue("Import map should contain feature subpath", importMap.contains("complex-exports/feature"))
      assertEquals(
        "Should map feature subpath correctly",
        "node_modules/complex-exports/lib/feature.js",
        importMap("complex-exports/feature")
      )
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testMissingFiles(): Unit = {
    val tempDir = Files.createTempDirectory("node-module-discovery-test")
    val nodeModules = tempDir.resolve("node_modules")
    val packageDir = nodeModules.resolve("missing-files")
    Files.createDirectories(packageDir)

    try {
      // Create package.json pointing to non-existent files
      val packageJson = packageDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "missing-files",
          |  "main": "non-existent.js",
          |  "module": "also-missing.js"
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      // Don't create the referenced files

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      // Should fallback to index.js when referenced files don't exist
      assertTrue("Import map should contain package with fallback", importMap.contains("missing-files"))
      assertEquals(
        "Should fallback to index.js",
        "node_modules/missing-files/index.js",
        importMap("missing-files")
      )
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testMalformedPackageJson(): Unit = {
    val tempDir = Files.createTempDirectory("node-module-discovery-test")
    val nodeModules = tempDir.resolve("node_modules")
    val packageDir = nodeModules.resolve("malformed")
    Files.createDirectories(packageDir)

    try {
      // Create invalid package.json
      val packageJson = packageDir.resolve("package.json")
      Files.write(packageJson, "{ invalid json".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      // Should handle malformed JSON gracefully - package should be ignored
      assertFalse("Malformed package should be ignored", importMap.contains("malformed"))
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testCrossPlatformPathHandling(): Unit = {
    val tempDir = Files.createTempDirectory("cross-platform-path-test")
    val nodeModules = tempDir.resolve("node_modules")
    val packageDir = nodeModules.resolve("test-package")
    Files.createDirectories(packageDir)

    try {
      // Create package with nested paths that test platform-specific handling
      val packageJson = packageDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "test-package",
          |  "main": "lib/index.js",
          |  "exports": {
          |    ".": "./lib/index.js",
          |    "./sub": "./lib/sub/feature.js",
          |    "./deep/nested": "./lib/very/deep/nested/module.js"
          |  }
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      // Create nested directory structure with various path depths
      Files.createDirectories(packageDir.resolve("lib/sub"))
      Files.createDirectories(packageDir.resolve("lib/very/deep/nested"))
      Files.write(packageDir.resolve("lib/index.js"), "export default {};".getBytes(StandardCharsets.UTF_8))
      Files.write(packageDir.resolve("lib/sub/feature.js"), "export const feature = {};".getBytes(StandardCharsets.UTF_8))
      Files.write(packageDir.resolve("lib/very/deep/nested/module.js"), "export const deep = {};".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      // Verify that URLs use forward slashes regardless of platform
      assertTrue("Import map should contain main package", importMap.contains("test-package"))
      assertTrue("Import map should contain subpath", importMap.contains("test-package/sub"))
      assertTrue("Import map should contain deep nested path", importMap.contains("test-package/deep/nested"))

      // Verify URLs use forward slashes (not platform-specific separators)
      val mainUrl = importMap("test-package")
      val subUrl = importMap("test-package/sub")
      val deepUrl = importMap("test-package/deep/nested")

      assertTrue("Main URL should use forward slashes", mainUrl.contains("lib/index.js"))
      assertTrue("Sub URL should use forward slashes", subUrl.contains("lib/sub/feature.js"))
      assertTrue("Deep URL should use forward slashes", deepUrl.contains("lib/very/deep/nested/module.js"))

      // Verify no backslashes in any URLs (Windows path separator)
      assertFalse("Main URL should not contain backslashes", mainUrl.contains("\\"))
      assertFalse("Sub URL should not contain backslashes", subUrl.contains("\\"))
      assertFalse("Deep URL should not contain backslashes", deepUrl.contains("\\"))

      // Verify URLs are properly encoded for HTTP
      assertTrue("Paths should start at node_modules root", mainUrl.startsWith("node_modules/"))
      assertTrue("Paths should be well-formed", mainUrl.contains("node_modules/test-package/"))

    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testWindowsStylePaths(): Unit = {
    // Test that Windows-style paths in package.json are properly converted to forward slashes
    val tempDir = Files.createTempDirectory("windows-path-test")
    val nodeModules = tempDir.resolve("node_modules")
    val packageDir = nodeModules.resolve("windows-package")
    Files.createDirectories(packageDir)

    try {
      // Create package.json with backslash paths (as might be authored on Windows)
      val packageJson = packageDir.resolve("package.json")
      Files.write(
        packageJson,
        """{
          |  "name": "windows-package",
          |  "main": "dist\\cjs\\index.js",
          |  "module": "dist\\esm\\index.js",
          |  "exports": {
          |    ".": "./dist\\esm\\index.js",
          |    "./utils": "./dist\\esm\\utils\\helper.js"
          |  }
          |}""".stripMargin.getBytes(StandardCharsets.UTF_8)
      )

      // Create the actual file structure
      Files.createDirectories(packageDir.resolve("dist/cjs"))
      Files.createDirectories(packageDir.resolve("dist/esm/utils"))
      Files.write(packageDir.resolve("dist/esm/index.js"), "export default {};".getBytes(StandardCharsets.UTF_8))
      Files.write(packageDir.resolve("dist/esm/utils/helper.js"), "export const helper = {};".getBytes(StandardCharsets.UTF_8))

      val logger = new TestLogger
      val importMap = NodeModuleDiscovery.generateImportMap(Some(nodeModules.toFile), logger)

      assertTrue("Should contain windows-package", importMap.contains("windows-package"))
      assertTrue("Should contain utils subpath", importMap.contains("windows-package/utils"))

      val mainUrl = importMap("windows-package")
      val utilsUrl = importMap("windows-package/utils")

      // URLs should always use forward slashes regardless of input
      assertTrue("Main URL should use forward slashes", mainUrl.contains("dist/esm/index.js"))
      assertTrue("Utils URL should use forward slashes", utilsUrl.contains("dist/esm/utils/helper.js"))
      assertFalse("Main URL should not contain backslashes", mainUrl.contains("\\"))
      assertFalse("Utils URL should not contain backslashes", utilsUrl.contains("\\"))

    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }
}