package org.scalajs.jsenv.selenium.plugin

import java.io.File
import java.util.logging.Level as JULLevel

import org.scalajs.jsenv.selenium.*

import sbt.Tags
import sbt.util.Logger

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
                                nodeModules: List[File],
                                importMap: Map[String, String],
                                pageLoadStrategy: PageLoadStrategy,
                                proxy: Option[ProxyConfig],
                                mobileEmulationPreset: Option[String],
                                enableDevTools: Boolean,
                                failOnJavaScriptErrors: Boolean,
                                windowSize: Option[(Int, Int)],
                                timeoutConfig: TimeoutConfig,
                                httpLogLevel: JULLevel,
                                seleniumLogLevel: JULLevel)

  /** Build a `SeleniumConfig` from the provided inputs. */
  def buildConfig(inputs: ConfigInputs, log: Logger): SeleniumConfig = {
    val enableDevTools: Boolean =
      if (inputs.enableDevTools && !supportsDevtools(inputs.browser)) {
        log.warn(s"DevTools not supported for browser ${inputs.browser}, ignoring seleniumEnableDevTools")
        false
      } else inputs.enableDevTools

    // Create SBT logger adapter for use by the core library
    val jsLogger = new SbtLoggerAdapter(log)

    SeleniumConfig(
      browser = BrowserConfig(
        browser = inputs.browser,
        headless = inputs.headless,
        driverProvider = inputs.driverProvider,
        windowSize = inputs.windowSize,
        enableDevTools = enableDevTools,
        pageLoadStrategy = inputs.pageLoadStrategy,
        proxy = inputs.proxy,
        mobileEmulation = inputs.mobileEmulationPreset.map(MobileDevice.Preset)
      ),
      moduleConfig = new ModuleConfig(
        moduleKind = inputs.moduleKind,
        moduleResolver = ModuleResolver(inputs.importMap),
        nodeModulesPaths = inputs.nodeModules.map(_.toPath),
        serverConfig = inputs.serverConfig
      ),
      timeoutConfig = inputs.timeoutConfig,
      enableDevTools = enableDevTools,
      failOnJavaScriptErrors = inputs.failOnJavaScriptErrors,
      httpLogLevel = inputs.httpLogLevel,
      seleniumLogLevel = inputs.seleniumLogLevel,
      moduleLoadingStrategy = inputs.moduleLoadingStrategy,
      logger = jsLogger
    )
  }

  private def supportsDevtools(browser: Browser): Boolean = browser match {
    case Browser.Chrome | Browser.Edge | _: Browser.Remote => true
    case _ => false
  }
}
