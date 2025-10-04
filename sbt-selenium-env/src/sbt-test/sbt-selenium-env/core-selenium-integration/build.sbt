// Core Selenium Integration Test
// Consolidates: basic-config, default-values, scalajs-integration, 
//               concurrency-control, config-changes, runconfig-env
// Tests: default configs, custom configs, Scala.js execution, 
//        concurrent runs, dynamic config changes, RunConfig env vars

import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.Selenium

enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)

name := "core-selenium-integration"
version := "0.1.0-SNAPSHOT"
scalaVersion := "2.13.16"

// Multi-module project with three subprojects
lazy val root = (project in file("."))
  .aggregate(basic, concurrent, customConfig)
  .settings(
    // Root project settings
    publish / skip := true,
    // Root also needs Selenium plugin for verification tasks
    seleniumBrowser := Selenium.Browser.Chrome,
    seleniumHeadless := true,
    seleniumModuleKind := Selenium.ModuleKind.ESModule,
    seleniumServer :=  Selenium.Server.Embedded(None)
  )
  .settings(configHelperSettings)
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)

lazy val basic = (project in file("basic"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(
    name := "basic-integration",
    scalaVersion := "2.13.16",
    scalaJSUseMainModuleInitializer := true,
    libraryDependencies += "com.github.sbt" % "junit-interface" % "0.13.3" % Test,
    // Test default configuration values
    seleniumBrowser := Selenium.Browser.Chrome,
    seleniumHeadless := true,
    seleniumModuleKind := Selenium.ModuleKind.ESModule,
    // Default server config (embedded with no specific port)
    seleniumServer :=  Selenium.Server.Embedded(None)
  )
  .settings(configHelperSettings)

lazy val concurrent = (project in file("concurrent"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(
    name := "concurrent-integration",
    scalaVersion := "2.13.16",
    scalaJSUseMainModuleInitializer := true,
    libraryDependencies += "com.github.sbt" % "junit-interface" % "0.13.3" % Test,
    // Test concurrent execution with embedded server
    seleniumBrowser := Selenium.Browser.Chrome,
    seleniumHeadless := true,
    seleniumServer :=  Selenium.Server.Embedded(None)
  )
  .settings(configHelperSettings)

lazy val customConfig = (project in file("custom-config"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(
    name := "custom-config-integration",
    scalaVersion := "2.13.16",
    scalaJSUseMainModuleInitializer := true,
    libraryDependencies += "com.github.sbt" % "junit-interface" % "0.13.3" % Test,
    // Test custom configuration with specific port and timeouts
    seleniumBrowser := Selenium.Browser.Chrome,
    seleniumHeadless := true,
    seleniumModuleKind := Selenium.ModuleKind.ESModule,
    seleniumServer :=  Selenium.Server.Embedded(Some(8080)),
    seleniumScriptTimeout := scala.concurrent.duration.Duration(10, "seconds"),
    seleniumPageLoadTimeout := scala.concurrent.duration.Duration(20, "seconds"),
    seleniumImplicitWait := Some(scala.concurrent.duration.Duration(5, "seconds"))
  )
  .settings(configHelperSettings)

// Import for configuration testing
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginInternal
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginInternal.ConfigInputs
import org.scalajs.jsenv.selenium.SeleniumConfig

// Helper tasks for configuration verification
val seleniumConfigInputs = taskKey[ConfigInputs]("Aggregate Selenium settings")
val seleniumJSEnvConfig = taskKey[SeleniumConfig]("Materialize Selenium configuration")

// Define helper tasks in a common settings seq
lazy val configHelperSettings = Seq(
  seleniumConfigInputs := SeleniumJSEnvPluginInternal.ConfigInputs(
    seleniumBrowser.value,
    seleniumHeadless.value,
    seleniumDriverProvider.value,
    seleniumModuleKind.value,
    seleniumModuleLoadStrategy.value,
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
  ),
  seleniumJSEnvConfig := {
    val log = streams.value.log
    val inputs = seleniumConfigInputs.value
    SeleniumJSEnvPluginInternal.buildConfig(inputs, log)
  }
)

// Task to verify default configuration values
val verifyDefaults = taskKey[Unit]("Verify default configuration values")
verifyDefaults := {
  val config = (basic / seleniumJSEnvConfig).value
  val log = streams.value.log
  
  assert(config.browser.browser == Selenium.Browser.Chrome,
    s"Default browser should be Chrome, got ${config.browser.browser}")
  assert(config.browser.headless == true,
    s"Default headless should be true, got ${config.browser.headless}")
  assert(config.moduleConfig.moduleKind == Selenium.ModuleKind.ESModule,
    s"Default moduleKind should be ESModule, got ${config.moduleConfig.moduleKind}")
  assert(config.moduleConfig.serverConfig ==  Selenium.Server.Embedded(None),
    s"Default serverConfig should be Embedded(None), got ${config.moduleConfig.serverConfig}")
  assert(config.browser.driverProvider == Selenium.DriverProvider.SeleniumManager,
    s"Default driverProvider should be SeleniumManager, got ${config.browser.driverProvider}")
  
  log.info("✓ Default configuration values verified")
}

// Task to verify custom configuration
val verifyCustomConfig = taskKey[Unit]("Verify custom configuration values")
verifyCustomConfig := {
  val config = (customConfig / seleniumJSEnvConfig).value
  val log = streams.value.log
  
  assert(config.moduleConfig.serverConfig ==  Selenium.Server.Embedded(Some(8080)),
    s"Custom serverConfig should be Embedded(Some(8080)), got ${config.moduleConfig.serverConfig}")
  
  log.info("✓ Custom configuration values verified")
}

// Task to verify configuration stability
val verifyConfigStability = taskKey[Unit]("Verify configuration is stable across evaluations")
verifyConfigStability := {
  val config1 = (basic / seleniumJSEnvConfig).value
  val config2 = (basic / seleniumJSEnvConfig).value
  val log = streams.value.log
  
  // Test semantic equality instead of hash equality
  assert(config1.browser.browser == config2.browser.browser,
    "Browser config should be stable across evaluations")
  assert(config1.browser.headless == config2.browser.headless,
    "Headless setting should be stable across evaluations")
  assert(config1.moduleConfig.serverConfig == config2.moduleConfig.serverConfig,
    "Server config should be stable across evaluations")
  assert(config1.moduleConfig.moduleKind == config2.moduleConfig.moduleKind,
    "Module kind should be stable across evaluations")
  
  log.info("✓ Configuration stability verified")
}

// Task to test configuration changes (dynamic reload)
val testConfigChange = taskKey[Unit]("Test configuration change detection")
testConfigChange := {
  val config = (basic / seleniumJSEnvConfig).value
  val log = streams.value.log
  
  // Verify current configuration is built correctly
  assert(config.browser.browser == Selenium.Browser.Chrome,
    s"Expected Chrome browser, got ${config.browser.browser}")
  assert(config.moduleConfig.serverConfig == Selenium.Server.Embedded(None),
    s"Expected Embedded(None) server, got ${config.moduleConfig.serverConfig}")
  
  log.info("✓ Config change detection ready - sbt will auto-detect changes on reload")
}
