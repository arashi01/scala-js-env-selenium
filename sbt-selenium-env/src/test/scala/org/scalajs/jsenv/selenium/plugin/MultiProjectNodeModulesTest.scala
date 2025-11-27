package org.scalajs.jsenv.selenium.plugin

import java.io.File
import java.nio.file.Files
import java.nio.file.Path

import org.scalajs.jsenv.selenium.plugin.TestUtilities.TestLogger

import org.junit.Assert.*
import org.junit.Test

class MultiProjectNodeModulesTest {

  @Test
  def testPreferProjectNodeModulesOverRoot(): Unit = {
    val logger = new TestLogger
    val tempDir = Files.createTempDirectory("multi-project-test")

    try {
      // Create root node_modules with lodash
      val rootNodeModules = tempDir.resolve("node_modules")
      val rootLodash = rootNodeModules.resolve("lodash")
      Files.createDirectories(rootLodash)
      Files.writeString(rootLodash.resolve("package.json"),
        """{"name": "lodash", "version": "4.17.21", "main": "lodash.js"}""")
      Files.writeString(rootLodash.resolve("lodash.js"), "module.exports = {};")

      // Create project-level node_modules with uuid
      val projectDir = tempDir.resolve("subproject")
      val projectNodeModules = projectDir.resolve("node_modules")
      val projectUuid = projectNodeModules.resolve("uuid")
      Files.createDirectories(projectUuid)
      Files.writeString(projectUuid.resolve("package.json"),
        """{"name": "uuid", "version": "9.0.0", "main": "index.js"}""")
      Files.writeString(projectUuid.resolve("index.js"), "export function v4() { return 'test'; }")

      // Test: project node_modules should be preferred over root
      val projectImportMap = NodeModuleDiscovery.generateImportMap(List(projectNodeModules.toFile), logger)
      val rootImportMap = NodeModuleDiscovery.generateImportMap(List(rootNodeModules.toFile), logger)

      // Project should have uuid but not lodash
      assertTrue("Project should have uuid in import map", projectImportMap.contains("uuid"))
      assertFalse("Project should not have lodash in import map", projectImportMap.contains("lodash"))

      // Root should have lodash but not uuid
      assertTrue("Root should have lodash in import map", rootImportMap.contains("lodash"))
      assertFalse("Root should not have uuid in import map", rootImportMap.contains("uuid"))

    } finally {
      // Clean up
      def deleteRecursively(path: Path): Unit = {
        if (Files.exists(path)) {
          if (Files.isDirectory(path)) {
            val stream = Files.list(path)
            try {
              stream.forEach(deleteRecursively)
            } finally {
              stream.close()
            }
          }
          Files.delete(path)
        }
      }

      deleteRecursively(tempDir)
    }
  }

  @Test
  def testNodeModulesPathGeneration(): Unit = {
    val logger = new TestLogger
    val tempDir = Files.createTempDirectory("node-modules-paths-test")

    try {
      // Create a nested directory structure with packages
      val nodeModules = tempDir.resolve("node_modules")
      val lodashDir = nodeModules.resolve("lodash")
      val scopedDir = nodeModules.resolve("@types")
      val typesNodeDir = scopedDir.resolve("node")

      Files.createDirectories(lodashDir)
      Files.createDirectories(typesNodeDir)

      // Create package.json files
      Files.writeString(lodashDir.resolve("package.json"),
        """{"name": "lodash", "version": "4.17.21", "main": "./lodash.js"}""")
      Files.writeString(lodashDir.resolve("lodash.js"), "module.exports = {};")

      Files.writeString(typesNodeDir.resolve("package.json"),
        """{"name": "@types/node", "version": "18.0.0", "main": "index.d.ts"}""")
      Files.writeString(typesNodeDir.resolve("index.d.ts"), "declare module 'node' {}")

      val importMap = NodeModuleDiscovery.generateImportMap(List(nodeModules.toFile), logger)

      // Check that paths use forward slashes and proper node_modules prefix
      val lodashPath = importMap.get("lodash")
      val typesNodePath = importMap.get("@types/node")

      assertTrue("Should have lodash entry", lodashPath.isDefined)
      assertTrue("Should have @types/node entry", typesNodePath.isDefined)

      assertTrue("Lodash path should start with node_modules/", lodashPath.get.startsWith("node_modules/"))
      assertTrue("@types/node path should start with node_modules/", typesNodePath.get.startsWith("node_modules/"))

      assertTrue("Lodash path should use forward slashes", lodashPath.get.contains("lodash/lodash.js"))
      assertTrue("@types/node path should use forward slashes",
        typesNodePath.get.contains("@types/node/index.d.ts"))

      assertFalse("Paths should not contain backslashes", lodashPath.get.contains("\\"))
      assertFalse("Paths should not contain backslashes", typesNodePath.get.contains("\\"))

    } finally {
      // Clean up
      def deleteRecursively(path: Path): Unit = {
        if (Files.exists(path)) {
          if (Files.isDirectory(path)) {
            val stream = Files.list(path)
            try {
              stream.forEach(deleteRecursively)
            } finally {
              stream.close()
            }
          }
          Files.delete(path)
        }
      }

      deleteRecursively(tempDir)
    }
  }

