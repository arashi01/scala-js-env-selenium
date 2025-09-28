package org.scalajs.jsenv.selenium

import org.openqa.selenium._
import org.openqa.selenium.chrome._
import org.openqa.selenium.chromium.ChromiumOptions
import org.openqa.selenium.edge._
import org.openqa.selenium.firefox._
import org.openqa.selenium.remote._
import org.openqa.selenium.safari._

import java.nio.file.Path
import scala.util.{Try, Success, Failure}

sealed abstract class Browser(val name: String) extends Product with Serializable {
  def createDriver(config: BrowserConfig): WebDriver

  protected final def binaryFromDriver(config: BrowserConfig): Option[Path] =
    config.driverProvider match {
      case DriverProvider.Custom(_, binary) => binary
      case _ => None
    }

  protected def configureProxy(options: MutableCapabilities, proxy: ProxyConfig): Unit = {
    val seleniumProxy = new Proxy()
    // Validate proxy type with a helpful error message
    val proxyType = Try {
      Proxy.ProxyType.valueOf(proxy.proxyType.toUpperCase)
    }.recover {
      case _: IllegalArgumentException =>
        throw new IllegalArgumentException(
          s"Invalid proxy type: '${proxy.proxyType}'. Valid types are: " +
            Proxy.ProxyType.values().map(_.name()).mkString(", ")
        )
    }.get
    seleniumProxy.setProxyType(proxyType)
    proxy.httpProxy.foreach(seleniumProxy.setHttpProxy)
    proxy.sslProxy.foreach(seleniumProxy.setSslProxy)
    if (proxy.noProxy.nonEmpty) seleniumProxy.setNoProxy(proxy.noProxy.mkString(","))
    options.setCapability("proxy", seleniumProxy)
  }

  protected def configureDriverExecutable(propertyKey: String, config: BrowserConfig): Unit = {
    config.driverProvider match {
      case DriverProvider.Custom(driverPath, _) => System.setProperty(propertyKey, driverPath.toString)
      case DriverProvider.SeleniumManager =>
        Try(System.clearProperty(propertyKey)) // Ignores SecurityException failures FIXME
    }
  }

  // Common helper methods for DevTools/BiDi capabilities
  protected def setDevToolsAndBiDiCapabilities(options: MutableCapabilities, config: BrowserConfig): Unit = {
    // DevTools and BiDi enablement (best-effort)
    if (config.enableDevTools) {
      Try(options.setCapability("se:cdp", true)) // Ignore failures FIXME
    }
    if (config.enableBiDi) {
      Try(options.setCapability("webSocketUrl", true)) // Ignore failures FIXME
    }
  }

  protected def setWindowSize(driver: WebDriver, windowSize: Option[(Int, Int)]): Unit = {
    windowSize.foreach { case (w, h) =>
      Try(driver.manage().window().setSize(new Dimension(w, h))) // Ignore failures FIXME
    }
  }

  // Helper to create a driver and apply optional window sizing before returning it
  protected def createDriverWithWindow[T <: WebDriver](mk: => T, windowSize: Option[(Int, Int)]): T = {
    val driver = mk
    setWindowSize(driver, windowSize)
    driver
  }

  // Unified configuration for Chromium-based browsers (Chrome and Edge share the same base class)
  protected def configureChromiumOptions[A <: ChromiumOptions[_]](options: ChromiumOptions[A], config: BrowserConfig): ChromiumOptions[A] = {
    if (config.headless) options.addArguments("--headless=new", "--disable-gpu")
    config.windowSize.foreach { case (w, h) => options.addArguments(s"--window-size=$w,$h") }
    options.setAcceptInsecureCerts(config.acceptInsecureCerts)
    options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
    config.capabilities.arguments.foreach(options.addArguments(_))

    // Extensions
    if (config.capabilities.extensions.nonEmpty) {
      val exts = new java.util.ArrayList[java.io.File]()
      config.capabilities.extensions.foreach(p => exts.add(p.toFile))
      options.addExtensions(exts)
    }

    // Preferences
    if (config.capabilities.preferences.nonEmpty) {
      options.setExperimentalOption("prefs", buildPrefs(config.capabilities.preferences))
    }

    // Mobile emulation
    configureMobileEmulation(options, config.mobileEmulation)

    // Proxy + DevTools/BiDi
    config.proxy.foreach(configureProxy(options, _))
    setDevToolsAndBiDiCapabilities(options, config)
    options
  }

  // Build a Java preferences map suitable for Chromium experimental option "prefs"
  private def buildPrefs(preferences: Map[String, Any]): java.util.Map[String, Object] = {
    val prefs = new java.util.HashMap[String, Object]()
    preferences.foreach { case (k, v) => prefs.put(k, v.asInstanceOf[Object]) }
    prefs
  }

