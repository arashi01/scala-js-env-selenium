package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._
import scala.concurrent.duration._
import java.nio.file.Paths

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
    assertEquals("Default node modules path should be None", None, config.nodeModulesPath)
    assertEquals("Default module resolver should be empty", ModuleResolver.empty, config.moduleResolver)
    assertTrue("Default enable server should be true", config.enableServer)
    assertEquals("Default server port should be None", None, config.serverPort)
  }

  @Test
  def testTimeoutConfigCreation(): Unit = {
    val config = TimeoutConfig(
      script = 30.seconds,
      page = 60.seconds,
      implicitWait = Some(5.seconds)
    )
    
    assertEquals("Script timeout should match", 30.seconds, config.script)
    assertEquals("Page timeout should match", 60.seconds, config.page) 
    assertEquals("Implicit wait should match", Some(5.seconds), config.implicitWait)
  }

  @Test
  def testSeleniumConfigComposition(): Unit = {
    val browserConfig = BrowserConfig(
      browser = Browser.Chrome,
      headless = true
    )
    
    val moduleConfig = ModuleConfig(
      moduleKind = ModuleKind.ESModule,
      enableServer = true
    )
    
    val timeoutConfig = TimeoutConfig(
      script = 10.seconds,
      page = 20.seconds
    )
    
    val biDiConfig = BiDiConfig(
      forwardConsoleLogs = true,
      failOnJavaScriptErrors = false,
      logNetworkEvents = true,
      logNavigationEvents = true,
      logScriptEvents = false,
      captureScriptMessages = true,
      preloadScripts = Seq("function(){return 'ok';}")
    )

    val config = SeleniumConfig(
      browser = browserConfig,
      moduleConfig = moduleConfig,
      timeoutConfig = timeoutConfig,
      keepAlive = true,
      enableBiDi = true,
      enableDevTools = true,
      biDiConfig = biDiConfig,
      logLevel = LogLevel.Debug,
      environmentVariables = Map("NODE_ENV" -> "test"),
      initScript = Some("console.log('init');"),
      logger = Logger.Console
    )
    
    assertEquals("Browser config should match", browserConfig, config.browser)
    assertEquals("Module config should match", moduleConfig, config.moduleConfig)
    assertEquals("Timeout config should match", timeoutConfig, config.timeoutConfig)
    assertTrue("Keep alive should be true", config.keepAlive)
    assertTrue("Enable BiDi should be true", config.enableBiDi)
    assertTrue("Enable DevTools should be true", config.enableDevTools)
    assertEquals("BiDi config should match", biDiConfig, config.biDiConfig)
    assertEquals("Log level should match", LogLevel.Debug, config.logLevel)
    assertEquals("Environment variables should match", Map("NODE_ENV" -> "test"), config.environmentVariables)
    assertEquals("Init script should match", Some("console.log('init');"), config.initScript)
    assertEquals("Logger should match", Logger.Console, config.logger)
  }

  @Test
  def testLogLevelEnum(): Unit = {
    // Test that all log levels are available
    val levels = Seq(LogLevel.Off, LogLevel.Error, LogLevel.Warn, LogLevel.Info, LogLevel.Debug, LogLevel.Trace)
    assertEquals("Should have 6 log levels", 6, levels.length)
    
    // Test that they are distinct
    assertEquals("All log levels should be distinct", 6, levels.toSet.size)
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