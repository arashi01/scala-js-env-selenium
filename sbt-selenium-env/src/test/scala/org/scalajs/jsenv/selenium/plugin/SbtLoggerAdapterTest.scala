package org.scalajs.jsenv.selenium.plugin

import scala.collection.mutable.ArrayBuffer

import org.scalajs.logging.Level as JSLevel

import org.junit.Assert.*
import org.junit.Test
import sbt.util.Level as SbtLevel

class SbtLoggerAdapterTest {

  // Mock SBT logger for testing
  private class MockSbtLogger extends sbt.util.Logger {
    val errors: ArrayBuffer[String] = ArrayBuffer.empty
    val warnings: ArrayBuffer[String] = ArrayBuffer.empty
    val infos: ArrayBuffer[String] = ArrayBuffer.empty
    val debugs: ArrayBuffer[String] = ArrayBuffer.empty
    
    override def trace(t: => Throwable): Unit = {}
    override def success(message: => String): Unit = {}
    override def log(level: SbtLevel.Value, message: => String): Unit = level match {
      case SbtLevel.Error => errors += message
      case SbtLevel.Warn => warnings += message
      case SbtLevel.Info => infos += message
      case SbtLevel.Debug => debugs += message
    }
    
    def clear(): Unit = {
      errors.clear()
      warnings.clear()
      infos.clear()
      debugs.clear()
    }
  }

  @Test
  def testSbtLoggerAdapter_ErrorMessage(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.error("error message")

    assertEquals("Should capture error message", 1, mockSbt.errors.size)
    assertEquals("error message", mockSbt.errors.head)
  }

  @Test
  def testSbtLoggerAdapter_WarnMessage(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.warn("warn message")

    assertEquals("Should capture warn message", 1, mockSbt.warnings.size)
    assertEquals("warn message", mockSbt.warnings.head)
  }

  @Test
  def testSbtLoggerAdapter_InfoMessage(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.info("info message")

    assertEquals("Should capture info message", 1, mockSbt.infos.size)
    assertEquals("info message", mockSbt.infos.head)
  }

  @Test
  def testSbtLoggerAdapter_DebugMessage(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.debug("debug message")

    assertEquals("Should capture debug message", 1, mockSbt.debugs.size)
    assertEquals("debug message", mockSbt.debugs.head)
  }

  @Test
  def testSbtLoggerAdapter_LogWithErrorLevel(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.log(JSLevel.Error, "error via log")

    assertEquals("Should route to error", 1, mockSbt.errors.size)
    assertEquals("error via log", mockSbt.errors.head)
  }

  @Test
  def testSbtLoggerAdapter_LogWithWarnLevel(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.log(JSLevel.Warn, "warn via log")

    assertEquals("Should route to warn", 1, mockSbt.warnings.size)
    assertEquals("warn via log", mockSbt.warnings.head)
  }

  @Test
  def testSbtLoggerAdapter_LogWithInfoLevel(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.log(JSLevel.Info, "info via log")

    assertEquals("Should route to info", 1, mockSbt.infos.size)
    assertEquals("info via log", mockSbt.infos.head)
  }

  @Test
  def testSbtLoggerAdapter_LogWithDebugLevel(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.log(JSLevel.Debug, "debug via log")

    assertEquals("Should route to debug", 1, mockSbt.debugs.size)
    assertEquals("debug via log", mockSbt.debugs.head)
  }

  @Test
  def testSbtLoggerAdapter_TraceException(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    val exception = new RuntimeException("test exception")
    adapter.trace(exception)

    // Trace should be logged as debug messages
    assertTrue("Should log trace messages to debug", mockSbt.debugs.nonEmpty)
    assertTrue("Should include exception message", 
      mockSbt.debugs.exists(_.contains("test exception")))
  }

  @Test
  def testSbtLoggerAdapter_LazyEvaluation(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    var evaluated = false
    adapter.debug {
      evaluated = true
      "debug message"
    }

    assertTrue("Message should be evaluated when logged", evaluated)
    assertEquals(1, mockSbt.debugs.size)
  }

  @Test
  def testSbtLoggerAdapter_CompanionApply(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = SbtLoggerAdapter(mockSbt)

    assertTrue("apply() should create SbtLoggerAdapter", 
      adapter.isInstanceOf[SbtLoggerAdapter])
    
    adapter.info("test message")
    assertEquals(1, mockSbt.infos.size)
  }

