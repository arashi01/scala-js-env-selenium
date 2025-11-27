package org.scalajs.jsenv.selenium.plugin

import java.nio.file.Files
import java.util.logging.Level as JULLevel

import org.scalajs.jsenv.selenium.*
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.Selenium
import org.scalajs.jsenv.selenium.plugin.TestUtilities.TestLogger

import org.junit.Assert.*
import org.junit.Test

class SeleniumJSEnvPluginInternalTest {

  private val logger = new TestLogger

  private def baseInputs: SeleniumJSEnvPluginInternal.ConfigInputs =
    SeleniumJSEnvPluginInternal.ConfigInputs(
      browser = Browser.Chrome,
      headless = true,
      driverProvider = DriverProvider.SeleniumManager,
      moduleKind = ModuleKind.ESModule,
      moduleLoadingStrategy = Selenium.ModuleLoadStrategy.Auto,
      serverConfig = Server.Disabled,
      nodeModules = Nil,
      importMap = Map.empty,
      pageLoadStrategy = PageLoadStrategy.Normal,
      proxy = None,
      mobileEmulationPreset = None,
      enableDevTools = false,
      failOnJavaScriptErrors = true,
      windowSize = None,
      timeoutConfig = TimeoutConfig(
        script = 30,
        page = 30,
        implicitWait = None
      ),
      httpLogLevel = JULLevel.WARNING,
      seleniumLogLevel = JULLevel.WARNING
    )

  @Test
  def buildConfigRespectsServer(): Unit = {
    val disabledConfig = SeleniumJSEnvPluginInternal.buildConfig(baseInputs, logger)
    assertEquals("Server config should be Disabled", Server.Disabled, disabledConfig.moduleConfig.serverConfig)

    val enabledConfig = SeleniumJSEnvPluginInternal.buildConfig(
      baseInputs.copy(serverConfig = Server.Embedded(Some(8080))),
      logger
    )
    assertEquals("Server config should be Embedded",
      Server.Embedded(Some(8080)),
      enabledConfig.moduleConfig.serverConfig
    )
  }

  @Test
  def buildConfigRespectsModuleLoadStrategy(): Unit = {
    // Test Auto strategy (default)
    val autoConfig = SeleniumJSEnvPluginInternal.buildConfig(baseInputs, logger)
    assertEquals("Module loading strategy should be Auto", 
      Selenium.ModuleLoadStrategy.Auto, 
      autoConfig.moduleLoadingStrategy)

    // Test Manual strategy
    val manualConfig = SeleniumJSEnvPluginInternal.buildConfig(
      baseInputs.copy(moduleLoadingStrategy = Selenium.ModuleLoadStrategy.Manual),
      logger
    )
    assertEquals("Module loading strategy should be Manual",
      Selenium.ModuleLoadStrategy.Manual,
      manualConfig.moduleLoadingStrategy
    )

    // Test WaitForLoad strategy
    val waitForLoadConfig = SeleniumJSEnvPluginInternal.buildConfig(
      baseInputs.copy(moduleLoadingStrategy = Selenium.ModuleLoadStrategy.WaitForLoad),
      logger
    )
    assertEquals("Module loading strategy should be WaitForLoad",
      Selenium.ModuleLoadStrategy.WaitForLoad,
      waitForLoadConfig.moduleLoadingStrategy
    )
    assertEquals("Module load wait should default to 30 seconds",
      30,
      waitForLoadConfig.timeoutConfig.moduleLoadWait
    )

    // Test WaitForLoad strategy with custom timeout
    val customTimeoutConfig = SeleniumJSEnvPluginInternal.buildConfig(
      baseInputs.copy(
        moduleLoadingStrategy = Selenium.ModuleLoadStrategy.WaitForLoad,
        timeoutConfig = baseInputs.timeoutConfig.copy(moduleLoadWait = 45)
      ),
      logger
    )
    assertEquals("Module loading strategy should be WaitForLoad",
      Selenium.ModuleLoadStrategy.WaitForLoad,
      customTimeoutConfig.moduleLoadingStrategy
    )
    assertEquals("Custom module load wait should be applied",
      45,
      customTimeoutConfig.timeoutConfig.moduleLoadWait
    )
  }

  @Test
  def buildConfigPropagatesNodeModulesAndLogLevels(): Unit = {
    val projectModules = Files.createTempDirectory("project-node-modules").toFile
    val rootModules = Files.createTempDirectory("root-node-modules").toFile

    try {
      val config = SeleniumJSEnvPluginInternal.buildConfig(
        baseInputs.copy(
          nodeModules = List(projectModules, rootModules),
          httpLogLevel = JULLevel.SEVERE,
          seleniumLogLevel = JULLevel.INFO
        ),
        logger
      )

      val expectedPaths = List(projectModules.toPath.toAbsolutePath, rootModules.toPath.toAbsolutePath)
      val actualPaths = config.moduleConfig.nodeModulesPaths.map(_.toAbsolutePath)

      assertEquals("Node modules paths should preserve insertion order", expectedPaths, actualPaths)
      assertEquals("HTTP log level should be forwarded", JULLevel.SEVERE, config.httpLogLevel)
      assertEquals("Selenium log level should be forwarded", JULLevel.INFO, config.seleniumLogLevel)
    } finally {
      Files.deleteIfExists(projectModules.toPath)
      Files.deleteIfExists(rootModules.toPath)
    }
  }
}
