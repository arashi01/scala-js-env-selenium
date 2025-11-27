package org.scalajs.jsenv.selenium

import java.io.File
import java.net.URL
import java.net.URL
import java.nio.file.Path
import java.util.logging.Level as JULLevel

import org.scalajs.logging.Level as JSLevel
import org.scalajs.logging.Logger as JSLogger

/**
 * Optional browser-specific knobs that complement the high-level [[BrowserProfile]].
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
 *                     `environment("browserName")` to infer a browser default inside [[Browser.Remote]].
 */
final case class BrowserCapabilities(arguments: Seq[String],
                                     preferences: Map[String, Any],
                                     extensions: Seq[Path],
                                     environment: Map[String, String]) {

  def withArguments(values: Seq[String]): BrowserCapabilities = copy(arguments = values)

  def withPreferences(values: Map[String, Any]): BrowserCapabilities = copy(preferences = values)

  def withExtensions(values: Seq[Path]): BrowserCapabilities = copy(extensions = values)

  def withEnvironment(values: Map[String, String]): BrowserCapabilities = copy(environment = values)
}

object BrowserCapabilities {
  def empty: BrowserCapabilities =
    new BrowserCapabilities(Seq.empty, Map.empty, Seq.empty, Map.empty)

  def apply(): BrowserCapabilities = empty
}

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
                             httpProxy: Option[String],
                             sslProxy: Option[String],
                             noProxy: Seq[String]) {

  def withHttpProxy(value: Option[String]): ProxyConfig = copy(httpProxy = value)

  def withSslProxy(value: Option[String]): ProxyConfig = copy(sslProxy = value)

  def withNoProxy(entries: Seq[String]): ProxyConfig = copy(noProxy = entries)
}

object ProxyConfig {
  def apply(proxyType: String): ProxyConfig =
    new ProxyConfig(proxyType, None, None, Seq.empty)
}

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
  final case class Custom(driverPath: Path, browserBinary: Option[Path]) extends DriverProvider {
    def withBrowserBinary(value: Option[Path]): Custom = copy(browserBinary = value)
  }

  object Custom {
    def apply(driverPath: Path): Custom = new Custom(driverPath, None)
  }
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
 * @param enableDevTools    Enables Chromium DevTools via the `se:cdp` capability when possible (best effort).
 */
final case class BrowserProfile(browser: Browser,
                               headless: Boolean,
                               driverProvider: DriverProvider,
                               capabilities: BrowserCapabilities,
                               windowSize: Option[(Int, Int)],
                               mobileEmulation: Option[MobileDevice],
                               acceptInsecureCerts: Boolean,
                               proxy: Option[ProxyConfig],
                               pageLoadStrategy: PageLoadStrategy,
                               enableDevTools: Boolean) {

  def withBrowser(value: Browser): BrowserProfile = copy(browser = value)

  def withHeadless(value: Boolean): BrowserProfile = copy(headless = value)

  def withDriverProvider(value: DriverProvider): BrowserProfile = copy(driverProvider = value)

  def withCapabilities(value: BrowserCapabilities): BrowserProfile = copy(capabilities = value)

  def withWindowSize(value: Option[(Int, Int)]): BrowserProfile = copy(windowSize = value)

  def withMobileEmulation(value: Option[MobileDevice]): BrowserProfile = copy(mobileEmulation = value)

  def withAcceptInsecureCerts(value: Boolean): BrowserProfile = copy(acceptInsecureCerts = value)

  def withProxy(value: Option[ProxyConfig]): BrowserProfile = copy(proxy = value)

  def withPageLoadStrategy(value: PageLoadStrategy): BrowserProfile = copy(pageLoadStrategy = value)

  def withEnableDevTools(value: Boolean): BrowserProfile = copy(enableDevTools = value)
}

object BrowserProfile {
  def apply(browser: Browser): BrowserProfile =
    new BrowserProfile(
      browser = browser,
      headless = false,
      driverProvider = DriverProvider.SeleniumManager,
      capabilities = BrowserCapabilities.empty,
      windowSize = None,
      mobileEmulation = None,
      acceptInsecureCerts = false,
      proxy = None,
      pageLoadStrategy = PageLoadStrategy.Normal,
      enableDevTools = false
    )