  // Unified mobile emulation for all Chromium-based browsers (Chrome and Edge)
  private def configureMobileEmulation(options: ChromiumOptions[_], mobileEmulation: Option[MobileDevice]): Unit = {
    mobileEmulation.foreach {
      case MobileDevice.Preset(name) =>
        val m = new java.util.HashMap[String, Object]()
        m.put("deviceName", name)
        options.setExperimentalOption("mobileEmulation", m)
      case MobileDevice.Custom(width, height, pixelRatio, userAgent) =>
        val devMetrics = new java.util.HashMap[String, Object]()
        devMetrics.put("width", Int.box(width))
        devMetrics.put("height", Int.box(height))
        devMetrics.put("deviceScaleFactor", Double.box(pixelRatio))
        devMetrics.put("mobile", Boolean.box(true))
        userAgent.foreach(ua => devMetrics.put("userAgent", ua))
        options.setExperimentalOption("mobileEmulation", devMetrics)
    }
  }
}

object Browser {
  case object Chrome extends Browser("chrome") {
    def createDriver(config: BrowserConfig): WebDriver = {
      val options = new ChromeOptions()
      binaryFromDriver(config).foreach(p => options.setBinary(p.toFile))
      configureChromiumOptions(options, config)
      configureDriverExecutable("webdriver.chrome.driver", config)

      createDriverWithWindow(new ChromeDriver(options), config.windowSize)
    }
  }

  case object Firefox extends Browser("firefox") {
    def createDriver(config: BrowserConfig): WebDriver = {
      val options = new FirefoxOptions()
      if (config.headless) options.addArguments("-headless")
      binaryFromDriver(config).foreach(p => options.setBinary(p.toString))
      options.setAcceptInsecureCerts(config.acceptInsecureCerts)
      options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
      config.capabilities.arguments.foreach(options.addArguments(_))
      config.proxy.foreach(configureProxy(options, _))
      setDevToolsAndBiDiCapabilities(options, config)

      configureFirefoxProfile(options, config.capabilities.preferences)
      configureDriverExecutable("webdriver.gecko.driver", config)

      createDriverWithWindow(new FirefoxDriver(options), config.windowSize)
    }

    private def configureFirefoxProfile(options: FirefoxOptions, preferences: Map[String, Any]): Unit = {
      if (preferences.nonEmpty) {
        val profile = new FirefoxProfile()
        preferences.foreach {
          case (k, v: java.lang.Boolean) => profile.setPreference(k, v.booleanValue())
          case (k, v: Boolean) => profile.setPreference(k, v)
          case (k, v: java.lang.Integer) => profile.setPreference(k, v.intValue())
          case (k, v: Int) => profile.setPreference(k, v)
          case (k, v: java.lang.Double) => profile.setPreference(k, v.doubleValue())
          case (k, v: Double) => profile.setPreference(k, v)
          case (k, v: String) => profile.setPreference(k, v)
          case _ => ()
        }
        options.setProfile(profile)
      }
    }
  }

  case object Edge extends Browser("edge") {
    def createDriver(config: BrowserConfig): WebDriver = {
      val options = new EdgeOptions()
      binaryFromDriver(config).foreach(p => options.setBinary(p.toFile))
      configureChromiumOptions(options, config)
      configureDriverExecutable("webdriver.edge.driver", config)

      createDriverWithWindow(new EdgeDriver(options), config.windowSize)
    }
  }

  case object Safari extends Browser("safari") {
    def createDriver(config: BrowserConfig): WebDriver = {
      val options = new SafariOptions()
      options.setAcceptInsecureCerts(config.acceptInsecureCerts)
      options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
      new SafariDriver(options)
    }
  }

  final case class Remote(url: java.net.URL) extends Browser("remote") {
    def createDriver(config: BrowserConfig): WebDriver = {
      // Infer target browser name from capabilities.environment("browserName") with sensible default
      val browserName = config.capabilities.environment.getOrElse("browserName", "chrome").toLowerCase

      val options = createRemoteOptions(browserName, config)

      // Common capabilities for all remote browsers
      options.setCapability("browserName", browserName)
      setDevToolsAndBiDiCapabilities(options, config)
      config.proxy.foreach(p => configureProxy(options, p))

      new RemoteWebDriver(url, options)
    }

    private def createRemoteOptions(browserName: String, config: BrowserConfig): MutableCapabilities = {
      browserName match {
        case "firefox" =>
          createFirefoxOptions(config)
        case "edge" =>
          createEdgeOptions(config)
        case "safari" =>
          createSafariOptions(config)
        case _ =>
          createChromeOptions(config)
      }
    }

    private def createFirefoxOptions(config: BrowserConfig): FirefoxOptions = {
      val options = new FirefoxOptions()
      if (config.headless) options.addArguments("-headless")
      options.setAcceptInsecureCerts(config.acceptInsecureCerts)
      options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
      config.capabilities.arguments.foreach(options.addArguments(_))
      options
    }

    private def createEdgeOptions(config: BrowserConfig): EdgeOptions = {
      val options = new EdgeOptions()
      configureChromiumOptions(options, config)
      options
    }

    private def createSafariOptions(config: BrowserConfig): SafariOptions = {
      val options = new SafariOptions()
      options.setAcceptInsecureCerts(config.acceptInsecureCerts)
      options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
      options
    }

    private def createChromeOptions(config: BrowserConfig): ChromeOptions = {
      val options = new ChromeOptions()
      configureChromiumOptions(options, config)
      options
    }

  }
}
