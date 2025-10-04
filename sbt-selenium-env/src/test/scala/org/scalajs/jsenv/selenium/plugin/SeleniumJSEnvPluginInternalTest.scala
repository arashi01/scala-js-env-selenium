package org.scalajs.jsenv.selenium.plugin

import org.junit.Assert.*
import org.junit.Test
import org.scalajs.jsenv.selenium.*
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.Selenium
import org.scalajs.jsenv.selenium.plugin.TestUtilities.TestLogger

import scala.concurrent.duration.*

class SeleniumJSEnvPluginInternalTest {

  private val logger = new TestLogger

  @Test
  def buildConfigRespectsServer(): Unit = {
    val baseInputs = SeleniumJSEnvPluginInternal.ConfigInputs(
      browser = Browser.Chrome,
      headless = true,
      driverProvider = DriverProvider.SeleniumManager,
      moduleKind = ModuleKind.ESModule,
      moduleLoadingStrategy = Selenium.ModuleLoadStrategy.Auto,
      serverConfig = Server.Disabled,
      nodeModules = None,
      importMap = Map.empty,
      pageLoadStrategy = PageLoadStrategy.Normal,
      proxy = None,
      mobileEmulationPreset = None,
      enableDevTools = false,
      enableBiDi = false,
      forwardBrowserLogs = true,
      failOnBrowserErrors = false,
      logNetworkEvents = false,
      logNavigationEvents = false,
      logScriptEvents = false,
      captureScriptMessages = false,
      biDiPreloadScripts = Seq.empty,
      windowSize = None,
      scriptTimeout = 30.seconds,
      pageLoadTimeout = 30.seconds,
      implicitWait = None
    )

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
    val baseInputs = SeleniumJSEnvPluginInternal.ConfigInputs(
      browser = Browser.Chrome,
      headless = true,
      driverProvider = DriverProvider.SeleniumManager,
      moduleKind = ModuleKind.ESModule,
      moduleLoadingStrategy = Selenium.ModuleLoadStrategy.Auto,
      serverConfig = Server.Disabled,
      nodeModules = None,
      importMap = Map.empty,
      pageLoadStrategy = PageLoadStrategy.Normal,
      proxy = None,
      mobileEmulationPreset = None,
      enableDevTools = false,
      enableBiDi = false,
      forwardBrowserLogs = true,
      failOnBrowserErrors = false,
      logNetworkEvents = false,
      logNavigationEvents = false,
      logScriptEvents = false,
      captureScriptMessages = false,
      biDiPreloadScripts = Seq.empty,
      windowSize = None,
      scriptTimeout = 30.seconds,
      pageLoadTimeout = 30.seconds,
      implicitWait = None
    )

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
      baseInputs.copy(moduleLoadingStrategy = Selenium.ModuleLoadStrategy.WaitForLoad()),
      logger
    )
    assertEquals("Module loading strategy should be WaitForLoad",
      Selenium.ModuleLoadStrategy.WaitForLoad(),
      waitForLoadConfig.moduleLoadingStrategy
    )

    // Test WaitForLoad strategy with custom timeout
    val customTimeoutConfig = SeleniumJSEnvPluginInternal.buildConfig(
      baseInputs.copy(moduleLoadingStrategy = Selenium.ModuleLoadStrategy.WaitForLoad(45)),
      logger
    )
    assertEquals("Module loading strategy should be WaitForLoad with custom timeout",
      Selenium.ModuleLoadStrategy.WaitForLoad(45),
      customTimeoutConfig.moduleLoadingStrategy
    )
  }
}
