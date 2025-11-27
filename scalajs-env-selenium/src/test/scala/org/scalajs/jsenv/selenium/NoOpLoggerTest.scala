package org.scalajs.jsenv.selenium

import org.scalajs.logging.Level as JSLevel

import org.junit.Assert.*
import org.junit.Test

class NoOpLoggerTest {

  @Test
  def testNoOpLogger_LogDoesNotThrow(): Unit = {
    // Verify that log() calls are silently discarded without errors
    try {
      NoOpLogger.log(JSLevel.Error, "error message")
      NoOpLogger.log(JSLevel.Warn, "warn message")
      NoOpLogger.log(JSLevel.Info, "info message")
      NoOpLogger.log(JSLevel.Debug, "debug message")
      // Success - no exceptions thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger.log() should not throw exceptions: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_ErrorDoesNotThrow(): Unit = {
    try {
      NoOpLogger.error("error message")
      // Success - no exception thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger.error() should not throw exceptions: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_WarnDoesNotThrow(): Unit = {
    try {
      NoOpLogger.warn("warn message")
      // Success - no exception thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger.warn() should not throw exceptions: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_InfoDoesNotThrow(): Unit = {
    try {
      NoOpLogger.info("info message")
      // Success - no exception thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger.info() should not throw exceptions: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_DebugDoesNotThrow(): Unit = {
    try {
      NoOpLogger.debug("debug message")
      // Success - no exception thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger.debug() should not throw exceptions: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_TraceDoesNotThrow(): Unit = {
    try {
      val exception = new RuntimeException("test exception")
      NoOpLogger.trace(exception)
      // Success - no exception thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger.trace() should not throw exceptions: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_TimeDoesNotThrow(): Unit = {
    try {
      NoOpLogger.time("test operation", 1000000L)
      // Success - no exception thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger.time() should not throw exceptions: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_LazyEvaluationNotExecuted(): Unit = {
    var evaluated = false
    
    NoOpLogger.log(JSLevel.Debug, {
      evaluated = true
      "debug message"
    })

    assertFalse("Message expression should not be evaluated in NoOpLogger", evaluated)
  }

  @Test
  def testNoOpLogger_MultipleCalls(): Unit = {
    // Verify that multiple rapid calls don't cause issues
    try {
      for (i <- 1 to 100) {
        NoOpLogger.error(s"error $i")
        NoOpLogger.warn(s"warn $i")
        NoOpLogger.info(s"info $i")
        NoOpLogger.debug(s"debug $i")
        NoOpLogger.trace(new RuntimeException(s"exception $i"))
        NoOpLogger.time(s"operation $i", i * 1000L)
      }
      // Success - no exceptions thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger should handle multiple calls without errors: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_TraceWithNullThrowable(): Unit = {
    // Verify that even null throwables don't cause issues
    try {
      NoOpLogger.trace(null)
      // Success - no exception thrown
    } catch {
      case e: Exception =>
        fail(s"NoOpLogger.trace(null) should not throw exceptions: ${e.getMessage}")
    }
  }

  @Test
  def testNoOpLogger_IsObject(): Unit = {
    // Verify NoOpLogger is a singleton object
    val logger1 = NoOpLogger
    val logger2 = NoOpLogger
    
    assertSame("NoOpLogger should be a singleton", logger1, logger2)
  }
}
