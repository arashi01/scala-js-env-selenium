version := "0.1.0-SNAPSHOT"

name := "sbt-selenium-env-test"

scalaVersion := "2.13.16"

// Enable JUnit, and SeleniumJSEnv plugins
enablePlugins(ScalaJSJUnitPlugin, SeleniumJSEnvPlugin)

// Scala.js dependencies
libraryDependencies ++= Seq(
  "org.scala-js" %%% "scalajs-dom" % "2.8.0",
  "com.github.sbt" % "junit-interface" % "0.13.3" % Test
)

seleniumBrowser := Selenium.Browser.Firefox
