package org.scalajs.jsenv.selenium.plugin

import org.scalajs.jsenv.selenium.{ModuleKind as SeleniumModuleKind, SeleniumJSEnv as CoreSeleniumJSEnv}
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.*
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.Selenium.*
import org.scalajs.sbtplugin.ScalaJSPlugin
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.*
import sbt.*
import sbt.Keys.*

import scala.concurrent.duration.*

/** sbt plugin for the Selenium-based Scala.js environment. */
object SeleniumJSEnvPlugin extends AutoPlugin {
  override def requires: Plugins = ScalaJSPlugin
  override def trigger: PluginTrigger = noTrigger
  val autoImport: SeleniumJSEnvPluginImports.type = SeleniumJSEnvPluginImports

  override def globalSettings: Seq[Setting[?]] = Seq(
    // Concurrency control - only one Selenium environment per project at a time
    concurrentRestrictions += Tags.limit(SeleniumJSEnvPluginInternal.SeleniumEnvTag, 1)
  )

  private val baseProjectSettings: Seq[Setting[?]] = Seq(
    // Default settings
    seleniumBrowser := Browser.Chrome,
    seleniumHeadless := true,
    seleniumDriverProvider := Selenium.DriverProvider.SeleniumManager,
    seleniumModuleKind := SeleniumModuleKind.ESModule,
    seleniumModuleLoadStrategy := Selenium.ModuleLoadStrategy.Auto,
    seleniumServer := Selenium.Server.Embedded(None),

    seleniumNodeModules := findNodeModulesInParents((ThisProject / baseDirectory).value, (LocalRootProject / baseDirectory).value).find(_.exists),
    seleniumPageLoadStrategy := PageLoadStrategy.Normal,
    seleniumProxy := None,
    seleniumMobileEmulationPreset := None,
    seleniumEnableDevTools := false,
    seleniumEnableBiDi := false,
    seleniumForwardBrowserLogs := true,
    seleniumFailOnBrowserErrors := false,
    seleniumLogNetworkEvents := false,
    seleniumLogNavigationEvents := false,
    seleniumLogScriptEvents := false,
    seleniumCaptureScriptMessages := false,
    seleniumBiDiPreloadScripts := Seq.empty,
    seleniumWindowSize := None,
    seleniumScriptTimeout := 30.seconds,
    seleniumPageLoadTimeout := 30.seconds,
    seleniumImplicitWait := None,

    // Import map with automatic fallback to NodeModuleDiscovery
    seleniumImportMap := {
      val log = streams.value.log
      val nodeModules = seleniumNodeModules.value

      // Default implementation: auto-discover from node_modules
      // Returns relative paths that will be resolved at runtime with correct server URL
      NodeModuleDiscovery.generateImportMap(nodeModules, log)
    }
  )

  private def configInputsTask(config: Configuration): Def.Initialize[Task[SeleniumJSEnvPluginInternal.ConfigInputs]] = Def.task {
    SeleniumJSEnvPluginInternal.ConfigInputs(
      browser = (config / seleniumBrowser).value,
      headless = (config / seleniumHeadless).value,
      driverProvider = (config / seleniumDriverProvider).value,
      moduleKind = (config / seleniumModuleKind).value,
      moduleLoadingStrategy = (config / seleniumModuleLoadStrategy).value,
      serverConfig = (config / seleniumServer).value,
      nodeModules = (config / seleniumNodeModules).value,
      importMap = (config / seleniumImportMap).value,
      pageLoadStrategy = (config / seleniumPageLoadStrategy).value,
      proxy = (config / seleniumProxy).value,
      mobileEmulationPreset = (config / seleniumMobileEmulationPreset).value,
      enableDevTools = (config / seleniumEnableDevTools).value,
      enableBiDi = (config / seleniumEnableBiDi).value,
      forwardBrowserLogs = (config / seleniumForwardBrowserLogs).value,
      failOnBrowserErrors = (config / seleniumFailOnBrowserErrors).value,
      logNetworkEvents = (config / seleniumLogNetworkEvents).value,
      logNavigationEvents = (config / seleniumLogNavigationEvents).value,
      logScriptEvents = (config / seleniumLogScriptEvents).value,
      captureScriptMessages = (config / seleniumCaptureScriptMessages).value,
      biDiPreloadScripts = (config / seleniumBiDiPreloadScripts).value,
      windowSize = (config / seleniumWindowSize).value,
      scriptTimeout = (config / seleniumScriptTimeout).value,
      pageLoadTimeout = (config / seleniumPageLoadTimeout).value,
      implicitWait = (config / seleniumImplicitWait).value
    )
  }

  private def findNodeModulesInParents(currentDir: File, rootDir: File): Stream[File] = {
    def traverse(dir: File): Stream[File] =
      Option(dir).filter(_ != rootDir.getParentFile) match {
        case Some(d) => (d / "node_modules") #:: traverse(d.getParentFile)
        case None => Stream.empty
      }
    traverse(currentDir)
  }

  def seleniumEnv(config: Configuration): Def.Initialize[Task[CoreSeleniumJSEnv]] = Def.task {
    val log = (config / streams).value.log
    val inputs = configInputsTask(config).value
    val seleniumConfig = SeleniumJSEnvPluginInternal.buildConfig(inputs, log)
    new CoreSeleniumJSEnv(seleniumConfig)
  }.tag(SeleniumJSEnvPluginInternal.SeleniumEnvTag)

  override def projectSettings: Seq[Setting[?]] =
    baseProjectSettings :+ (
      Test / jsEnv := seleniumEnv(Test).value
      )

}

