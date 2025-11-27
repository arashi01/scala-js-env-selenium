// Module Resolution Integration Test
// Consolidates: es-module-imports, jscom-roundtrip, multi-project-node-modules
// Tests: ES module imports with package.json, JSCom roundtrip, automatic multi-level node_modules resolution

import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPlugin
import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.Selenium
import org.scalajs.sbtplugin.ScalaJSPlugin
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport._
import org.scalajs.linker.interface.ModuleKind
import org.scalajs.jsenv.{Input, RunConfig}
import org.scalajs.jsenv.selenium.SeleniumConfig

import scala.sys.process.Process
import scala.concurrent.Await
import scala.concurrent.duration.Duration

ThisBuild / scalaVersion := "2.13.16"
ThisBuild / version := "0.1.0-SNAPSHOT"

val npmInstall = taskKey[Unit]("Install npm dependencies")
val verifyModuleResolution = taskKey[Unit]("Verify automatic node_modules resolution")
val runSeleniumMain = taskKey[Unit]("Execute the Scala.js main via Selenium jsEnv")
val seleniumJSEnvConfig = taskKey[SeleniumConfig]("Expose the Selenium config produced by the plugin")

lazy val exposeSeleniumConfigSettings = Seq(
  seleniumJSEnvConfig := {
    (Test / jsEnv).value match {
      case env: org.scalajs.jsenv.selenium.SeleniumJSEnv => env.config
      case other => sys.error(s"Expected SeleniumJSEnv, but got $other")
    }
  }
)

lazy val commonSettings = Seq(
  libraryDependencies += "com.github.sbt" % "junit-interface" % "0.13.3" % Test,
  scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.ESModule)),
  seleniumBrowser := Selenium.Browser.Chrome,
  seleniumHeadless := true,
  seleniumModuleKind := Selenium.ModuleKind.ESModule
  // NOTE: seleniumNodeModules is NOT set - testing AUTOMATIC resolution!
) ++ exposeSeleniumConfigSettings

// Root project aggregates all subprojects
lazy val root = (project in file("."))
  .aggregate(esModules, jscom, multiLevelA, multiLevelB)
  .settings(
    npmInstall / aggregate := false,
    verifyModuleResolution / aggregate := false,
    runSeleniumMain / aggregate := false,
    // Root has its own package.json for fallback testing
    npmInstall := {
      val log = streams.value.log
      log.info("Running npm install for root project...")
      val exit = Process("npm install", baseDirectory.value).!
      if (exit != 0) sys.error("npm install failed for root project")
      log.info("✓ npm install completed for root project")
    },
    verifyModuleResolution := {
      val log = streams.value.log
      val dir = baseDirectory.value / "node_modules"
      if (!dir.exists()) sys.error(s"Root node_modules directory missing: $dir")
      log.info("✓ Root node_modules verified")
    },
    runSeleniumMain := {
      (esModules / runSeleniumMain).value
      (jscom / runSeleniumMain).value
      (multiLevelA / runSeleniumMain).value
      (multiLevelB / runSeleniumMain).value
    }
  )
  .disablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)