  @Test
  def testToJSLevel_Error(): Unit = {
    val result = SbtLoggerAdapter.toJSLevel(SbtLevel.Error)
    assertEquals("SBT Error should map to JS Error", JSLevel.Error, result)
  }

  @Test
  def testToJSLevel_Warn(): Unit = {
    val result = SbtLoggerAdapter.toJSLevel(SbtLevel.Warn)
    assertEquals("SBT Warn should map to JS Warn", JSLevel.Warn, result)
  }

  @Test
  def testToJSLevel_Info(): Unit = {
    val result = SbtLoggerAdapter.toJSLevel(SbtLevel.Info)
    assertEquals("SBT Info should map to JS Info", JSLevel.Info, result)
  }

  @Test
  def testToJSLevel_Debug(): Unit = {
    val result = SbtLoggerAdapter.toJSLevel(SbtLevel.Debug)
    assertEquals("SBT Debug should map to JS Debug", JSLevel.Debug, result)
  }

  @Test
  def testToSbtLevel_Error(): Unit = {
    val result = SbtLoggerAdapter.toSbtLevel(JSLevel.Error)
    assertEquals("JS Error should map to SBT Error", SbtLevel.Error, result)
  }

  @Test
  def testToSbtLevel_Warn(): Unit = {
    val result = SbtLoggerAdapter.toSbtLevel(JSLevel.Warn)
    assertEquals("JS Warn should map to SBT Warn", SbtLevel.Warn, result)
  }

  @Test
  def testToSbtLevel_Info(): Unit = {
    val result = SbtLoggerAdapter.toSbtLevel(JSLevel.Info)
    assertEquals("JS Info should map to SBT Info", SbtLevel.Info, result)
  }

  @Test
  def testToSbtLevel_Debug(): Unit = {
    val result = SbtLoggerAdapter.toSbtLevel(JSLevel.Debug)
    assertEquals("JS Debug should map to SBT Debug", SbtLevel.Debug, result)
  }

  @Test
  def testBidirectionalLevelConversion_RoundTrip(): Unit = {
    // Test that converting back and forth maintains identity
    val jsLevels = Seq(JSLevel.Error, JSLevel.Warn, JSLevel.Info, JSLevel.Debug)
    
    for (jsLevel <- jsLevels) {
      val sbtLevel = SbtLoggerAdapter.toSbtLevel(jsLevel)
      val backToJs = SbtLoggerAdapter.toJSLevel(sbtLevel)
      assertEquals(s"Round trip conversion should maintain identity for $jsLevel", 
        jsLevel, backToJs)
    }
  }

  @Test
  def testAllJSLevelsHaveSbtMapping(): Unit = {
    // Ensure all JS levels can be converted to SBT levels without exceptions
    val jsLevels = Seq(JSLevel.Error, JSLevel.Warn, JSLevel.Info, JSLevel.Debug)
    
    for (level <- jsLevels) {
      try {
        SbtLoggerAdapter.toSbtLevel(level)
        // Success - no assertion needed
      } catch {
        case e: Exception =>
          fail(s"Conversion should not throw exception for $level: ${e.getMessage}")
      }
    }
  }

  @Test
  def testAllSbtLevelsHaveJSMapping(): Unit = {
    // Ensure all SBT levels can be converted to JS levels without exceptions
    val sbtLevels = Seq(SbtLevel.Error, SbtLevel.Warn, SbtLevel.Info, SbtLevel.Debug)
    
    for (level <- sbtLevels) {
      try {
        SbtLoggerAdapter.toJSLevel(level)
        // Success - no assertion needed
      } catch {
        case e: Exception =>
          fail(s"Conversion should not throw exception for $level: ${e.getMessage}")
      }
    }
  }

  @Test
  def testMultipleMessagesAtDifferentLevels(): Unit = {
    val mockSbt = new MockSbtLogger
    val adapter = new SbtLoggerAdapter(mockSbt)

    adapter.error("error 1")
    adapter.warn("warn 1")
    adapter.info("info 1")
    adapter.debug("debug 1")
    adapter.error("error 2")
    adapter.warn("warn 2")

    assertEquals("Should capture 2 errors", 2, mockSbt.errors.size)
    assertEquals("Should capture 2 warnings", 2, mockSbt.warnings.size)
    assertEquals("Should capture 1 info", 1, mockSbt.infos.size)
    assertEquals("Should capture 1 debug", 1, mockSbt.debugs.size)
  }
}
