package org.scalajs.jsenv.selenium

import org.scalajs.logging.Level as JSLevel
import org.scalajs.logging.Logger as JSLogger

/** Logger wrapper that filters messages based on minimum level.
 *
 * Uses org.scalajs.logging.Level's natural ordering for filtering.
 *
 * @param underlying The underlying logger to delegate to
 * @param minLevel Minimum level required for messages to pass through
 */
private[selenium] final class FilteringLogger(
  underlying: JSLogger,
  minLevel: JSLevel
) extends JSLogger {

  override def log(level: JSLevel, message: => String): Unit = {
    // Level extends Ordered[Level], so we can compare directly
    if (level >= minLevel) {
      underlying.log(level, message)
    }
  }

  override def trace(t: => Throwable): Unit = {
    // Trace exceptions always logged if Debug or more verbose is enabled
    if (JSLevel.Debug >= minLevel) {
      underlying.trace(t)
    }
  }

  override def time(title: String, nanos: Long): Unit = {
    // Time measurements always pass through regardless of log level
    underlying.time(title, nanos)
  }
}

private[selenium] object FilteringLogger {
  /** Create a filtering logger if minLevel requires filtering, otherwise return underlying. */
  def apply(underlying: JSLogger, minLevel: JSLevel): JSLogger = {
    if (minLevel == JSLevel.Debug) {
      // No filtering needed for most verbose level
      underlying
    } else {
      new FilteringLogger(underlying, minLevel)
    }
  }
}

/** No-op logger implementation that discards all messages. */
object NoOpLogger extends JSLogger {
  override def log(level: JSLevel, message: => String): Unit = ()
  override def trace(t: => Throwable): Unit = ()
  override def time(title: String, nanos: Long): Unit = ()
}
