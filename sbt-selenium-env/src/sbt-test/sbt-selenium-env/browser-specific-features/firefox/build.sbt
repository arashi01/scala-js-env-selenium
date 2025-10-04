enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)

name := "firefox-config-test"
version := "0.1.0-SNAPSHOT"
scalaVersion := "2.13.16"

import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginInternal
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginInternal.ConfigInputs
import org.scalajs.jsenv.selenium.SeleniumConfig

val seleniumConfigInputs = taskKey[ConfigInputs]("Scripted helper to aggregate Selenium settings")
seleniumConfigInputs := SeleniumJSEnvPluginInternal.ConfigInputs(
  seleniumBrowser.value,
  seleniumHeadless.value,
  seleniumDriverProvider.value,
  seleniumModuleKind.value,
  seleniumServer.value,
  seleniumNodeModules.value,
  seleniumImportMap.value,
  seleniumPageLoadStrategy.value,
  seleniumProxy.value,
  seleniumMobileEmulationPreset.value,
  seleniumEnableDevTools.value,
  seleniumEnableBiDi.value,
  seleniumForwardBrowserLogs.value,
  seleniumFailOnBrowserErrors.value,
  seleniumLogNetworkEvents.value,
  seleniumLogNavigationEvents.value,
  seleniumLogScriptEvents.value,
  seleniumCaptureScriptMessages.value,
  seleniumBiDiPreloadScripts.value,
  seleniumWindowSize.value,
  seleniumScriptTimeout.value,
  seleniumPageLoadTimeout.value,
  seleniumImplicitWait.value
)

val seleniumJSEnvConfig = taskKey[SeleniumConfig]("Scripted helper that materializes the Selenium configuration")
seleniumJSEnvConfig := {
  val log = streams.value.log
  val inputs = seleniumConfigInputs.value
  SeleniumJSEnvPluginInternal.buildConfig(inputs, log)
}

// Test Firefox configuration
seleniumBrowser := Selenium.Browser.Firefox
seleniumHeadless := false
seleniumModuleKind := Selenium.ModuleKind.Script

// Custom task to verify Firefox configuration
val verifyFirefoxConfig = taskKey[Unit]("Verify Firefox configuration")
verifyFirefoxConfig := {
  val config = seleniumJSEnvConfig.value
  val log = streams.value.log
  
  // Verify Firefox browser configuration
  assert(config.browser.browser == Selenium.Browser.Firefox, 
    s"Expected Firefox browser, got ${config.browser.browser}")
  assert(config.browser.headless == false, 
    s"Expected headless=false, got ${config.browser.headless}")
  
  // Verify module configuration
  assert(config.moduleConfig.moduleKind == Selenium.ModuleKind.Script,
    s"Expected Script, got ${config.moduleConfig.moduleKind}")
    
    
  log.info("✓ Firefox configuration verification passed")
}
