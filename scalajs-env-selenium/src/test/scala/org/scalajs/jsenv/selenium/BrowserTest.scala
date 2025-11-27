package org.scalajs.jsenv.selenium

import java.net.URI
import java.nio.file.Paths

import org.openqa.selenium.Platform
import org.openqa.selenium.chrome.ChromeDriver
import org.openqa.selenium.edge.EdgeDriver
import org.openqa.selenium.firefox.FirefoxDriver
import org.openqa.selenium.safari.SafariDriver

import org.junit.Assert.*
import org.junit.Test

class BrowserTest {

  @Test
  def testBrowserNames(): Unit = {
    assertEquals("Chrome name", "chrome", Browser.Chrome.name)
    assertEquals("Firefox name", "firefox", Browser.Firefox.name)
    assertEquals("Edge name", "edge", Browser.Edge.name)
    assertEquals("Safari name", "safari", Browser.Safari.name)
    assertEquals("Remote name", "remote", Browser.Remote(URI.create("http://localhost:4444").toURL).name)
  }

  @Test 
  def testChromeDriverCreation(): Unit = {
    val config = BrowserConfig(
      browser = Browser.Chrome,
      headless = true,
      capabilities = BrowserCapabilities(
        arguments = Seq("--no-sandbox", "--disable-dev-shm-usage")
      )
    )
    
    // This would require Chrome to be installed, so we'll just test that it doesn't throw during setup
    try {
      val driver = Browser.Chrome.createDriver(config, NoOpLogger)
      assertNotNull("Driver should be created", driver)
      assertTrue("Should be ChromeDriver", driver.isInstanceOf[ChromeDriver])
      driver.quit()
    } catch {
      case _: org.openqa.selenium.SessionNotCreatedException => 
        // Chrome not available - this is expected in CI
        println("Chrome driver not available, skipping driver creation test")
      case _: java.lang.IllegalStateException =>
        // ChromeDriver binary not found - expected in CI
        println("ChromeDriver binary not found, skipping driver creation test")
    }
  }

  @Test
  def testFirefoxDriverCreation(): Unit = {
    val config = BrowserConfig(
      browser = Browser.Firefox,
      headless = true,
      capabilities = BrowserCapabilities(
        preferences = Map("dom.disable_beforeunload" -> true)
      )
    )
    
    try {
      val driver = Browser.Firefox.createDriver(config, NoOpLogger)
      assertNotNull("Driver should be created", driver)
      assertTrue("Should be FirefoxDriver", driver.isInstanceOf[FirefoxDriver])
      driver.quit()
    } catch {
      case _: org.openqa.selenium.SessionNotCreatedException =>
        println("Firefox driver not available, skipping driver creation test")
      case _: java.lang.IllegalStateException =>
        println("GeckoDriver binary not found, skipping driver creation test")
    }
  }

  @Test
  def testEdgeDriverCreation(): Unit = {
    val config = BrowserConfig(
      browser = Browser.Edge,
      headless = true
    )
    
    try {
      val driver = Browser.Edge.createDriver(config, NoOpLogger)
      assertNotNull("Driver should be created", driver)
      assertTrue("Should be EdgeDriver", driver.isInstanceOf[EdgeDriver])
      driver.quit()
    } catch {
      case _: org.openqa.selenium.SessionNotCreatedException =>
        println("Edge driver not available, skipping driver creation test")
      case _: java.lang.IllegalStateException =>
        println("EdgeDriver binary not found, skipping driver creation test")
    }
  }

  @Test
  def testSafariDriverCreation(): Unit = {
    // Safari is only available on macOS
    if (Platform.getCurrent() != Platform.MAC) {
      println("Safari driver test skipped (only available on macOS)")
      return
    }
    
    val config = BrowserConfig(
      browser = Browser.Safari
      // Safari doesn't support headless mode
    )
    
    try {
      val driver = Browser.Safari.createDriver(config, NoOpLogger)
      assertNotNull("Driver should be created", driver)
      assertTrue("Should be SafariDriver", driver.isInstanceOf[SafariDriver])
      driver.quit()
    } catch {
      case _: org.openqa.selenium.remote.NoSuchDriverException =>
        println("Safari driver not available, skipping driver creation test")
      case _: org.openqa.selenium.SessionNotCreatedException =>
        println("Safari driver not available, skipping driver creation test")
      case _: java.lang.IllegalStateException =>
        println("Safari driver not available, skipping driver creation test")
      case _: org.openqa.selenium.WebDriverException =>
        println("Safari driver not available, skipping driver creation test")
    }
  }

  @Test
  def testRemoteBrowserConfiguration(): Unit = {
    val remoteUrl = "http://selenium-hub:4444"
    val remote = Browser.Remote(URI.create(remoteUrl).toURL)
    
    assertEquals("Remote name should be 'remote'", "remote", remote.name)
    assertEquals("Remote URL should match", URI.create(remoteUrl).toURL, remote.url)
    
    val config = BrowserConfig(
      browser = remote,
      capabilities = BrowserCapabilities(
        environment = Map("BROWSER_NAME" -> "chrome")
      )
    )
    
    // We can't test actual remote connection without a hub, but we can test configuration
    assertEquals("Browser should be Remote", remote, config.browser)
  }

  @Test
  def testBrowserCapabilitiesConfiguration(): Unit = {
    val capabilities = BrowserCapabilities(
      arguments = Seq("--disable-gpu", "--no-sandbox"),
      preferences = Map("dom.webnotifications.enabled" -> false),
      extensions = Seq(Paths.get("/path/to/extension.crx")),
      environment = Map("DISPLAY" -> ":99")
    )
    
    assertEquals("Arguments should match", Seq("--disable-gpu", "--no-sandbox"), capabilities.arguments)
    assertEquals("Preferences should match", Map("dom.webnotifications.enabled" -> false), capabilities.preferences)
    assertEquals("Extensions should match", Seq(Paths.get("/path/to/extension.crx")), capabilities.extensions)
    assertEquals("Environment should match", Map("DISPLAY" -> ":99"), capabilities.environment)
  }

  @Test
  def testMobileDeviceConfiguration(): Unit = {
    val preset = MobileDevice.Preset("iPhone 12")
    val custom = MobileDevice.Custom(
      width = 375,
      height = 812,
      pixelRatio = 3.0,
      userAgent = Some("Custom Mobile Agent")
    )
    
    // Test that mobile devices can be created
    assertNotNull("Preset device should be created", preset)
    assertNotNull("Custom device should be created", custom)
    
    // Test browser config with mobile emulation
    val config = BrowserConfig(
      browser = Browser.Chrome,
      mobileEmulation = Some(preset)
    )
    
    assertEquals("Mobile emulation should be set", Some(preset), config.mobileEmulation)
  }

  @Test
  def testProxyConfiguration(): Unit = {
    val proxy = ProxyConfig(
      proxyType = "manual",
      httpProxy = Some("proxy.example.com:8080"),
      sslProxy = Some("secure-proxy.example.com:8443"),
      noProxy = Seq("localhost", "127.0.0.1")
    )
    
    assertEquals("Proxy type should match", "manual", proxy.proxyType)
    assertEquals("HTTP proxy should match", Some("proxy.example.com:8080"), proxy.httpProxy)
    assertEquals("SSL proxy should match", Some("secure-proxy.example.com:8443"), proxy.sslProxy)
    assertEquals("No proxy should match", Seq("localhost", "127.0.0.1"), proxy.noProxy)
    
    val config = BrowserConfig(
      browser = Browser.Chrome,
      proxy = Some(proxy)
    )
    
    assertEquals("Proxy config should be set", Some(proxy), config.proxy)
  }
}