  @Test
  def testCombinedNodeModulesResolutionOrder(): Unit = {
    val logger = new TestLogger
    val tempDir = Files.createTempDirectory("node-modules-order-test")

    try {
      val rootNodeModules = tempDir.resolve("node_modules")
      val projectDir = tempDir.resolve("sub-project")
      val projectNodeModules = projectDir.resolve("node_modules")

      val rootShared = rootNodeModules.resolve("shared-pkg")
      val projectShared = projectNodeModules.resolve("shared-pkg")
      val rootOnly = rootNodeModules.resolve("root-only")

      Files.createDirectories(rootShared)
      Files.createDirectories(projectShared)
      Files.createDirectories(rootOnly)

      // Root shared package references root-entry.js
      Files.writeString(rootShared.resolve("package.json"),
        """{"name":"shared-pkg","main":"./root-entry.js"}""")
      Files.writeString(rootShared.resolve("root-entry.js"), "export const value = 'root';")

      // Project shared package references project-entry.js (should win)
      Files.writeString(projectShared.resolve("package.json"),
        """{"name":"shared-pkg","main":"./project-entry.js"}""")
      Files.writeString(projectShared.resolve("project-entry.js"), "export const value = 'project';")

      // Root-only package exists only at root
      Files.writeString(rootOnly.resolve("package.json"),
        """{"name":"root-only","main":"./index.js"}""")
      Files.writeString(rootOnly.resolve("index.js"), "export const value = 'root-only';")

      val importMap = NodeModuleDiscovery.generateImportMap(
        List(projectNodeModules.toFile, rootNodeModules.toFile),
        logger
      )

      assertTrue("Combined import map should include shared package", importMap.contains("shared-pkg"))
      assertEquals(
        "Project node_modules should take precedence for shared packages",
        "node_modules/shared-pkg/project-entry.js",
        importMap("shared-pkg")
      )

      assertTrue("Root-only dependency should still be discovered", importMap.contains("root-only"))
      assertEquals(
        "Root-only dependency should point to root entry",
        "node_modules/root-only/index.js",
        importMap("root-only")
      )
    } finally {
      def deleteRecursively(path: Path): Unit = {
        if (Files.exists(path)) {
          if (Files.isDirectory(path)) {
            val stream = Files.list(path)
            try stream.forEach(deleteRecursively)
            finally stream.close()
          }
          Files.delete(path)
        }
      }

      deleteRecursively(tempDir)
    }
  }

  @Test
  def testNonExistentNodeModulesHandling(): Unit = {
    val logger = new TestLogger
    val nonExistentDir = new File("/path/that/does/not/exist/node_modules")

    val importMap = NodeModuleDiscovery.generateImportMap(List(nonExistentDir), logger)

    assertTrue("Non-existent node_modules should result in empty import map", importMap.isEmpty)

    val warningMessages = logger.messages.filter(msg => msg.toLowerCase.contains("warn"))
    assertTrue("Should log warning for non-existent directory", warningMessages.nonEmpty)
    assertTrue("Warning should mention directory doesn't exist",
      warningMessages.exists(_.contains("does not exist")))
  }

  @Test
  def testNoneNodeModulesHandling(): Unit = {
    val logger = new TestLogger

    val importMap = NodeModuleDiscovery.generateImportMap(Nil, logger)

    assertTrue("None node_modules should result in empty import map", importMap.isEmpty)

    val debugMessages = logger.messages.filter(msg => msg.toLowerCase.contains("debug"))
    assertTrue("Should log debug message for None", debugMessages.nonEmpty)
    assertTrue("Debug should mention discovery failure",
      debugMessages.exists(_.contains("No node_modules directories discovered")))
  }
}