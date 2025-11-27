package org.scalajs.jsenv.selenium

import java.util.logging.{Level as JULLevel, Logger as JULLogger}

import scala.collection.mutable.ArrayBuffer

import org.scalajs.logging.{Level as JSLevel, Logger as JSLogger}

import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class LoggingConfigTest {

  private val dependencyLoggers =
    Seq("io.undertow", "org.xnio", "org.jboss.threads", "org.openqa.selenium")

  private class CapturingLogger extends JSLogger {
    val messages: ArrayBuffer[(JSLevel, String)] = ArrayBuffer.empty
    val traces: ArrayBuffer[Throwable] = ArrayBuffer.empty

    override def log(level: JSLevel, message: => String): Unit =
      messages += ((level, message))

    override def trace(t: => Throwable): Unit = traces += t

    override def time(title: String, nanos: Long): Unit = ()
  }

  @After
  def resetHandlers(): Unit = {
    dependencyLoggers.foreach { name =>
      val jul = JULLogger.getLogger(name)
      jul.setUseParentHandlers(true)
      jul.setLevel(null)
      jul.getHandlers.foreach { handler =>
        jul.removeHandler(handler)
        handler.close()
      }
    }
  }

  @Test
  def httpLogsAreForwarded(): Unit = {
    val capture = new CapturingLogger
    LoggingConfig.configureDependencyLogging(capture, JULLevel.INFO, JULLevel.WARNING)

    val undertow = JULLogger.getLogger("io.undertow")
    undertow.info("server started")
    undertow.warning("be careful")

    assertEquals("Expected two forwarded messages", 2, capture.messages.size)
    assertEquals("First message should be info", JSLevel.Info, capture.messages.head._1)
    assertTrue("Message should include logger name", capture.messages.head._2.startsWith("[io.undertow]"))
    assertEquals("Second message should map to warn", JSLevel.Warn, capture.messages(1)._1)
  }

  @Test
  def seleniumLevelThresholdsAreRespected(): Unit = {
    val capture = new CapturingLogger
    LoggingConfig.configureDependencyLogging(capture, JULLevel.INFO, JULLevel.SEVERE)

    val selenium = JULLogger.getLogger("org.openqa.selenium")
    selenium.info("noise should be dropped")
    assertTrue("Info message should be filtered by JUL level", capture.messages.isEmpty)

    val boom = new RuntimeException("boom")
    selenium.log(JULLevel.SEVERE, "something broke", boom)
    assertEquals("Severe message should pass", 1, capture.messages.size)
    assertEquals("Should log as error", JSLevel.Error, capture.messages.head._1)
    assertEquals("Throwable should be recorded", 1, capture.traces.size)
  }

  @Test
  def reconfigurationDoesNotDuplicateHandlers(): Unit = {
    val capture = new CapturingLogger
    LoggingConfig.configureDependencyLogging(capture, JULLevel.INFO, JULLevel.INFO)
    LoggingConfig.configureDependencyLogging(capture, JULLevel.INFO, JULLevel.INFO)

    val undertow = JULLogger.getLogger("io.undertow")
    undertow.info("only once")

    assertEquals("Reconfiguration should not duplicate handlers", 1, capture.messages.size)
  }
}
