// BiDi and DevTools Features Integration Test
// Consolidates: bidi-logging, bidi-multi-browser, devtools-bidi
// Tests: BiDi logging, multi-browser BiDi (Chrome/Firefox), DevTools integration

import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginInternal
import org.scalajs.jsenv.selenium.SeleniumConfig

enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)

name := "bidi-devtools-features"
version := "0.1.0-SNAPSHOT"
scalaVersion := "2.13.16"

// TaskKey for accessing Selenium configuration
lazy val seleniumJSEnvConfig = taskKey[SeleniumConfig]("Get Selenium JSEnv configuration")

// Helper settings for configuration tasks
lazy val configHelperSettings = Seq(
  seleniumJSEnvConfig := {
    val env = (Test / jsEnv).value
    env match {
      case selenium: org.scalajs.jsenv.selenium.SeleniumJSEnv => selenium.config
      case _ => sys.error(s"Expected SeleniumJSEnv, got ${env.getClass}")
    }
  }
)

// Multi-module project for browser-specific BiDi features
lazy val root = (project in file("."))
  .aggregate(chromeBidi, firefoxBidi, devtools)
  .settings(
    configHelperSettings,
    publish / skip := true
  )

// Chrome BiDi subproject
lazy val chromeBidi = (project in file("chrome-bidi"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(
    configHelperSettings,
    name := "chrome-bidi",
    scalaVersion := "2.13.16",
    libraryDependencies += "com.github.sbt" % "junit-interface" % "0.13.3" % Test,
    seleniumBrowser := Selenium.Browser.Chrome,
    seleniumHeadless := true,
    seleniumEnableBiDi := true,
    seleniumForwardBrowserLogs := true,
    seleniumLogNetworkEvents := true,
    seleniumLogNavigationEvents := true,
    seleniumLogScriptEvents := true,
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) }
  )

// Firefox BiDi subproject
lazy val firefoxBidi = (project in file("firefox-bidi"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(
    configHelperSettings,
    name := "firefox-bidi",
    scalaVersion := "2.13.16",
    libraryDependencies += "com.github.sbt" % "junit-interface" % "0.13.3" % Test,
    seleniumBrowser := Selenium.Browser.Firefox,
    seleniumHeadless := true,
    seleniumEnableBiDi := true,
    seleniumForwardBrowserLogs := true,
    seleniumLogNetworkEvents := true,
    seleniumLogNavigationEvents := true,
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) }
  )

// DevTools integration subproject
lazy val devtools = (project in file("devtools"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(
    configHelperSettings,
    name := "devtools-integration",
    scalaVersion := "2.13.16",
    libraryDependencies += "com.github.sbt" % "junit-interface" % "0.13.3" % Test,
    seleniumBrowser := Selenium.Browser.Chrome,
    seleniumHeadless := true,
    seleniumEnableDevTools := true,
    seleniumEnableBiDi := true,
    seleniumCaptureScriptMessages := true,
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) }
  )

// Configuration verification tasks
val verifyBiDiChrome = taskKey[Unit]("Verify Chrome BiDi configuration")
verifyBiDiChrome := {
  val config = (chromeBidi / seleniumJSEnvConfig).value
  val log = streams.value.log
  
  assert(config.browser.browser == Selenium.Browser.Chrome,
    "Chrome BiDi should use Chrome browser")
  assert(config.enableBiDi == true,
    "BiDi should be enabled for Chrome")
  log.info("✓ Chrome BiDi configuration verified")
}

val verifyBiDiFirefox = taskKey[Unit]("Verify Firefox BiDi configuration")
verifyBiDiFirefox := {
  val config = (firefoxBidi / seleniumJSEnvConfig).value
  val log = streams.value.log
  
  assert(config.browser.browser == Selenium.Browser.Firefox,
    "Firefox BiDi should use Firefox browser")
  assert(config.enableBiDi == true,
    "BiDi should be enabled for Firefox")
  log.info("✓ Firefox BiDi configuration verified")
}

val verifyDevTools = taskKey[Unit]("Verify DevTools configuration")
verifyDevTools := {
  val config = (devtools / seleniumJSEnvConfig).value
  val log = streams.value.log
  
  assert(config.enableDevTools == true,
    "DevTools should be enabled")
  assert(config.enableBiDi == true,
    "BiDi should be enabled for DevTools")
  log.info("✓ DevTools configuration verified")
}
