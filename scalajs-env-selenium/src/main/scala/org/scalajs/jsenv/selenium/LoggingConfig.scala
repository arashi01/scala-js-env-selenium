package org.scalajs.jsenv.selenium

import java.util.logging.{Handler, Level as JULLevel, LogRecord, Logger as JULLogger}

import org.scalajs.logging.{Level as JSLevel, Logger as JSLogger}

/** Bridges JUL logging noise from Selenium/Undertow back into scala-js-logging. */
private[selenium] object LoggingConfig {

  def configureDependencyLogging(logger: JSLogger,
                                 httpServerLevel: JULLevel,
                                 seleniumLevel: JULLevel): Unit = {
    configureLogger("io.undertow", httpServerLevel, logger)
    configureLogger("org.xnio", httpServerLevel, logger)
    configureLogger("org.jboss.threads", httpServerLevel, logger)
    configureLogger("org.openqa.selenium", seleniumLevel, logger)
  }

  private def configureLogger(loggerName: String,
                              level: JULLevel,
                              scalaLogger: JSLogger): Unit = synchronized {
    val julLogger = JULLogger.getLogger(loggerName)
    julLogger.setLevel(level)
    julLogger.setUseParentHandlers(false)
    removeExistingBridgeHandlers(julLogger)
    val handler = new JulToScalaLogger(scalaLogger)
    handler.setLevel(level)
    julLogger.addHandler(handler)
  }

  private def removeExistingBridgeHandlers(logger: JULLogger): Unit = {
    logger.getHandlers.foreach {
      case bridge: JulToScalaLogger =>
        logger.removeHandler(bridge)
        bridge.close()
      case _ =>
    }
  }

  private final class JulToScalaLogger(scalaLogger: JSLogger) extends Handler {
    override def publish(record: LogRecord): Unit = {
      val level = toJsLevel(record.getLevel)
      val message = format(record)
      scalaLogger.log(level, message)
      Option(record.getThrown).foreach(t => scalaLogger.trace(t))
    }

    private def format(record: LogRecord): String = {
      val loggerName = Option(record.getLoggerName).getOrElse("unknown")
      val message = Option(record.getMessage).getOrElse("")
      s"[$loggerName] $message"
    }

    private def toJsLevel(jul: JULLevel): JSLevel = {
      if (jul.intValue() >= JULLevel.SEVERE.intValue()) JSLevel.Error
      else if (jul.intValue() >= JULLevel.WARNING.intValue()) JSLevel.Warn
      else if (jul.intValue() >= JULLevel.INFO.intValue()) JSLevel.Info
      else JSLevel.Debug
    }

    override def flush(): Unit = ()

    override def close(): Unit = ()
  }
}
