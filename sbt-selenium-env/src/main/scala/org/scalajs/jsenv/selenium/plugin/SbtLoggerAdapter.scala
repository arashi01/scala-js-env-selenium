package org.scalajs.jsenv.selenium.plugin

import org.scalajs.logging.Level as JSLevel
import org.scalajs.logging.Logger as JSLogger

/** Adapts SBT's `sbt.util.Logger` to `org.scalajs.logging.Logger`.
 *
 * This adapter bridges the SBT plugin's native logger to the core library's
 * expected logging interface, ensuring that all log messages flow through
 * SBT's logging infrastructure.
 *
 * Level mapping is direct:
 * - Error → Error
 * - Warn → Warn
 * - Info → Info
 * - Debug → Debug
 *
 * Note: `trace(Throwable)` delegates to `debug` with stack trace since
 * SBT's logger doesn't have a separate trace level.
 *
 * Implementation note: We only override `log` and `trace` because
 * `org.scalajs.logging.Logger` provides final convenience methods
 * (error, warn, info, debug) that delegate to `log`.
 *
 * @param sbtLogger The underlying SBT logger to delegate to.
 */
final class SbtLoggerAdapter(sbtLogger: sbt.util.Logger) extends JSLogger {
  
  override def trace(t: => Throwable): Unit = {
    // SBT doesn't have trace level, use debug with stack trace
    sbtLogger.debug(s"Trace: ${t.getMessage}")
    // Print stack trace elements
    t.getStackTrace.take(10).foreach { frame =>
      sbtLogger.debug(s"  at $frame")
    }
  }
  
  override def log(level: JSLevel, msg: => String): Unit = level match {
    case JSLevel.Error => sbtLogger.error(msg)
    case JSLevel.Warn => sbtLogger.warn(msg)
    case JSLevel.Info => sbtLogger.info(msg)
    case JSLevel.Debug => sbtLogger.debug(msg)
  }
}

object SbtLoggerAdapter {
  /** Creates an adapter that wraps the given SBT logger. */
  def apply(sbtLogger: sbt.util.Logger): SbtLoggerAdapter = 
    new SbtLoggerAdapter(sbtLogger)
  
  /** Converts `sbt.util.Level` to `org.scalajs.logging.Level`. */
  def toJSLevel(level: sbt.util.Level.Value): JSLevel = level match {
    case sbt.util.Level.Error => JSLevel.Error
    case sbt.util.Level.Warn => JSLevel.Warn
    case sbt.util.Level.Info => JSLevel.Info
    case sbt.util.Level.Debug => JSLevel.Debug
  }
  
  /** Converts `org.scalajs.logging.Level` to `sbt.util.Level`. */
  def toSbtLevel(level: JSLevel): sbt.util.Level.Value = level match {
    case JSLevel.Error => sbt.util.Level.Error
    case JSLevel.Warn => sbt.util.Level.Warn
    case JSLevel.Info => sbt.util.Level.Info
    case JSLevel.Debug => sbt.util.Level.Debug
  }
}
