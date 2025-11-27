package org.scalajs.jsenv.selenium

import java.nio.file.Path

import scala.util.Try

import org.scalajs.logging.Logger as JSLogger

import org.openqa.selenium.*
import org.openqa.selenium.chrome.*
import org.openqa.selenium.chromium.ChromiumOptions
import org.openqa.selenium.edge.*
import org.openqa.selenium.firefox.*
import org.openqa.selenium.remote.*
import org.openqa.selenium.safari.*

sealed abstract class Browser(val name: String) extends Product with Serializable {
  /** Create a WebDriver instance for this browser.
   *
   * @param config Browser configuration including capabilities and driver setup
   * @param logger Logger for diagnostic messages during driver creation
   * @return Configured WebDriver instance
   */
  def createDriver(config: BrowserProfile, logger: JSLogger): WebDriver
}

object Browser {
  
  // ========== Helper Methods for WebDriver Configuration ==========
  
  /** Extracts binary path from driver configuration if using custom driver. */
  private def binaryFromDriver(config: BrowserProfile): Option[Path] =
    config.driverProvider match {
      case DriverProvider.Custom(_, binary) => binary
      case _ => None
    }

  /** Configures Selenium proxy from ProxyConfig. */
  private def configureProxy(options: MutableCapabilities, proxy: ProxyConfig): Unit = {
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

  /** Clears a system property, logging any failures as warnings.
   *
   * This is a best-effort operation. SecurityException may occur in sandboxed
   * environments (e.g., applets, restrictive security managers). Failures are
   * logged as warnings since the property is typically already cleared or irrelevant.
   */
  private def clearProperty(propertyKey: String, logger: JSLogger): Unit = {
    Try(System.clearProperty(propertyKey)).recover {
      case ex: SecurityException =>
        logger.warn(s"Unable to clear system property '$propertyKey': ${ex.getMessage}")
      case ex =>
        logger.warn(s"Failed to clear system property '$propertyKey': ${ex.getClass.getSimpleName}: ${ex.getMessage}")
    }
  }

  /** Configures driver executable path from configuration. */
  private def configureDriverExecutable(propertyKey: String, config: BrowserProfile, logger: JSLogger): Unit = {
    config.driverProvider match {
      case DriverProvider.Custom(driverPath, _) =>
        System.setProperty(propertyKey, driverPath.toString)
        logger.debug(s"Set driver executable property '$propertyKey' to: $driverPath")
      case DriverProvider.SeleniumManager =>
        clearProperty(propertyKey, logger)
        logger.debug(s"Cleared driver executable property '$propertyKey' (using Selenium Manager)")
    }
  }

  /** Sets DevTools capability on options (best-effort). */
  private def setDevToolsCapability(options: MutableCapabilities, config: BrowserProfile, logger: JSLogger): Unit = {
    if (config.enableDevTools) {
      Try(options.setCapability("se:cdp", true)).recover {
        case ex =>
          logger.warn(s"Failed to enable DevTools capability: ${ex.getClass.getSimpleName}: ${ex.getMessage}")
      }
    }
  }

  /** Sets window size on driver (best-effort). */
  private def setWindowSize(driver: WebDriver, windowSize: Option[(Int, Int)], logger: JSLogger): Unit = {
    windowSize.foreach { case (w, h) =>
      // Best-effort window sizing: may fail on headless browsers or restrictive window managers
      Try(driver.manage().window().setSize(new Dimension(w, h))).recover {
        case ex =>
          logger.warn(s"Failed to set window size to ${w}x${h}: ${ex.getClass.getSimpleName}: ${ex.getMessage}")
      }
    }
  }

  /** Helper to create a driver and apply optional window sizing before returning it. */
  private def createDriverWithWindow[T <: WebDriver](mk: => T, windowSize: Option[(Int, Int)], logger: JSLogger): T = {
    val driver = mk
    setWindowSize(driver, windowSize, logger)
    driver
  }

  // ========== Chromium-Specific Configuration Methods ==========

  // Unified configuration for Chromium-based browsers (Chrome and Edge share the same base class)
  private def configureChromiumOptions(options: ChromiumOptions[_], config: BrowserProfile, logger: JSLogger): Unit = {
    if (config.headless) {
      logger.debug("Configuring Chromium browser in headless mode")
      options.addArguments("--headless=new")
    }
    
    logger.debug(s"Configuring Chromium browser: acceptInsecureCerts=${config.acceptInsecureCerts}, " +
      s"pageLoadStrategy=${config.pageLoadStrategy}")
    options.setAcceptInsecureCerts(config.acceptInsecureCerts)
    options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
    
    if (config.capabilities.arguments.nonEmpty) {
      logger.debug(s"Adding ${config.capabilities.arguments.size} custom arguments to Chromium browser: " +
        s"${config.capabilities.arguments.mkString(", ")}")
      config.capabilities.arguments.foreach(options.addArguments(_))
    }

    val exclusions = Set(
      "enable-logging",
      "enable-automation"
    )
    logger.debug(s"Excluding Chromium switches: ${exclusions.mkString(", ")}")
    options.setExperimentalOption("excludeSwitches", exclusions.toArray)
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

  // ========== Browser Implementations ==========

  case object Chrome extends Browser("chrome") {
    def createDriver(config: BrowserProfile, logger: JSLogger): WebDriver = {
      logger.debug("Initialising Chrome WebDriver")
      
      val options = new ChromeOptions()
      binaryFromDriver(config).foreach { p =>
        logger.debug(s"Setting Chrome binary path: $p")
        options.setBinary(p.toFile)
      }
      
      config.proxy.foreach { p =>
        logger.debug(s"Configuring proxy for Chrome: ${p.proxyType}")
        configureProxy(options, p)
      }
      
      setDevToolsCapability(options, config, logger)
      configureChromiumOptions(options, config, logger)
      configureDriverExecutable("webdriver.chrome.driver", config, logger)

      logger.debug("Creating Chrome driver instance")
      createDriverWithWindow(new ChromeDriver(options), config.windowSize, logger)
    }
  }

  case object Firefox extends Browser("firefox") {
    def createDriver(config: BrowserProfile, logger: JSLogger): WebDriver = {
      logger.debug("Initialising Firefox WebDriver")
      
      val options = new FirefoxOptions()
      if (config.headless) {
        logger.debug("Configuring Firefox in headless mode")
        options.addArguments("-headless")
      }
      
      binaryFromDriver(config).foreach { p =>
        logger.debug(s"Setting Firefox binary path: $p")
        options.setBinary(p.toString)
      }
      
      logger.debug(s"Configuring Firefox: acceptInsecureCerts=${config.acceptInsecureCerts}, " +
        s"pageLoadStrategy=${config.pageLoadStrategy}")
      options.setAcceptInsecureCerts(config.acceptInsecureCerts)
      options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
      
      if (config.capabilities.arguments.nonEmpty) {
        logger.debug(s"Adding ${config.capabilities.arguments.size} custom arguments to Firefox: " +
          s"${config.capabilities.arguments.mkString(", ")}")
        config.capabilities.arguments.foreach(options.addArguments(_))
      }
      
      config.proxy.foreach { p =>
        logger.debug(s"Configuring proxy for Firefox: ${p.proxyType}")
        configureProxy(options, p)
      }
      
      setDevToolsCapability(options, config, logger)

      configureFirefoxProfile(options, config.capabilities.preferences, logger)
      configureDriverExecutable("webdriver.gecko.driver", config, logger)

      logger.debug("Creating Firefox driver instance")
      createDriverWithWindow(new FirefoxDriver(options), config.windowSize, logger)
    }

    private def configureFirefoxProfile(options: FirefoxOptions, preferences: Map[String, Any], logger: JSLogger): Unit = {
      if (preferences.nonEmpty) {
        logger.debug(s"Configuring Firefox profile with ${preferences.size} custom preferences")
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
    def createDriver(config: BrowserProfile, logger: JSLogger): WebDriver = {
      logger.debug("Initialising Edge WebDriver")
      
      val options = new EdgeOptions()
      binaryFromDriver(config).foreach { p =>
        logger.debug(s"Setting Edge binary path: $p")
        options.setBinary(p.toFile)
      }
      
      config.proxy.foreach { p =>
        logger.debug(s"Configuring proxy for Edge: ${p.proxyType}")
        configureProxy(options, p)
      }
      
      setDevToolsCapability(options, config, logger)
      configureChromiumOptions(options, config, logger)
      configureDriverExecutable("webdriver.edge.driver", config, logger)

      logger.debug("Creating Edge driver instance")
      createDriverWithWindow(new EdgeDriver(options), config.windowSize, logger)
    }
  }

  case object Safari extends Browser("safari") {
    def createDriver(config: BrowserProfile, logger: JSLogger): WebDriver = {
      logger.debug("Initialising Safari WebDriver")
      
      val options = new SafariOptions()
      logger.debug(s"Configuring Safari: acceptInsecureCerts=${config.acceptInsecureCerts}, " +
        s"pageLoadStrategy=${config.pageLoadStrategy}")
      options.setAcceptInsecureCerts(config.acceptInsecureCerts)
      options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
      
      logger.debug("Creating Safari driver instance")
      new SafariDriver(options)
    }
  }

  final case class Remote(url: java.net.URL) extends Browser("remote") {
    def createDriver(config: BrowserProfile, logger: JSLogger): WebDriver = {
      logger.debug(s"Initialising Remote WebDriver at: $url")
      
      // Infer target browser name from capabilities.environment("browserName") with sensible default
      val browserName = config.capabilities.environment.getOrElse("browserName", "chrome").toLowerCase
      logger.debug(s"Remote browser type: $browserName")

      val options = createRemoteOptions(browserName, config, logger)

      // Common capabilities for all remote browsers
      logger.debug(s"Setting remote browser capability: browserName=$browserName")
      options.setCapability("browserName", browserName)
      setDevToolsCapability(options, config, logger)
      config.proxy.foreach { p =>
        logger.debug(s"Configuring proxy for remote browser: ${p.proxyType}")
        configureProxy(options, p)
      }

      logger.debug("Creating remote WebDriver instance")
      new RemoteWebDriver(url, options)
    }

    private def createRemoteOptions(browserName: String, config: BrowserProfile, logger: JSLogger): MutableCapabilities = {
      logger.debug(s"Creating remote options for browser: $browserName")
      browserName match {
        case "firefox" =>
          logger.debug("Using Firefox options for remote browser")
          createFirefoxOptions(config, logger)
        case "edge" =>
          logger.debug("Using Edge options for remote browser")
          createEdgeOptions(config, logger)
        case "safari" =>
          logger.debug("Using Safari options for remote browser")
          createSafariOptions(config, logger)
        case _ =>
          logger.debug("Using Chrome options for remote browser (default)")
          createChromeOptions(config, logger)
      }
    }

    private def createFirefoxOptions(config: BrowserProfile, logger: JSLogger): FirefoxOptions = {
      val options = new FirefoxOptions()
      if (config.headless) {
        logger.debug("Configuring remote Firefox in headless mode")
        options.addArguments("-headless")
      }
      logger.debug(s"Configuring remote Firefox: acceptInsecureCerts=${config.acceptInsecureCerts}, " +
        s"pageLoadStrategy=${config.pageLoadStrategy}")
      options.setAcceptInsecureCerts(config.acceptInsecureCerts)
      options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
      if (config.capabilities.arguments.nonEmpty) {
        logger.debug(s"Adding ${config.capabilities.arguments.size} custom arguments to remote Firefox")
        config.capabilities.arguments.foreach(options.addArguments(_))
      }
      options
    }

    private def createEdgeOptions(config: BrowserProfile, logger: JSLogger): EdgeOptions = {
      val options = new EdgeOptions()
      configureChromiumOptions(options, config, logger)
      options
    }

    private def createSafariOptions(config: BrowserProfile, logger: JSLogger): SafariOptions = {
      val options = new SafariOptions()
      logger.debug(s"Configuring remote Safari: acceptInsecureCerts=${config.acceptInsecureCerts}, " +
        s"pageLoadStrategy=${config.pageLoadStrategy}")
      options.setAcceptInsecureCerts(config.acceptInsecureCerts)
      options.setPageLoadStrategy(config.pageLoadStrategy.toSelenium)
      options
    }

    private def createChromeOptions(config: BrowserProfile, logger: JSLogger): ChromeOptions = {
      val options = new ChromeOptions()
      configureChromiumOptions(options, config, logger)
      options
    }

  }
}
