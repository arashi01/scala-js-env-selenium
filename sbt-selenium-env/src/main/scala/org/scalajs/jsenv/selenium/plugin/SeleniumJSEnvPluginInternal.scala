package org.scalajs.jsenv.selenium.plugin

import org.scalajs.jsenv.selenium.*
import sbt.Tags
import sbt.util.Logger

import java.io.File
import scala.concurrent.duration.FiniteDuration

/** Internal helpers shared between the plugin implementation and scripted tests. */
object SeleniumJSEnvPluginInternal {

  /** Concurrency tag limiting Selenium task execution. */
  val SeleniumEnvTag: Tags.Tag = Tags.Tag("selenium-env")

  /** Snapshot of all settings required to build a `SeleniumConfig`. */
  final case class ConfigInputs(browser: Browser,
                                headless: Boolean,
                                driverProvider: DriverProvider,
                                moduleKind: ModuleKind,
                                moduleLoadingStrategy: ModuleLoadStrategy,
                                serverConfig: Server,
                                nodeModules: Option[File],
                                importMap: Map[String, String],
                                pageLoadStrategy: PageLoadStrategy,
                                proxy: Option[ProxyConfig],
                                mobileEmulationPreset: Option[String],
                                enableDevTools: Boolean,
                                enableBiDi: Boolean,
                                forwardBrowserLogs: Boolean,
                                failOnBrowserErrors: Boolean,
                                logNetworkEvents: Boolean,
                                logNavigationEvents: Boolean,
                                logScriptEvents: Boolean,
                                captureScriptMessages: Boolean,
                                biDiPreloadScripts: Seq[String],
                                windowSize: Option[(Int, Int)],
                                scriptTimeout: FiniteDuration,
                                pageLoadTimeout: FiniteDuration,
                                implicitWait: Option[FiniteDuration])

  /** Build a `SeleniumConfig` from the provided inputs. */
  def buildConfig(inputs: ConfigInputs, log: Logger): SeleniumConfig = {
    val enableDevTools: Boolean =
      if (inputs.enableDevTools && !supportsDevtools(inputs.browser)) {
        log.warn(s"DevTools not supported for browser ${inputs.browser}, ignoring seleniumEnableDevTools")
        false
      } else inputs.enableDevTools

    val enableBiDi: Boolean =
      if (inputs.enableBiDi && !supportsBiDi(inputs.browser)) {
        log.warn(s"BiDi not supported for browser ${inputs.browser}, ignoring seleniumEnableBiDi")
        false
      } else inputs.enableBiDi

    val biDiConfig =
      if (enableBiDi) {
        BiDiConfig(
          forwardConsoleLogs = inputs.forwardBrowserLogs,
          failOnJavaScriptErrors = inputs.failOnBrowserErrors,
          logNetworkEvents = inputs.logNetworkEvents,
          logNavigationEvents = inputs.logNavigationEvents,
          logScriptEvents = inputs.logScriptEvents,
          captureScriptMessages = inputs.captureScriptMessages,
          preloadScripts = inputs.biDiPreloadScripts
        )
      } else {
        BiDiConfig.default
      }

    SeleniumConfig(
      browser = BrowserConfig(
        browser = inputs.browser,
        headless = inputs.headless,
        driverProvider = inputs.driverProvider,
        windowSize = inputs.windowSize,
        enableDevTools = enableDevTools,
        enableBiDi = enableBiDi,
        pageLoadStrategy = inputs.pageLoadStrategy,
        proxy = inputs.proxy,
        mobileEmulation = inputs.mobileEmulationPreset.map(MobileDevice.Preset)
      ),
      moduleConfig = new ModuleConfig(
        moduleKind = inputs.moduleKind,
        moduleResolver = ModuleResolver(inputs.importMap),
        nodeModulesPath = inputs.nodeModules.map(_.toPath),
        serverConfig = inputs.serverConfig
      ),
      timeoutConfig = TimeoutConfig(
        script = inputs.scriptTimeout,
        page = inputs.pageLoadTimeout,
        implicitWait = inputs.implicitWait
      ),
      enableDevTools = enableDevTools,
      enableBiDi = enableBiDi,
      biDiConfig = biDiConfig,
      moduleLoadingStrategy = inputs.moduleLoadingStrategy
    )
  }

  private def supportsDevtools(browser: Browser): Boolean = browser match {
    case Browser.Chrome | Browser.Edge | _: Browser.Remote => true
    case _ => false
  }

  private def supportsBiDi(browser: Browser): Boolean = browser match {
    case Browser.Firefox | Browser.Chrome | Browser.Edge | _: Browser.Remote => true
    case _ => false
  }
}
