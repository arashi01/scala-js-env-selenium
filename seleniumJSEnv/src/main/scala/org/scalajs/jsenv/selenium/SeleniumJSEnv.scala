package org.scalajs.jsenv.selenium

import org.scalajs.jsenv._

final class SeleniumJSEnv(val config: SeleniumConfig) extends JSEnv with AutoCloseable {
  val name: String = s"SeleniumJSEnv(${config.browser.browser.name})"

  def start(input: Seq[Input], runConfig: RunConfig): JSRun =
    SeleniumRun.start(config, input, runConfig)

  def startWithCom(input: Seq[Input], runConfig: RunConfig, onMessage: String => Unit): JSComRun =
    SeleniumRun.startWithCom(config, input, runConfig, onMessage)

  def close(): Unit = {
    // closes any active runs
    SeleniumRun.Registry.cleanupAll()
  }
}

object SeleniumJSEnv {
  def apply(config: SeleniumConfig): SeleniumJSEnv =
    new SeleniumJSEnv(config)
}