  def chrome: BrowserProfile = apply(Browser.Chrome).withHeadless(true)

  def firefox: BrowserProfile = apply(Browser.Firefox).withHeadless(true)

  def edge: BrowserProfile = apply(Browser.Edge).withHeadless(true)

  def safari: BrowserProfile = apply(Browser.Safari)

  def remote(endpoint: URL): BrowserProfile = apply(Browser.Remote(endpoint)).withHeadless(true)

  def default: BrowserProfile = chrome
}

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
  final case class Embedded(port: Option[Int]) extends Server {
    def withPort(value: Option[Int]): Embedded = copy(port = value)
  }
  /** Points to a user-managed HTTP endpoint that already serves the compiled assets. */
  final case class External(baseUrl: String) extends Server
  case object Disabled extends Server

  object Embedded {
    def apply(): Embedded = new Embedded(None)
    def atPort(port: Int): Embedded = new Embedded(Some(port))
  }

  /** Default configuration: embedded server with random port */
  val default: Server = Embedded()
}

/**
 * Describes how Scala.js modules are resolved and served at runtime.
 *
 *  @param moduleKind        Mirrors the Scala.js linker output kind and controls script tags inside the Selenium runtime.
 *  @param moduleResolver    Import map resolver that rewrites specifiers relative to the active dev server.
 *  @param nodeModulesPaths  Ordered node_modules roots passed to the dev-server pool for embedded servers.
 *  @param serverConfig      Embedded/external/disabled server strategy negotiated during Selenium runtime start-up.
 */
final case class ModuleConfig(moduleKind: ModuleKind,
                             moduleResolver: ModuleResolver,
                             nodeModulesPaths: List[Path],
                             serverConfig: Server,
                             materializedFileDirectory: Option[Path]) {

  def withModuleKind(value: ModuleKind): ModuleConfig = copy(moduleKind = value)

  def withModuleResolver(value: ModuleResolver): ModuleConfig = copy(moduleResolver = value)

  def withNodeModulesPaths(paths: List[Path]): ModuleConfig = copy(nodeModulesPaths = paths)

  def withServerConfig(value: Server): ModuleConfig = copy(serverConfig = value)

  def withMaterializedFileDirectory(value: Option[Path]): ModuleConfig =
    copy(materializedFileDirectory = value)

  def withMaterializedFileDirectory(value: Path): ModuleConfig = withMaterializedFileDirectory(Option(value))

  def withMaterializedFileDirectory(value: File): ModuleConfig = withMaterializedFileDirectory(Option(value).map(_.toPath))

}

object ModuleConfig {
  def apply(moduleKind: ModuleKind): ModuleConfig =
    new ModuleConfig(moduleKind, ModuleResolver.empty, Nil, Server.default, None)

  def default: ModuleConfig = apply(ModuleKind.ESModule)

  def esModule: ModuleConfig = apply(ModuleKind.ESModule)

  def script: ModuleConfig = apply(ModuleKind.Script)
}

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
                               implicitWait: Option[Int],
                               moduleLoadWait: Int) {
  require(script > 0, s"Script timeout must be positive, got: $script")
  require(page > 0, s"Page timeout must be positive, got: $page")
  implicitWait.foreach { value =>
    require(value > 0, s"Implicit wait timeout must be positive, got: $value")
  }
  require(moduleLoadWait > 0, s"Module load timeout must be positive, got: $moduleLoadWait")

  def withScriptTimeout(value: Int): TimeoutConfig = copy(script = value)

  def withPageTimeout(value: Int): TimeoutConfig = copy(page = value)

  def withImplicitWait(value: Option[Int]): TimeoutConfig = copy(implicitWait = value)

  def withModuleLoadWait(value: Int): TimeoutConfig = copy(moduleLoadWait = value)
}

object TimeoutConfig {
  val DefaultModuleLoadWait: Int = 30

  def apply(script: Int, page: Int): TimeoutConfig =
    new TimeoutConfig(script, page, None, DefaultModuleLoadWait)

  def apply(script: Int, page: Int, implicitWait: Option[Int]): TimeoutConfig =
    new TimeoutConfig(script, page, implicitWait, DefaultModuleLoadWait)

  def defaults(): TimeoutConfig = apply(30, 30)

  def default: TimeoutConfig = defaults()
}

