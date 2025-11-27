package org.scalajs.jsenv.selenium

import scala.collection.mutable.ArrayBuffer

import org.scalajs.logging.Level as JSLevel
import org.scalajs.logging.Logger as JSLogger

import org.junit.Assert.*
import org.junit.Test

class FilteringLoggerTest {

  // Test logger that captures messages for verification
  private class CapturingLogger extends JSLogger {
    val messages: ArrayBuffer[(JSLevel, String)] = ArrayBuffer.empty
    val traces: ArrayBuffer[Throwable] = ArrayBuffer.empty
    val times: ArrayBuffer[(String, Long)] = ArrayBuffer.empty

    override def log(level: JSLevel, message: => String): Unit = {
      messages += ((level, message))
    }

    override def trace(t: => Throwable): Unit = {
      traces += t
    }

    override def time(title: String, nanos: Long): Unit = {
      times += ((title, nanos))
    }

    def clear(): Unit = {
      messages.clear()
      traces.clear()
      times.clear()
    }
  }

  @Test
  def testFilteringLogger_ErrorLevel_FiltersWarnInfoDebug(): Unit = {
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Error)

    filtered.error("error message")
    filtered.warn("warn message")
    filtered.info("info message")
    filtered.debug("debug message")

    assertEquals("Should only capture Error messages", 1, underlying.messages.size)
    assertEquals("Should capture Error level", JSLevel.Error, underlying.messages.head._1)
    assertEquals("Should capture error message", "error message", underlying.messages.head._2)
  }

  @Test
  def testFilteringLogger_WarnLevel_FiltersInfoDebug(): Unit = {
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Warn)

    filtered.error("error message")
    filtered.warn("warn message")
    filtered.info("info message")
    filtered.debug("debug message")

    assertEquals("Should capture Error and Warn messages", 2, underlying.messages.size)
    assertTrue("Should include error message", 
      underlying.messages.exists(_._2 == "error message"))
    assertTrue("Should include warn message", 
      underlying.messages.exists(_._2 == "warn message"))
    assertFalse("Should not include info message", 
      underlying.messages.exists(_._2 == "info message"))
  }

  @Test
  def testFilteringLogger_InfoLevel_FiltersDebug(): Unit = {
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Info)

    filtered.error("error message")
    filtered.warn("warn message")
    filtered.info("info message")
    filtered.debug("debug message")

    assertEquals("Should capture Error, Warn, and Info messages", 3, underlying.messages.size)
    assertFalse("Should not include debug message", 
      underlying.messages.exists(_._2 == "debug message"))
  }

  @Test
  def testFilteringLogger_DebugLevel_AllowsAll(): Unit = {
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Debug)

    filtered.error("error message")
    filtered.warn("warn message")
    filtered.info("info message")
    filtered.debug("debug message")

    assertEquals("Should capture all messages", 4, underlying.messages.size)
  }

  @Test
  def testFilteringLogger_TraceFilteredWhenMinLevelIsError(): Unit = {
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Error)

    val exception = new RuntimeException("test exception")
    filtered.trace(exception)

    assertEquals("Should not capture trace when minLevel is Error", 0, underlying.traces.size)
  }

  @Test
  def testFilteringLogger_TraceAllowedWhenMinLevelIsDebug(): Unit = {
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Debug)

    val exception = new RuntimeException("test exception")
    filtered.trace(exception)

    assertEquals("Should capture trace when minLevel is Debug", 1, underlying.traces.size)
    assertSame("Should capture the same exception", exception, underlying.traces.head)
  }

  @Test
  def testFilteringLogger_LazyEvaluation(): Unit = {
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Error)

    var evaluated = false
    filtered.debug {
      evaluated = true
      "debug message"
    }

    assertFalse("Message should not be evaluated when filtered out", evaluated)
  }

  @Test
  def testFilteringLogger_CompanionApply_ReturnsUnderlyingForDebug(): Unit = {
    val underlying = new CapturingLogger
    val result = FilteringLogger(underlying, JSLevel.Debug)

    assertSame("Should return underlying logger for Debug level", underlying, result)
  }

  @Test
  def testFilteringLogger_CompanionApply_ReturnsFilteringForOtherLevels(): Unit = {
    val underlying = new CapturingLogger
    
    val errorLogger = FilteringLogger(underlying, JSLevel.Error)
    assertTrue("Should return FilteringLogger for Error level", 
      errorLogger.isInstanceOf[FilteringLogger])
    
    val warnLogger = FilteringLogger(underlying, JSLevel.Warn)
    assertTrue("Should return FilteringLogger for Warn level", 
      warnLogger.isInstanceOf[FilteringLogger])
    
    val infoLogger = FilteringLogger(underlying, JSLevel.Info)
    assertTrue("Should return FilteringLogger for Info level", 
      infoLogger.isInstanceOf[FilteringLogger])
  }

  @Test
  def testFilteringLogger_LevelOrdering(): Unit = {
    // Verify that Level's ordering is used correctly
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Warn)

    // Error >= Warn, should pass
    filtered.log(JSLevel.Error, "error")
    assertEquals(1, underlying.messages.size)
    
    underlying.clear()
    
    // Warn >= Warn, should pass
    filtered.log(JSLevel.Warn, "warn")
    assertEquals(1, underlying.messages.size)
    
    underlying.clear()
    
    // Info < Warn, should be filtered
    filtered.log(JSLevel.Info, "info")
    assertEquals(0, underlying.messages.size)
    
    // Debug < Warn, should be filtered
    filtered.log(JSLevel.Debug, "debug")
    assertEquals(0, underlying.messages.size)
  }

  @Test
  def testFilteringLogger_TimeMethodPassedThrough(): Unit = {
    val underlying = new CapturingLogger
    val filtered = new FilteringLogger(underlying, JSLevel.Info)

    filtered.time("test operation", 1000000L)

    assertEquals("time() calls should always pass through", 1, underlying.times.size)
    assertEquals("test operation", underlying.times.head._1)
    assertEquals(1000000L, underlying.times.head._2)
  }
}
