package org.scalajs.jsenv.selenium.plugin

import java.nio.file.Files

import org.scalajs.sbtplugin.ScalaJSPlugin
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.*

import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.*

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
    seleniumConfig := Selenium.SeleniumConfig.default
  )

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
    val scopedStreams = (config / streams).value
    val log = scopedStreams.log
    val projectBase = (ThisProject / baseDirectory).value
    val rootBase = (LocalRootProject / baseDirectory).value
    val nodeModules = collectNodeModules(projectBase, rootBase)
    val importMap = NodeModuleDiscovery.generateImportMap(nodeModules, log)
    val autoInputs = SeleniumJSEnvPluginInternal.AutoInputs(nodeModules, importMap)
    val resolved = SeleniumJSEnvPluginInternal.materializeConfig((config / seleniumConfig).value, autoInputs, log)
    val materializerRoot = scopedStreams.cacheDirectory.toPath.resolve("selenium-materializer")
    Files.createDirectories(materializerRoot)
    val resolvedWithMaterializerDir =
      if (resolved.runtime.module.materializedFileDirectory.isDefined) resolved
      else resolved.configureRuntime(_.configureModule(_.withMaterializedFileDirectory(materializerRoot)))
    new SeleniumJSEnv(resolvedWithMaterializerDir)
  }.tag(SeleniumJSEnvPluginInternal.SeleniumEnvTag)

  override def projectSettings: Seq[Setting[?]] =
    baseProjectSettings :+ (
      Test / jsEnv := seleniumEnv(Test).value
      )

}