/** Groups module delivery, environment variables, and bootstrap tweaks. */
final case class RuntimeProfile(module: ModuleConfig,
                                environmentVariables: Map[String, String],
                                initScript: Option[String]) {

  def withModule(value: ModuleConfig): RuntimeProfile = copy(module = value)

  def configureModule(modifier: ModuleConfig => ModuleConfig): RuntimeProfile =
    copy(module = modifier(module))

  def withEnvironmentVariables(values: Map[String, String]): RuntimeProfile =
    copy(environmentVariables = values)

  def withInitScript(value: Option[String]): RuntimeProfile = copy(initScript = value)
}

object RuntimeProfile {
  def apply(module: ModuleConfig): RuntimeProfile =
    new RuntimeProfile(module, Map.empty, None)

  def default: RuntimeProfile = apply(ModuleConfig.default)
}

/** Execution-time controls for logging, timeouts, and lifecycle. */
final case class ExecutionProfile(timeouts: TimeoutConfig,
                                  moduleLoading: ModuleLoadStrategy,
                                  failOnJavaScriptErrors: Boolean,
                                  keepAlive: Boolean,
                                  httpLogLevel: JULLevel,
                                  seleniumLogLevel: JULLevel,
                                  minLogLevel: JSLevel) {

  def withTimeouts(value: TimeoutConfig): ExecutionProfile = copy(timeouts = value)

  def configureTimeouts(modifier: TimeoutConfig => TimeoutConfig): ExecutionProfile =
    copy(timeouts = modifier(timeouts))

  def withModuleLoading(value: ModuleLoadStrategy): ExecutionProfile = copy(moduleLoading = value)

  def withFailOnJavaScriptErrors(value: Boolean): ExecutionProfile = copy(failOnJavaScriptErrors = value)

  def withKeepAlive(value: Boolean): ExecutionProfile = copy(keepAlive = value)

  def withHttpLogLevel(value: JULLevel): ExecutionProfile = copy(httpLogLevel = value)

  def withSeleniumLogLevel(value: JULLevel): ExecutionProfile = copy(seleniumLogLevel = value)

  def withMinLogLevel(value: JSLevel): ExecutionProfile = copy(minLogLevel = value)
}

object ExecutionProfile {
  def apply(timeouts: TimeoutConfig): ExecutionProfile =
    new ExecutionProfile(
      timeouts = timeouts,
      moduleLoading = ModuleLoadStrategy.Auto,
      failOnJavaScriptErrors = true,
      keepAlive = false,
      httpLogLevel = JULLevel.WARNING,
      seleniumLogLevel = JULLevel.WARNING,
      minLogLevel = JSLevel.Info
    )

  def default: ExecutionProfile = apply(TimeoutConfig.default)
}

/** Aggregate Selenium configuration composed of browser, runtime, and execution profiles. */
final case class SeleniumConfig(browser: BrowserProfile,
                                runtime: RuntimeProfile,
                                execution: ExecutionProfile,
                                logger: JSLogger) {

  def withBrowser(value: BrowserProfile): SeleniumConfig = copy(browser = value)

  def configureBrowser(modifier: BrowserProfile => BrowserProfile): SeleniumConfig =
    copy(browser = modifier(browser))

  def withRuntime(value: RuntimeProfile): SeleniumConfig = copy(runtime = value)

  def configureRuntime(modifier: RuntimeProfile => RuntimeProfile): SeleniumConfig =
    copy(runtime = modifier(runtime))

  def withExecution(value: ExecutionProfile): SeleniumConfig = copy(execution = value)

  def configureExecution(modifier: ExecutionProfile => ExecutionProfile): SeleniumConfig =
    copy(execution = modifier(execution))

  def withLogger(value: JSLogger): SeleniumConfig = copy(logger = value)
}

object SeleniumConfig {
  def apply(browser: BrowserProfile, runtime: RuntimeProfile, execution: ExecutionProfile): SeleniumConfig =
    new SeleniumConfig(browser, runtime, execution, NoOpLogger)

  def default: SeleniumConfig = new SeleniumConfig(
    browser = BrowserProfile.default,
    runtime = RuntimeProfile.default,
    execution = ExecutionProfile.default,
    logger = NoOpLogger
  )
}
