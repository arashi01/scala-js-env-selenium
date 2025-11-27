package org.scalajs.jsenv.selenium.plugin

import org.scalajs.jsenv.selenium

import sbt.settingKey

/** Auto-import surface for the Selenium JSEnv plugin. */
object SeleniumJSEnvPluginImports {

  /** Namespace of Selenium config types exposed to build.sbt files. */
  object Selenium {
    type Browser = selenium.Browser
    val Browser: selenium.Browser.type = selenium.Browser

    type BrowserProfile = selenium.BrowserProfile
    val BrowserProfile: selenium.BrowserProfile.type = selenium.BrowserProfile

    type BrowserCapabilities = selenium.BrowserCapabilities
    val BrowserCapabilities: selenium.BrowserCapabilities.type = selenium.BrowserCapabilities

    type RuntimeProfile = selenium.RuntimeProfile
    val RuntimeProfile: selenium.RuntimeProfile.type = selenium.RuntimeProfile

    type ExecutionProfile = selenium.ExecutionProfile
    val ExecutionProfile: selenium.ExecutionProfile.type = selenium.ExecutionProfile

    type ModuleConfig = selenium.ModuleConfig
    val ModuleConfig: selenium.ModuleConfig.type = selenium.ModuleConfig

    type ModuleKind = selenium.ModuleKind
    val ModuleKind: selenium.ModuleKind.type = selenium.ModuleKind

    type ModuleLoadStrategy = selenium.ModuleLoadStrategy
    val ModuleLoadStrategy: selenium.ModuleLoadStrategy.type = selenium.ModuleLoadStrategy

    type ModuleResolver = selenium.ModuleResolver
    val ModuleResolver: selenium.ModuleResolver.type = selenium.ModuleResolver

    type TimeoutConfig = selenium.TimeoutConfig
    val TimeoutConfig: selenium.TimeoutConfig.type = selenium.TimeoutConfig

    type DriverProvider = selenium.DriverProvider
    val DriverProvider: selenium.DriverProvider.type = selenium.DriverProvider

    type Server = selenium.Server
    val Server: selenium.Server.type = selenium.Server

    type ProxyConfig = selenium.ProxyConfig
    val ProxyConfig: selenium.ProxyConfig.type = selenium.ProxyConfig

    type MobileDevice = selenium.MobileDevice
    val MobileDevice: selenium.MobileDevice.type = selenium.MobileDevice

    type PageLoadStrategy = selenium.PageLoadStrategy
    val PageLoadStrategy: selenium.PageLoadStrategy.type = selenium.PageLoadStrategy

    type SeleniumConfig = selenium.SeleniumConfig
    val SeleniumConfig: selenium.SeleniumConfig.type = selenium.SeleniumConfig
  }

  type SeleniumJSEnv = selenium.SeleniumJSEnv

  /** Builder-style configuration applied per sbt configuration (Test, Compile, etc.). */
  val seleniumConfig = settingKey[selenium.SeleniumConfig](
    "Complete Selenium configuration. Start from SeleniumConfig.default and mutate via configureBrowser / configureRuntime / configureExecution."
  )
}