package org.scalajs.jsenv.selenium

import java.nio.file.Path

/**
 * Optional browser-specific knobs that complement the high-level [[BrowserConfig]].
 *
 *  @param arguments Command-line flags forwarded to the underlying Selenium options. They are appended via
 *                   `Browser.configureChromiumOptions` for Chromium-based browsers or corresponding Firefox
 *                   helpers, so use the native browser switches (e.g. `--disable-gpu`).
 *  @param preferences Key/value pairs injected into browser profiles. For Firefox we translate the entries into
 *                     `FirefoxProfile#setPreference`, while for Chromium we expose them as the experimental `prefs`
 *                     capability inside `Browser.configureChromiumOptions`.
 *  @param extensions Browser extension bundles that should be pre-loaded. Each entry is converted to a `java.io.File`
 *                    and passed to Selenium, which currently supports Chromium-based `.crx` archives.
 *  @param environment Environment-like metadata attached to the capabilities block. Remote sessions use
 *                     `environment("browserName")` to infer a browser default inside [[Browser.Remote]], and the
 *                     entries are also propagated into BiDi feature detection decisions in the BiDi support helpers.
 */
final case class BrowserCapabilities(arguments: Seq[String] = Seq.empty,
                                     preferences: Map[String, Any] = Map.empty,
                                     extensions: Seq[Path] = Seq.empty,
                                     environment: Map[String, String] = Map.empty)

/** Marker type describing the mobile emulation profile requested for Chromium-based browsers. */
sealed trait MobileDevice

object MobileDevice {
  /** Uses Chrome/Edge's pre-defined device profile by name (forwards to `deviceName` experimental option). */
  final case class Preset(name: String) extends MobileDevice

  /**
   * Custom mobile emulation overrides that mirror Chromium's `mobileEmulation` dictionary.
   *
   *  @param width  Viewport width in CSS pixels.
   *  @param height Viewport height in CSS pixels.
   *  @param pixelRatio Device scale factor conveyed via `deviceScaleFactor`.
   *  @param userAgent Optional UA string override; when omitted Chromium keeps its default.
   */
  final case class Custom(width: Int,
                          height: Int,
                          pixelRatio: Double,
                          userAgent: Option[String]) extends MobileDevice
}

/**
 * Proxy tunnelling settings that are mapped onto Selenium's `Proxy` capability.
 *
 *  @param proxyType   Selenium proxy type identifier (e.g. `manual`, `pac`); validated in `Browser.configureProxy`.
 *  @param httpProxy   Host/port pair applied to HTTP traffic via `Proxy#setHttpProxy` when defined.
 *  @param sslProxy    Host/port pair applied to HTTPS traffic via `Proxy#setSslProxy` when defined.
 *  @param noProxy     Explicit bypass hosts appended to `Proxy#setNoProxy` as a comma-separated list.
 */
final case class ProxyConfig(proxyType: String,
                             httpProxy: Option[String] = None,
                             sslProxy: Option[String] = None,
                             noProxy: Seq[String] = Seq.empty)

/**
 * Mirrors Selenium's page load strategies and bridges them via [[toSelenium]].
 *
 * These values are fed into `options.setPageLoadStrategy` within [[Browser]] implementations to influence the
 * driver-side interpretation of navigation completion.
 */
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

/**
 * Verbosity levels intended to filter logging across the Selenium JS env runtime.
 *
 *  @todo The captured value is currently stored on [[SeleniumConfig.logLevel]] but we do not yet gate log emission
 *        inside the internal logger / Selenium runtime. Wire the filter before the next release so the setting has user-visible
 *        impact.
 */
sealed trait LogLevel extends Product with Serializable

object LogLevel {
  case object Off extends LogLevel

  case object Error extends LogLevel

  case object Warn extends LogLevel

  case object Info extends LogLevel

  case object Debug extends LogLevel

  case object Trace extends LogLevel
}

