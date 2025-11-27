package org.scalajs.jsenv.selenium.plugin

import java.util.logging.{Level as JULLevel}

import org.scalajs.sbtplugin.ScalaJSPlugin
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.*

import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.*
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.Selenium.*

import sbt.*
import sbt.Keys.*

import scala.annotation.tailrec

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
    seleniumModuleKind := Selenium.ModuleKind.ESModule,
    seleniumModuleLoadStrategy := Selenium.ModuleLoadStrategy.Auto,
    seleniumServer := Selenium.Server.Embedded(None),
    seleniumPageLoadStrategy := PageLoadStrategy.Normal,
    seleniumProxy := None,
    seleniumMobileEmulationPreset := None,
    seleniumEnableDevTools := false,
    seleniumFailOnJavaScriptErrors := true,
    seleniumWindowSize := None,
    seleniumTimeout := TimeoutConfig(
      script = 30,
      page = 30,
      implicitWait = None,
      moduleLoadWait = 30
    ),
    seleniumHttpLogLevel := sbt.util.Level.Warn,
    seleniumWebDriverLogLevel := sbt.util.Level.Warn,

    // Import map with automatic fallback to NodeModuleDiscovery
    seleniumImportMap := {
      val log = streams.value.log
      val projectBase = (ThisProject / baseDirectory).value
      val rootBase = (LocalRootProject / baseDirectory).value
      val nodeModules = collectNodeModules(projectBase, rootBase)

      // Default implementation: auto-discover from node_modules
      // Returns relative paths that will be resolved at runtime with correct server URL
      NodeModuleDiscovery.generateImportMap(nodeModules, log)
    }
  )

  private def configInputsTask(config: Configuration): Def.Initialize[Task[SeleniumJSEnvPluginInternal.ConfigInputs]] = Def.task {
    val projectBase = (ThisProject / baseDirectory).value
    val rootBase = (LocalRootProject / baseDirectory).value
    SeleniumJSEnvPluginInternal.ConfigInputs(
      browser = (config / seleniumBrowser).value,
      headless = (config / seleniumHeadless).value,
      driverProvider = (config / seleniumDriverProvider).value,
      moduleKind = (config / seleniumModuleKind).value,
      moduleLoadingStrategy = (config / seleniumModuleLoadStrategy).value,
      serverConfig = (config / seleniumServer).value,
      nodeModules = collectNodeModules(projectBase, rootBase),
      importMap = (config / seleniumImportMap).value,
      pageLoadStrategy = (config / seleniumPageLoadStrategy).value,
      proxy = (config / seleniumProxy).value,
      mobileEmulationPreset = (config / seleniumMobileEmulationPreset).value,
      enableDevTools = (config / seleniumEnableDevTools).value,
      failOnJavaScriptErrors = (config / seleniumFailOnJavaScriptErrors).value,
      windowSize = (config / seleniumWindowSize).value,
      timeoutConfig = (config / seleniumTimeout).value,
      httpLogLevel = toJulLevel((config / seleniumHttpLogLevel).value),
      seleniumLogLevel = toJulLevel((config / seleniumWebDriverLogLevel).value)
    )
  }

  private def toJulLevel(level: sbt.util.Level.Value): JULLevel = level match {
    case sbt.util.Level.Error => JULLevel.SEVERE
    case sbt.util.Level.Warn => JULLevel.WARNING
    case sbt.util.Level.Info => JULLevel.INFO
    case sbt.util.Level.Debug => JULLevel.FINE
  }

  private def collectNodeModules(projectDir: File, rootDir: File): List[File] = {
    val builder = List.newBuilder[File]
    val rootCanonical = rootDir.getCanonicalFile

    @tailrec
    def loop(current: File): Unit = {
      if (current != null) {
        val canonicalCurrent = current.getCanonicalFile
        val candidate = new File(canonicalCurrent, "node_modules")
        if (candidate.isDirectory) builder += candidate

        if (canonicalCurrent != rootCanonical) loop(canonicalCurrent.getParentFile)
      }
    }

    loop(projectDir.getCanonicalFile)
    builder.result()
  }

  def seleniumEnv(config: Configuration): Def.Initialize[Task[SeleniumJSEnv]] = Def.task {
    val log = (config / streams).value.log
    val inputs = configInputsTask(config).value
    val seleniumConfig = SeleniumJSEnvPluginInternal.buildConfig(inputs, log)
    new SeleniumJSEnv(seleniumConfig)
  }.tag(SeleniumJSEnvPluginInternal.SeleniumEnvTag)

  override def projectSettings: Seq[Setting[?]] =
    baseProjectSettings :+ (
      Test / jsEnv := seleniumEnv(Test).value
      )

}

