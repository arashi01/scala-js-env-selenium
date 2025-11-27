enablePlugins(ScalaJSPlugin, SeleniumJSEnvPlugin)

name := "firefox-config-test"
version := "0.1.0-SNAPSHOT"
scalaVersion := "2.13.16"

val seleniumJSEnvConfig = taskKey[SeleniumConfig]("Scripted helper that materializes the Selenium configuration")
seleniumJSEnvConfig := {
  (Test / jsEnv).value match {
    case env: org.scalajs.jsenv.selenium.SeleniumJSEnv => env.config
    case other => sys.error(s"Unexpected jsEnv: $other")
  }
}

Test / seleniumConfig := {
  Selenium.SeleniumConfig.default
    .configureBrowser(_.withBrowser(Selenium.Browser.Firefox).withHeadless(false))
    .configureRuntime(_.configureModule(_.withModuleKind(Selenium.ModuleKind.Script)))
}

// Custom task to verify Firefox configuration
val verifyFirefoxConfig = taskKey[Unit]("Verify Firefox configuration")
verifyFirefoxConfig := {
  val config = seleniumJSEnvConfig.value
  val log = streams.value.log
  
  // Verify Firefox browser configuration
  assert(config.browser.browser == Selenium.Browser.Firefox, 
    s"Expected Firefox browser, got ${config.browser.browser}")
  assert(config.browser.headless == false, 
    s"Expected headless=false, got ${config.browser.headless}")
  
  // Verify module configuration
  assert(config.runtime.module.moduleKind == Selenium.ModuleKind.Script,
    s"Expected Script, got ${config.runtime.module.moduleKind}")
    
    
  log.info("✓ Firefox configuration verification passed")
}