/**
 * Configures how the WebDriver executable is resolved.
 *
 * [[DriverProvider.SeleniumManager]] delegates to Selenium's built-in manager, whereas [[DriverProvider.Custom]] lets
 * callers specify both a driver executable and, optionally, an alternate browser binary (used via
 * `Browser.binaryFromDriver` and the per-browser `configureDriverExecutable` helpers).
 */
sealed trait DriverProvider extends Product with Serializable

object DriverProvider {
  case object SeleniumManager extends DriverProvider

  /** Supplies a custom WebDriver binary and, optionally, an alternate browser executable. */
  final case class Custom(driverPath: Path, browserBinary: Option[Path] = None) extends DriverProvider
}

/**
 * Defines features attached to the WebDriver BiDi session.
 *
 * BiDi support is negotiated inside the BiDi initialisation routine; each flag in this configuration toggles observers or
 * recording pipelines when the target browser exposes the capability (`BiDiFeatureMatrix`).
 *
 * @param forwardConsoleLogs Whether console entries are forwarded through the js-env log bridge.
 * @param failOnJavaScriptErrors When enabled, the run aborts if the BiDi log stream records an error entry.
 * @param logNetworkEvents Enables network event subscription for diagnostic output.
 * @param logNavigationEvents Enables navigation event subscription (subject to browser support constraints).
 * @param logScriptEvents Emits script lifecycle events via BiDi.
 * @param captureScriptMessages Captures `window.__seleniumJsEnv` message payloads as BiDi script logs.
 * @param preloadScripts Paths or identifiers of BiDi preload scripts injected before user code runs.
 */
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

/**
 * High-level browser configuration applied before launching a WebDriver session.
 *
 * Each field is consumed by the concrete [[Browser]] implementations while materialising Selenium `Options`
 * instances. See `Browser.configureChromiumOptions` and related helpers for the wiring.
 *
 * @param browser           Target browser flavour (Chrome, Firefox, Edge, Safari, Remote, ...).
 * @param headless          Toggles headless mode (`--headless=new` for Chromium or `-headless` for Firefox).
 * @param driverProvider    Strategy for locating WebDriver binaries. Custom providers update JVM system properties
 *                          through browser-specific `configureDriverExecutable` hooks.
 * @param capabilities      Additional command-line args, preferences, extensions, and metadata as per
 *                          [[BrowserCapabilities]].
 * @param windowSize        Optional viewport size applied via `driver.manage().window().setSize` after session start.
 * @param mobileEmulation   Mobile emulation profile forwarded to Chromium options.
 * @param acceptInsecureCerts Whether TLS certificate validation should be skipped; surfaced through
 *                            `options.setAcceptInsecureCerts`.
 * @param proxy             Per-session proxy definition installed onto the Selenium options object.
 * @param pageLoadStrategy  Delegates to Selenium's page load strategy enum to alter navigation timeouts.
 * @param enableBiDi        Requests BiDi enablement; we add `webSocketUrl` capability and later negotiate features.
 * @param enableDevTools    Enables Chromedriver DevTools via the `se:cdp` capability when possible.
 */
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
/** Controls how Scala.js artifacts are embedded on the HTML page. */
sealed trait ModuleKind extends Product with Serializable

object ModuleKind {
  /** Emits the compiled output as classic `<script>` tags. */
  case object Script extends ModuleKind
  /** Emits ES modules that leverage `<script type="module">` tags. */
  case object ESModule extends ModuleKind
}

/** Module loading strategy for handling completion timing with dynamic imports. */
sealed trait ModuleLoadStrategy extends Product with Serializable

object ModuleLoadStrategy {

  /** Auto-complete once the runtime detects that modules finished evaluating (default behaviour). */
  case object Auto extends ModuleLoadStrategy

  /** Wait for `window.load` event before auto-completion. */
  case object WaitForLoad extends ModuleLoadStrategy

  /** Require explicit completion via API calls */
  case object Manual extends ModuleLoadStrategy
}

/** Encapsulates dev-server provisioning options for module loading. */
sealed trait Server extends Product with Serializable

