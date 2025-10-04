package org.scalajs.jsenv.selenium.plugin

import org.junit.Assert.*
import org.junit.Test
import org.scalajs.jsenv.selenium.*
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
}