// ES Modules subproject: Tests ES module imports with local package.json
lazy val esModules = (project in file("es-modules"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(commonSettings)
  .settings(
    name := "es-modules-test",
    npmInstall := {
      val log = streams.value.log
      log.info("Running npm install for es-modules...")
      val exit = Process("npm install", baseDirectory.value).!
      if (exit != 0) sys.error("npm install failed for es-modules")
      log.info("✓ npm install completed for es-modules")
    },
    verifyModuleResolution := {
      val log = streams.value.log
      val config = seleniumJSEnvConfig.value
      val projectModules = (baseDirectory.value / "node_modules").toPath.toAbsolutePath
      val rootModules = ((ThisBuild / baseDirectory).value / "node_modules").toPath.toAbsolutePath
      val expected = List(projectModules, rootModules)
      val actual = config.moduleConfig.nodeModulesPaths.map(_.toAbsolutePath)

      assert(actual == expected,
        s"Expected node_modules search order ${expected.mkString(" -> ")} but found ${actual.mkString(" -> ")}")
      expected.foreach { path =>
        if (!path.toFile.exists())
          sys.error(s"Missing node_modules directory: $path")
      }

      log.info(s"✓ ES modules verified automatic resolution order: ${actual.mkString(" -> ")}")
    },
    runSeleniumMain := {
      val log = streams.value.log
      val env = (Test / jsEnv).value
      val output = (Compile / fastOptJS).value
      val inputs = Seq(Input.ESModule(output.data.toPath))
      val run = env.start(inputs, RunConfig().withInheritOut(true).withInheritErr(true))
      try {
        Await.result(run.future, Duration.Inf)
        log.info("✓ ES modules executed successfully")
      } finally run.close()
    }
  )

// JSCom subproject: Tests JSCom roundtrip communication
lazy val jscom = (project in file("jscom"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(
    libraryDependencies += "com.github.sbt" % "junit-interface" % "0.13.3" % Test,
    name := "jscom-test",
    scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.NoModule) },
    seleniumBrowser := Selenium.Browser.Chrome,
    seleniumHeadless := true,
    seleniumModuleKind := Selenium.ModuleKind.Script,
    seleniumServer :=  Selenium.Server.Disabled // JSCom doesn't need dev server
  )
  .settings(exposeSeleniumConfigSettings)
  .settings(
    verifyModuleResolution := {
      val log = streams.value.log
      val config = seleniumJSEnvConfig.value
      assert(config.moduleConfig.serverConfig == org.scalajs.jsenv.selenium.Server.Disabled,
        "JSCom should use Server.Disabled")
      log.info("✓ JSCom config verified (no dev server)")
    },
    runSeleniumMain := {
      val log = streams.value.log
      val env = (Test / jsEnv).value
      val output = (Compile / fastOptJS).value
      val inputs = Seq(Input.Script(output.data.toPath))
      val run = env.start(inputs, RunConfig().withInheritOut(true).withInheritErr(true))
      try {
        Await.result(run.future, Duration.Inf)
        log.info("✓ JSCom roundtrip executed successfully")
      } finally run.close()
    }
  )

// Multi-level Project A: Has its own package.json - should find local node_modules
lazy val multiLevelA = (project in file("multi-level/project-a"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(commonSettings)
  .settings(
    name := "multi-level-a",
    npmInstall := {
      val log = streams.value.log
      (LocalRootProject / npmInstall).value
      log.info("Running npm install for project-a...")
      val exit = Process("npm install", baseDirectory.value).!
      if (exit != 0) sys.error("npm install failed for project-a")
      log.info("✓ npm install completed for project-a")
    },
    verifyModuleResolution := {
      val log = streams.value.log
      (LocalRootProject / npmInstall).value
      val config = seleniumJSEnvConfig.value
      val projectModules = (baseDirectory.value / "node_modules").toPath.toAbsolutePath
      val rootModules = ((ThisBuild / baseDirectory).value / "node_modules").toPath.toAbsolutePath
      val expected = List(projectModules, rootModules)
      val actual = config.moduleConfig.nodeModulesPaths.map(_.toAbsolutePath)

      assert(actual == expected,
        s"Expected node_modules search order ${expected.mkString(" -> ")} but found ${actual.mkString(" -> ")}")
      expected.foreach { path =>
        if (!path.toFile.exists())
          sys.error(s"Missing node_modules directory: $path")
      }

      log.info(s"✓ Project A verified ordered resolution to LOCAL then ROOT: ${actual.mkString(" -> ")}")
    },
    runSeleniumMain := {
      val log = streams.value.log
      val env = (Test / jsEnv).value
      val output = (Compile / fastOptJS).value
      val inputs = Seq(Input.ESModule(output.data.toPath))
      val run = env.start(inputs, RunConfig().withInheritOut(true).withInheritErr(true))
      try {
        Await.result(run.future, Duration.Inf)
        log.info("✓ Project A executed successfully with local node_modules")
      } finally run.close()
    }
  )

// Multi-level Project B: NO package.json - should FALLBACK to root node_modules
lazy val multiLevelB = (project in file("multi-level/project-b"))
  .enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)
  .settings(commonSettings)
  .settings(
    name := "multi-level-b",
    // NO npmInstall task - this project has NO package.json!
    verifyModuleResolution := {
      val log = streams.value.log
      (LocalRootProject / npmInstall).value
      val config = seleniumJSEnvConfig.value
      val rootDir = (ThisBuild / baseDirectory).value
      val expected = List((rootDir / "node_modules").toPath.toAbsolutePath)
      val actual = config.moduleConfig.nodeModulesPaths.map(_.toAbsolutePath)

      assert(actual == expected,
        s"Expected fallback search order ${expected.mkString(" -> ")} but found ${actual.mkString(" -> ")}")
      expected.foreach { path =>
        if (!path.toFile.exists())
          sys.error(s"Missing node_modules directory: $path")
      }

      log.info(s"✓ Project B verified fallback resolution list: ${actual.mkString(" -> ")}")
    },
    runSeleniumMain := {
      val log = streams.value.log
      val env = (Test / jsEnv).value
      val output = (Compile / fastOptJS).value
      val inputs = Seq(Input.ESModule(output.data.toPath))
      val run = env.start(inputs, RunConfig().withInheritOut(true).withInheritErr(true))
      try {
        Await.result(run.future, Duration.Inf)
        log.info("✓ Project B executed successfully with fallback root node_modules")
      } finally run.close()
    }
  )