object Server {
  /** Spins up a managed HTTP dev server on the supplied (or random) port. */
  final case class Embedded(port: Option[Int] = None) extends Server
  /** Points to a user-managed HTTP endpoint that already serves the compiled assets. */
  final case class External(baseUrl: String) extends Server
  case object Disabled extends Server
  
  /** Default configuration: embedded server with random port */
  val default: Server = Embedded(None)
}

/**
 * Describes how Scala.js modules are resolved and served at runtime.
 *
 *  @param moduleKind        Mirrors the Scala.js linker output kind and controls script tags inside the Selenium runtime.
 *  @param moduleResolver    Import map resolver that rewrites specifiers relative to the active dev server.
 *  @param nodeModulesPath   Optional node_modules root passed to the dev-server pool for embedded servers.
 *  @param serverConfig      Embedded/external/disabled server strategy negotiated during Selenium runtime start-up.
 */
final case class ModuleConfig(moduleKind: ModuleKind,
                              moduleResolver: ModuleResolver = ModuleResolver.empty,
                              nodeModulesPath: Option[Path] = None,
                              serverConfig: Server = Server.default)

/**
 * Consolidates all runtime timeout knobs expressed in seconds.
 *
 * The Selenium runtime feeds the page/script/implicit wait values into WebDriver's timeout manager, while
 * `JSSetup.setupFile` serialises `moduleLoadWait` into the bootstrap snippet for `WaitForLoad` / `Manual` flows.
 *
 * @param script          Upper bound for script execution (WebDriver `scriptTimeout`).
 * @param page            Upper bound for page loads (WebDriver `pageLoadTimeout`).
 * @param implicitWait    Optional implicit wait applied via `timeouts().implicitlyWait`; omitted to retain defaults.
 * @param moduleLoadWait  Maximum time to wait (seconds) before the Scala.js bootstrap considers a module load stalled
 *                        in `WaitForLoad` mode. Defaults to [[TimeoutConfig.DefaultModuleLoadWait]].
 */
final case class TimeoutConfig(script: Int,
                               page: Int,
                               implicitWait: Option[Int] = None,
                               moduleLoadWait: Int = TimeoutConfig.DefaultModuleLoadWait) {
  require(script > 0, s"Script timeout must be positive, got: $script")
  require(page > 0, s"Page timeout must be positive, got: $page")
  implicitWait.foreach { value =>
    require(value > 0, s"Implicit wait timeout must be positive, got: $value")
  }
  require(moduleLoadWait > 0, s"Module load timeout must be positive, got: $moduleLoadWait")
}

object TimeoutConfig {
  val DefaultModuleLoadWait: Int = 30
}

/**
 * Aggregate Selenium JS env configuration passed into the Selenium runtime entry points.
 *
 * @param browser               Browser-specific knobs, forwarded to [[Browser]] factories before session creation.
 * @param moduleConfig          Module resolver + dev-server wiring for HTML/JS materialisation handled by the Selenium runtime.
 * @param timeoutConfig         Timeouts enforced both in WebDriver and inside the generated setup script.
 * @param enableBiDi            Mirrors [[BrowserConfig.enableBiDi]] at the top level and drives BiDi negotiation.
 * @param enableDevTools        Mirrors [[BrowserConfig.enableDevTools]] at the top level for convenience.
 * @param biDiConfig            Feature toggles consumed during BiDi initialisation.
 * @param logLevel              Desired logging verbosity captured for future filtering. See TODO in [[LogLevel]].
 * @param environmentVariables  Key-value pairs exposed to user code via `window.__SCALAJS_ENV__` within
 *                              the generated HTML page. Merge precedence favours `RunConfig.env` during execution.
 * @param initScript            Optional JavaScript snippet injected ahead of application modules in the generated
 *                              HTML page.
 * @param moduleLoadingStrategy Completion mode for Scala.js modules (auto/wait/manual) used by the JS setup helpers.
 * @param logger                Internal logger abstraction receiving diagnostic output throughout the run lifecycle.
 */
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
