package org.scalajs.jsenv.selenium

import java.nio.file.Paths
import java.util.logging.Level as JULLevel

import org.junit.Assert.*
import org.junit.Test

class ConfigTest {

  @Test
  def testBrowserConfigDefaults(): Unit = {
    val config = BrowserConfig(browser = Browser.Chrome)
    
    assertFalse("Default headless should be false", config.headless)
    assertEquals("Default capabilities should be empty", BrowserCapabilities(), config.capabilities)
    assertEquals("Default window size should be None", None, config.windowSize)
    assertEquals("Default mobile emulation should be None", None, config.mobileEmulation)
    assertFalse("Default accept insecure certs should be false", config.acceptInsecureCerts)
    assertEquals("Default proxy should be None", None, config.proxy)
    assertEquals("Default page load strategy should be Normal", PageLoadStrategy.Normal, config.pageLoadStrategy)
    assertEquals("Default driver provider should be SeleniumManager", DriverProvider.SeleniumManager, config.driverProvider)
  }

  @Test
  def testBrowserConfigCustomization(): Unit = {
    val config = BrowserConfig(
      browser = Browser.Firefox,
      headless = true,
      capabilities = BrowserCapabilities(
        arguments = Seq("--disable-web-security"),
        preferences = Map("dom.disable_beforeunload" -> "true"),
        extensions = Seq(Paths.get("extension1.crx"))
      ),
      windowSize = Some((1920, 1080)),
      acceptInsecureCerts = true,
      pageLoadStrategy = PageLoadStrategy.None,
      driverProvider = DriverProvider.Custom(
        Paths.get("/tmp/custom-driver"),
        Some(Paths.get("/opt/custom-browser"))
      )
    )
    
    assertEquals("Browser should be Firefox", Browser.Firefox, config.browser)
    assertTrue("Headless should be true", config.headless)
    assertEquals("Arguments should match", Seq("--disable-web-security"), config.capabilities.arguments)
    assertEquals("Preferences should match", Map("dom.disable_beforeunload" -> "true"), config.capabilities.preferences)
    assertEquals("Extensions should match", Seq(Paths.get("extension1.crx")), config.capabilities.extensions)
    assertEquals("Window size should match", Some((1920, 1080)), config.windowSize)
    assertTrue("Accept insecure certs should be true", config.acceptInsecureCerts)
    assertEquals("Page load strategy should be None", PageLoadStrategy.None, config.pageLoadStrategy)
    assertEquals(
      "Driver provider should match",
      DriverProvider.Custom(Paths.get("/tmp/custom-driver"), Some(Paths.get("/opt/custom-browser"))),
      config.driverProvider
    )
  }

  @Test
  def testDriverProviderCustomDefaults(): Unit = {
    val driverPath = Paths.get("/tmp/driver-only")
    val provider = DriverProvider.Custom(driverPath)

    assertEquals("Driver path should match", driverPath, provider.driverPath)
    assertEquals("Browser binary should default to None", None, provider.browserBinary)
  }

  @Test
  def testModuleConfigDefaults(): Unit = {
    val config = ModuleConfig(moduleKind = ModuleKind.Script)
    
    assertEquals("Module kind should match", ModuleKind.Script, config.moduleKind)
    assertEquals("Default node modules paths should be empty", Nil, config.nodeModulesPaths)
    assertEquals("Default module resolver should be empty", ModuleResolver.empty, config.moduleResolver)
    assertEquals("Default server config should be Embedded with default port", Server.Embedded(None), config.serverConfig)
  }

  @Test
  def testTimeoutConfigCreation(): Unit = {
    val config = TimeoutConfig(
      script = 30,
      page = 60,
      implicitWait = Some(5)
    )
    
    assertEquals("Script timeout should match", 30, config.script)
    assertEquals("Page timeout should match", 60, config.page)
    assertEquals("Implicit wait should match", Some(5), config.implicitWait)
    assertEquals("Module load wait should default to 30 seconds", TimeoutConfig.DefaultModuleLoadWait, config.moduleLoadWait)
  }

  @Test
  def testSeleniumConfigComposition(): Unit = {
    val browserConfig = BrowserConfig(
      browser = Browser.Chrome,
      headless = true
    )
    
    val moduleConfig = ModuleConfig(
      moduleKind = ModuleKind.ESModule,
      serverConfig = Server.Embedded(None)
    )
    
    val timeoutConfig = TimeoutConfig(
      script = 10,
      page = 20,
      moduleLoadWait = 45
    )
    
    val config = SeleniumConfig(
      browser = browserConfig,
      moduleConfig = moduleConfig,
      timeoutConfig = timeoutConfig,
      enableDevTools = true,
      failOnJavaScriptErrors = false,
      httpLogLevel = JULLevel.FINE,
      seleniumLogLevel = JULLevel.INFO,
      minLogLevel = org.scalajs.logging.Level.Debug,
      environmentVariables = Map("NODE_ENV" -> "test"),
      initScript = Some("console.log('init');"),
      moduleLoadingStrategy = ModuleLoadStrategy.Manual,
      logger = NoOpLogger
    )
    
    assertEquals("Browser config should match", browserConfig, config.browser)
    assertEquals("Module config should match", moduleConfig, config.moduleConfig)
    assertEquals("Timeout config should match", timeoutConfig, config.timeoutConfig)
    assertTrue("Enable DevTools should be true", config.enableDevTools)
    assertFalse("Fail on JS errors should be false", config.failOnJavaScriptErrors)
    assertEquals("HTTP log level should match", JULLevel.FINE, config.httpLogLevel)
    assertEquals("Selenium log level should match", JULLevel.INFO, config.seleniumLogLevel)
    assertEquals("Min log level should match", org.scalajs.logging.Level.Debug, config.minLogLevel)
    assertEquals("Environment variables should match", Map("NODE_ENV" -> "test"), config.environmentVariables)
    assertEquals("Init script should match", Some("console.log('init');"), config.initScript)
    assertEquals("Module loading strategy should match", ModuleLoadStrategy.Manual, config.moduleLoadingStrategy)
    assertEquals("Logger should match", NoOpLogger, config.logger)
  }

  @Test
  def testPageLoadStrategyEnum(): Unit = {
    assertEquals("Normal should convert correctly", org.openqa.selenium.PageLoadStrategy.NORMAL, PageLoadStrategy.Normal.toSelenium)
    assertEquals("Eager should convert correctly", org.openqa.selenium.PageLoadStrategy.EAGER, PageLoadStrategy.Eager.toSelenium)
    assertEquals("None should convert correctly", org.openqa.selenium.PageLoadStrategy.NONE, PageLoadStrategy.None.toSelenium)
  }

  @Test
  def testModuleKindEnum(): Unit = {
    // Test that both module kinds are available
    val kinds = Seq(ModuleKind.Script, ModuleKind.ESModule)
    assertEquals("Should have 2 module kinds", 2, kinds.length)
    assertEquals("All module kinds should be distinct", 2, kinds.toSet.size)
  }
}