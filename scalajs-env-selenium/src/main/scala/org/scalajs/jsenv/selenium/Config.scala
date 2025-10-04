package org.scalajs.jsenv.selenium

import java.nio.file.Path
import scala.concurrent.duration.FiniteDuration

final case class BrowserCapabilities(arguments: Seq[String] = Seq.empty,
                                     preferences: Map[String, Any] = Map.empty,
                                     extensions: Seq[Path] = Seq.empty,
                                     environment: Map[String, String] = Map.empty)

sealed trait MobileDevice

object MobileDevice {
  final case class Preset(name: String) extends MobileDevice

  final case class Custom(width: Int,
                          height: Int,
                          pixelRatio: Double,
                          userAgent: Option[String]) extends MobileDevice
}

final case class ProxyConfig(proxyType: String,
                             httpProxy: Option[String] = None,
                             sslProxy: Option[String] = None,
                             noProxy: Seq[String] = Seq.empty)

sealed trait PageLoadStrategy extends Product with Serializable {
  def toSelenium: org.openqa.selenium.PageLoadStrategy
}

object PageLoadStrategy {
  case object Normal extends PageLoadStrategy {
    def toSelenium = org.openqa.selenium.PageLoadStrategy.NORMAL
  }

  case object Eager extends PageLoadStrategy {
    def toSelenium = org.openqa.selenium.PageLoadStrategy.EAGER
  }

  case object None extends PageLoadStrategy {
    def toSelenium = org.openqa.selenium.PageLoadStrategy.NONE
  }
}

sealed trait LogLevel extends Product with Serializable

object LogLevel {
  case object Off extends LogLevel

  case object Error extends LogLevel

  case object Warn extends LogLevel

  case object Info extends LogLevel

  case object Debug extends LogLevel

  case object Trace extends LogLevel
}

sealed trait DriverProvider extends Product with Serializable

object DriverProvider {
  case object SeleniumManager extends DriverProvider

  final case class Custom(driverPath: Path, browserBinary: Option[Path] = None) extends DriverProvider
}

final case class BiDiConfig private(forwardConsoleLogs: Boolean,
                                    failOnJavaScriptErrors: Boolean,
                                    logNetworkEvents: Boolean,
                                    logNavigationEvents: Boolean,
                                    logScriptEvents: Boolean,
                                    captureScriptMessages: Boolean,
                                    preloadScripts: Seq[String])

object BiDiConfig {
  private val emptyScripts: Seq[String] = Seq.empty

  val Disabled: BiDiConfig = new BiDiConfig(
    forwardConsoleLogs = false,
    failOnJavaScriptErrors = false,
    logNetworkEvents = false,
    logNavigationEvents = false,
    logScriptEvents = false,
    captureScriptMessages = false,
    preloadScripts = emptyScripts
  )

  def apply(
             forwardConsoleLogs: Boolean,
             failOnJavaScriptErrors: Boolean,
             logNetworkEvents: Boolean,
             logNavigationEvents: Boolean,
             logScriptEvents: Boolean,
             captureScriptMessages: Boolean,
             preloadScripts: Seq[String]): BiDiConfig =
    new BiDiConfig(
      forwardConsoleLogs = forwardConsoleLogs,
      failOnJavaScriptErrors = failOnJavaScriptErrors,
      logNetworkEvents = logNetworkEvents,
      logNavigationEvents = logNavigationEvents,
      logScriptEvents = logScriptEvents,
      captureScriptMessages = captureScriptMessages,
      preloadScripts = preloadScripts
    )

  def default: BiDiConfig = Disabled
}

final case class BrowserConfig(browser: Browser,
                               headless: Boolean = false,
                               driverProvider: DriverProvider = DriverProvider.SeleniumManager,
                               capabilities: BrowserCapabilities = BrowserCapabilities(),
                               windowSize: Option[(Int, Int)] = None,
                               mobileEmulation: Option[MobileDevice] = None,
                               acceptInsecureCerts: Boolean = false,
                               proxy: Option[ProxyConfig] = None,
                               pageLoadStrategy: PageLoadStrategy = PageLoadStrategy.Normal,
                               enableBiDi: Boolean = false,
                               enableDevTools: Boolean = false)

// We intentionally keep a local ModuleKind to express desired tag type at runtime.
sealed trait ModuleKind extends Product with Serializable

object ModuleKind {
  case object Script extends ModuleKind
  case object ESModule extends ModuleKind
}

/** Module loading strategy for handling completion timing with dynamic imports. */
sealed trait ModuleLoadStrategy extends Product with Serializable

object ModuleLoadStrategy {

  case object Auto extends ModuleLoadStrategy

  /** Wait for `window.load` event before auto-completion, with configurable timeout.
   *
   * @param timeout Maximum time to wait for load event (default: 30 seconds).
   *                If load doesn't occur within timeout, fail with an error.
   */
  final case class WaitForLoad(timeout: Int = 30) extends ModuleLoadStrategy {
    require(timeout > 0, s"WaitForLoad timeout must be positive, got: $timeout")
  }

  /** Require explicit completion via API calls */
  case object Manual extends ModuleLoadStrategy
}

sealed trait Server extends Product with Serializable

object Server {
  final case class Embedded(port: Option[Int] = None) extends Server
  final case class External(baseUrl: String) extends Server
  case object Disabled extends Server
  
  /** Default configuration: embedded server with random port */
  val default: Server = Embedded(None)
}

final case class ModuleConfig(moduleKind: ModuleKind,
                              moduleResolver: ModuleResolver = ModuleResolver.empty,
                              nodeModulesPath: Option[Path] = None,
                              serverConfig: Server = Server.default)

final case class TimeoutConfig(script: FiniteDuration,
                               page: FiniteDuration,
                               implicitWait: Option[FiniteDuration] = None)

final case class SeleniumConfig(browser: BrowserConfig,
                                moduleConfig: ModuleConfig,
                                timeoutConfig: TimeoutConfig,
                                enableBiDi: Boolean = false,
                                enableDevTools: Boolean = false,
                                biDiConfig: BiDiConfig = BiDiConfig.default,
                                logLevel: LogLevel = LogLevel.Info,
                                environmentVariables: Map[String, String] = Map.empty,
                                initScript: Option[String] = None,
                                moduleLoadingStrategy: ModuleLoadStrategy = ModuleLoadStrategy.Auto,
                                logger: Logger = Logger.Console)
