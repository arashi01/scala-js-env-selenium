version := "0.1.0-SNAPSHOT"

name := "sbt-selenium-http-env-test"

scalaVersion := "3.3.5"

// Enable JUnit, and SeleniumJSEnv plugins
enablePlugins(ScalaJSJUnitPlugin, SeleniumJSEnvPlugin)

// Scala.js dependencies
libraryDependencies ++= Seq(
  "org.scala-js" %%% "scalajs-dom" % "2.8.0",
  "com.github.sbt" % "junit-interface" % "0.13.3" % Test
)

seleniumBrowser := Selenium.Browser.Firefox

scalaJSLinkerConfig := scalaJSLinkerConfig.value.withModuleKind(ModuleKind.ESModule)

Test / seleniumModuleLoadStrategy := Selenium.ModuleLoadStrategy.WaitForLoad()

Test / seleniumServer := Selenium.Server.Embedded(Some(8080))
