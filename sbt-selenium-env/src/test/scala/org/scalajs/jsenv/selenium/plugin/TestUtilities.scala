package org.scalajs.jsenv.selenium.plugin

import scala.collection.mutable

import sbt.util.Logger

object TestUtilities {

  // Simple logger that captures output for testing
  class TestLogger extends Logger {
    val messages: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
    def trace(t: => Throwable): Unit = ()
    def success(message: => String): Unit = messages += s"SUCCESS: $message"
    def log(level: sbt.util.Level.Value, message: => String): Unit = {
      val msg = s"${level.toString}: $message"
      messages += msg
    }
  }

}
