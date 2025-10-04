package org.scalajs.jsenv.selenium.plugin

import org.scalajs.jsenv.selenium
import sbt.{File, settingKey, taskKey}

import scala.concurrent.duration.FiniteDuration

object SeleniumJSEnvPluginImports {

  object Selenium {
    type Browser = selenium.Browser
    val Browser: selenium.Browser.type = selenium.Browser

    type PageLoadStrategy = selenium.PageLoadStrategy
    val PageLoadStrategy: selenium.PageLoadStrategy.type = selenium.PageLoadStrategy

    type ProxyConfig = selenium.ProxyConfig
    val ProxyConfig: selenium.ProxyConfig.type = selenium.ProxyConfig

    type ModuleKind = selenium.ModuleKind
    val ModuleKind: selenium.ModuleKind.type = selenium.ModuleKind

    type ModuleLoadStrategy = selenium.ModuleLoadStrategy
    val ModuleLoadStrategy: selenium.ModuleLoadStrategy.type = selenium.ModuleLoadStrategy

    type MobileDevice = selenium.MobileDevice
    val MobileDevice: selenium.MobileDevice.type = selenium.MobileDevice

    type TimeoutConfig = selenium.TimeoutConfig
    val TimeoutConfig: selenium.TimeoutConfig.type = selenium.TimeoutConfig

    type DriverProvider = selenium.DriverProvider
    val DriverProvider: selenium.DriverProvider.type = selenium.DriverProvider

    type Server = selenium.Server
    val Server: selenium.Server.type = selenium.Server
  }

  type SeleniumJSEnv = selenium.SeleniumJSEnv


  // Keys for configuring Selenium environment
  val seleniumBrowser = settingKey[Selenium.Browser]("Browser to use for Selenium (default: Browser.Chrome)")
  val seleniumHeadless = settingKey[Boolean]("Whether to run browser in headless mode (default: true)")
  val seleniumDriverProvider = settingKey[Selenium.DriverProvider]("Driver provider to use (default: DriverProvider.SeleniumManager)")
  val seleniumModuleKind = settingKey[Selenium.ModuleKind]("Module system to use (default: ModuleKind.ESModule)")
  val seleniumModuleLoadStrategy = settingKey[Selenium.ModuleLoadStrategy]("Module loading strategy for handling dynamic imports (default: ModuleLoadStrategy.Auto)")

  val `seleniumServer` = settingKey[Selenium.Server]("Server configuration (default: embedded with random port)")
  val seleniumNodeModules = taskKey[Option[File]]("Node modules directory for import resolution")

  // Import map control with automatic fallback to NodeModuleDiscovery
  val seleniumImportMap = taskKey[Map[String, String]]("Import map for resolving bare module specifiers")

  // Advanced browser/network convenience settings
  val seleniumPageLoadStrategy = settingKey[Selenium.PageLoadStrategy]("Page load strategy: Normal, Eager, or None (default: Normal)")
  val seleniumProxy = settingKey[Option[Selenium.ProxyConfig]]("Proxy configuration (default: None)")
  val seleniumMobileEmulationPreset = settingKey[Option[String]]("Mobile emulation preset device name (Chrome only), e.g., 'iPhone SE' (default: None)")
  val seleniumEnableDevTools = settingKey[Boolean]("Enable DevTools protocol (CDP) when supported (default: false)")
  val seleniumEnableBiDi = settingKey[Boolean]("Enable WebDriver BiDi when supported (default: false)")
  val seleniumForwardBrowserLogs = settingKey[Boolean]("Forward browser console logs via BiDi when available (default: true)")
  val seleniumFailOnBrowserErrors = settingKey[Boolean]("Fail the run when BiDi reports JavaScript errors (default: false)")
  val seleniumLogNetworkEvents = settingKey[Boolean]("Log BiDi network lifecycle events (default: false)")
  val seleniumLogNavigationEvents = settingKey[Boolean]("Log BiDi navigation lifecycle events (default: false)")
  val seleniumLogScriptEvents = settingKey[Boolean]("Log BiDi script events and exceptions (default: false)")
  val seleniumCaptureScriptMessages = settingKey[Boolean]("Capture BiDi script channel messages (default: false)")
  val seleniumBiDiPreloadScripts = settingKey[Seq[String]]("JavaScript preload functions to inject via BiDi (default: Nil)")
  val seleniumWindowSize = settingKey[Option[(Int, Int)]]("Browser window size (width, height)")
  val seleniumScriptTimeout = settingKey[FiniteDuration]("Script timeout (default: 30s)")
  val seleniumPageLoadTimeout = settingKey[FiniteDuration]("Page load timeout (default: 30s)")
  val seleniumImplicitWait = settingKey[Option[FiniteDuration]]("Implicit wait timeout (default: None)")

}
