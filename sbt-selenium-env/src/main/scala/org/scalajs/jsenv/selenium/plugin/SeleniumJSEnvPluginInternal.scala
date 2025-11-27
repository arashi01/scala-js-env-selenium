package org.scalajs.jsenv.selenium.plugin

import java.io.File

import org.scalajs.jsenv.selenium.*

import sbt.Tags
import sbt.util.Logger

/** Internal helpers shared between the plugin implementation and scripted tests. */
object SeleniumJSEnvPluginInternal {

  /** Concurrency tag limiting Selenium task execution. */
  val SeleniumEnvTag: Tags.Tag = Tags.Tag("selenium-env")

  /** Auto-provisioned inputs derived from the sbt build structure. */
  final case class AutoInputs(nodeModules: List[File], importMap: Map[String, String])

  /** Merge the user-configured SeleniumConfig with sbt-provided knobs. */
  def materializeConfig(baseConfig: SeleniumConfig, auto: AutoInputs, log: Logger): SeleniumConfig = {
    val cfgWithLogger = baseConfig.withLogger(new SbtLoggerAdapter(log))

    val adjustedBrowser =
      if (cfgWithLogger.browser.enableDevTools && !supportsDevtools(cfgWithLogger.browser.browser)) {
        log.warn(s"DevTools not supported for browser ${cfgWithLogger.browser.browser}, disabling execution profile flag")
        cfgWithLogger.browser.withEnableDevTools(false)
      } else cfgWithLogger.browser

    val moduleConfig0 = cfgWithLogger.runtime.module
    val moduleWithNodeModules =
      if (moduleConfig0.nodeModulesPaths.nonEmpty) moduleConfig0
      else moduleConfig0.withNodeModulesPaths(auto.nodeModules.map(_.toPath))

    val moduleWithResolver =
      if (moduleWithNodeModules.moduleResolver.importMap.nonEmpty || auto.importMap.isEmpty) moduleWithNodeModules
      else moduleWithNodeModules.withModuleResolver(ModuleResolver(auto.importMap))

    cfgWithLogger
      .withBrowser(adjustedBrowser)
      .configureRuntime(_.withModule(moduleWithResolver))
  }

  private def supportsDevtools(browser: Browser): Boolean = browser match {
    case Browser.Chrome | Browser.Edge | _: Browser.Remote => true
    case _ => false
  }
}
