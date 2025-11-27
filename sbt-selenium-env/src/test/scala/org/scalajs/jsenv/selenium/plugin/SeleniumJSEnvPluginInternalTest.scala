package org.scalajs.jsenv.selenium.plugin

import java.io.File
import java.nio.file.Files

import org.scalajs.jsenv.selenium.*
import org.scalajs.jsenv.selenium.plugin.TestUtilities.TestLogger

import org.junit.Assert.*
import org.junit.Test

class SeleniumJSEnvPluginInternalTest {

  private val logger = new TestLogger

  private def baseConfig: SeleniumConfig =
    SeleniumConfig.default.configureRuntime(_.configureModule(_.withServerConfig(Server.Disabled)))

  private def autoInputs(nodeModules: List[File] = Nil, importMap: Map[String, String] = Map.empty): SeleniumJSEnvPluginInternal.AutoInputs =
    SeleniumJSEnvPluginInternal.AutoInputs(nodeModules, importMap)

  @Test
  def materializeConfigPreservesServer(): Unit = {
    val resolved = SeleniumJSEnvPluginInternal.materializeConfig(baseConfig, autoInputs(), logger)
    assertEquals(Server.Disabled, resolved.runtime.module.serverConfig)
  }

  @Test
  def materializeConfigAppliesAutoNodeModulesAndImportMap(): Unit = {
    val projectModules = Files.createTempDirectory("project-node-modules").toFile
    val rootModules = Files.createTempDirectory("root-node-modules").toFile
    val generatedMap = Map("foo" -> "foo/index.js", "bar" -> "https://cdn/bar.js")

    try {
      val resolved = SeleniumJSEnvPluginInternal.materializeConfig(
        baseConfig,
        autoInputs(List(projectModules, rootModules), generatedMap),
        logger
      )

      val expectedPaths = List(projectModules.toPath.toAbsolutePath, rootModules.toPath.toAbsolutePath)
      val actualPaths = resolved.runtime.module.nodeModulesPaths.map(_.toAbsolutePath)

      assertEquals(expectedPaths, actualPaths)
      assertEquals(generatedMap, resolved.runtime.module.moduleResolver.importMap)
    } finally {
      Files.deleteIfExists(projectModules.toPath)
      Files.deleteIfExists(rootModules.toPath)
    }
  }

  @Test
  def materializeConfigDoesNotOverrideUserProvidedModuleData(): Unit = {
    val tmpDir = Files.createTempDirectory("custom-node-modules").toFile
    val customResolver = ModuleResolver(Map("custom" -> "./custom.js"))

    try {
      val userConfig = baseConfig.configureRuntime(
        _.configureModule(
          _.withNodeModulesPaths(List(tmpDir.toPath)).withModuleResolver(customResolver)
        )
      )

      val resolved = SeleniumJSEnvPluginInternal.materializeConfig(
        userConfig,
        autoInputs(List(new File("ignored")), Map("ignored" -> "ignored.js")),
        logger
      )

      assertEquals(List(tmpDir.toPath), resolved.runtime.module.nodeModulesPaths)
      assertEquals(customResolver.importMap, resolved.runtime.module.moduleResolver.importMap)
    } finally {
      Files.deleteIfExists(tmpDir.toPath)
    }
  }

  @Test
  def materializeConfigDisablesDevtoolsForUnsupportedBrowsers(): Unit = {
    val firefoxConfig = baseConfig.configureBrowser(_.withBrowser(Browser.Firefox).withEnableDevTools(true))
    val resolved = SeleniumJSEnvPluginInternal.materializeConfig(firefoxConfig, autoInputs(), logger)
    assertFalse(resolved.browser.enableDevTools)
  }

  @Test
  def materializeConfigKeepsDevtoolsForSupportedBrowsers(): Unit = {
    val chromeConfig = baseConfig.configureBrowser(_.withEnableDevTools(true))
    val resolved = SeleniumJSEnvPluginInternal.materializeConfig(chromeConfig, autoInputs(), logger)
    assertTrue(resolved.browser.enableDevTools)
  }

  @Test
  def materializeConfigInjectsSbtLogger(): Unit = {
    val resolved = SeleniumJSEnvPluginInternal.materializeConfig(baseConfig, autoInputs(), logger)
    assertTrue("Expected SbtLoggerAdapter", resolved.logger.isInstanceOf[SbtLoggerAdapter])
  }
}
