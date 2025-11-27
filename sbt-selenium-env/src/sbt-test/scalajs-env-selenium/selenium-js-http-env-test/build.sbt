version := "0.1.0-SNAPSHOT"

name := "sbt-selenium-http-env-test"

scalaVersion := sys.env.getOrElse("TEST_SCALA_VERSION", "3.3.6")

// Enable JUnit, and SeleniumJSEnv plugins
enablePlugins(ScalaJSJUnitPlugin, SeleniumJSEnvPlugin)

import org.scalajs.jsenv.selenium.plugin.SeleniumJSEnvPluginImports.Selenium
import org.scalajs.linker.interface.ModuleKind

// Scala.js dependencies
libraryDependencies ++= Seq(
  "org.scala-js" %%% "scalajs-dom" % "2.8.1",
  "com.github.sbt" % "junit-interface" % "0.13.3" % Test
)

scalaJSLinkerConfig := scalaJSLinkerConfig.value.withModuleKind(ModuleKind.ESModule)

Test / seleniumConfig := {
  val desiredBrowser = sys.env.getOrElse("SJS_TEST_BROWSER", "firefox").trim.toLowerCase match {
    case "chrome" => Selenium.Browser.Chrome
    case "edge" => Selenium.Browser.Edge
    case "safari" => Selenium.Browser.Safari
    case _ => Selenium.Browser.Firefox
  }

  Selenium.SeleniumConfig.default
    .configureBrowser(_.withBrowser(desiredBrowser))
    .configureRuntime(_.configureModule(_.withServerConfig(Selenium.Server.Embedded(Some(8080)))))
    .configureExecution(_.withModuleLoading(Selenium.ModuleLoadStrategy.WaitForLoad))
}
