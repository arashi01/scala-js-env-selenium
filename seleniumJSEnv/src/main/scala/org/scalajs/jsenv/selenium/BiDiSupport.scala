package org.scalajs.jsenv.selenium

import org.openqa.selenium.WebDriver
import org.openqa.selenium.bidi.HasBiDi
import org.openqa.selenium.bidi.module.LogInspector
import org.openqa.selenium.bidi.log.{ConsoleLogEntry, JavascriptLogEntry, LogLevel => BiDiLogLevel}

import java.util.concurrent.ConcurrentLinkedQueue
import scala.annotation.tailrec
import scala.collection.JavaConverters._

private[selenium] object BiDiSupport {

  private[selenium] trait BiDiInspector extends AutoCloseable {
    def onConsoleEntry(consumer: ConsoleLogEntry => Unit): Unit
    def onJavaScriptLog(consumer: JavascriptLogEntry => Unit): Unit
    def onJavaScriptException(consumer: JavascriptLogEntry => Unit): Unit
  }

  private final class SeleniumBiDiInspector(driver: WebDriver) extends BiDiInspector {
    private val inspector = new LogInspector(driver)

    def onConsoleEntry(consumer: ConsoleLogEntry => Unit): Unit =
      inspector.onConsoleEntry(javaConsumer(consumer))

    def onJavaScriptLog(consumer: JavascriptLogEntry => Unit): Unit =
      inspector.onJavaScriptLog(javaConsumer(consumer))

    def onJavaScriptException(consumer: JavascriptLogEntry => Unit): Unit =
      inspector.onJavaScriptException(javaConsumer(consumer))

    def close(): Unit = inspector.close()

    private def javaConsumer[A](f: A => Unit): java.util.function.Consumer[A] =
      new java.util.function.Consumer[A] {
        def accept(value: A): Unit = f(value)
      }
  }

  object TestHooks {
    private val inspectorFactoryRef = new java.util.concurrent.atomic.AtomicReference[Option[WebDriver => BiDiInspector]](None)
    private val availabilityOverride = new java.util.concurrent.atomic.AtomicReference[Option[Boolean]](None)

    def withInspectorFactory[T](factory: WebDriver => BiDiInspector)(body: => T): T = {
      val previous = inspectorFactoryRef.getAndSet(Some(factory))
      try body
      finally inspectorFactoryRef.set(previous)
    }

    def withBiDiAvailability[T](available: Boolean)(body: => T): T = {
      val previous = availabilityOverride.getAndSet(Some(available))
      try body
      finally availabilityOverride.set(previous)
    }

    private[selenium] def inspectorFactoryOverride: Option[WebDriver => BiDiInspector] = inspectorFactoryRef.get()
    private[selenium] def biDiAvailabilityOverride: Option[Boolean] = availabilityOverride.get()
  }

  private def inspectorFor(driver: WebDriver): BiDiInspector =
    TestHooks.inspectorFactoryOverride.map(_(driver)).getOrElse(new SeleniumBiDiInspector(driver))

  def initialize(driver: WebDriver,
                  cfg: SeleniumConfig,
                  streams: OutputStreams.Streams): Option[BiDiSession] = {
    if (!cfg.enableBiDi) {
      cfg.logger.debug("BiDi disabled in SeleniumConfig; skipping BiDi initialisation.")
      None
    } else driver match {
      case hasBiDi: HasBiDi =>
        val biDiCfg = cfg.biDiConfig
        val wantConsole = biDiCfg.forwardConsoleLogs
        val wantErrors = biDiCfg.failOnJavaScriptErrors
        if (!wantConsole && !wantErrors) {
          cfg.logger.debug("BiDi enabled but no BiDi features requested; skipping wiring.")
          None
        } else {
          cfg.logger.info("Initialising Selenium BiDi observers (console forwarding: " + wantConsole + ", fail on JS errors: " + wantErrors + ")")
          createSession(hasBiDi, cfg, streams, wantConsole, wantErrors)
        }
      case _ =>
        cfg.logger.warn("BiDi requested but WebDriver does not implement HasBiDi; falling back to JS bridge console/error handling.")
        None
    }
  }

  private[selenium] def createSession(hasBiDi: HasBiDi,
                                      cfg: SeleniumConfig,
                                      streams: OutputStreams.Streams,
                                      forwardConsole: Boolean,
                                      failOnErrors: Boolean): Option[BiDiSession] = {
    TestHooks.biDiAvailabilityOverride match {
      case Some(false) =>
        cfg.logger.warn("BiDi availability overridden to false; skipping BiDi observers.")
        return None
      case Some(true) =>
        ()
      case None =>
        ()
    }

    val hasSession = TestHooks.biDiAvailabilityOverride match {
      case Some(true) => true
      case Some(false) => false
      case None => toScala(hasBiDi.maybeGetBiDi()).isDefined
    }

    if (!hasSession) {
      cfg.logger.warn("BiDi enabled but driver did not expose a websocket endpoint; skipping BiDi observers.")
      None
    } else {
        val inspector = inspectorFor(hasBiDi.asInstanceOf[WebDriver])
        val queue = new ConcurrentLinkedQueue[BiDiSession.JavaScriptError]()

        if (forwardConsole) {
          inspector.onConsoleEntry(entry => forwardConsoleEntry(entry, cfg.logger, streams))
          inspector.onJavaScriptLog(entry => forwardJavaScriptLog(entry, cfg.logger))
        }

        if (failOnErrors) {
          inspector.onJavaScriptException(entry => handleJavaScriptException(entry, cfg.logger, queue))
        }

        Some(BiDiSession(inspector, queue, cfg.logger))
    }
  }

  private def forwardConsoleEntry(entry: ConsoleLogEntry, logger: Logger, streams: OutputStreams.Streams): Unit = {
    val message = formatConsole(entry)
    logByLevel(entry.getLevel, message, logger)
    val target = Option(entry.getMethod).map(_.toLowerCase(java.util.Locale.ROOT))
    if (target.contains("error")) streams.err.println(message)
    else streams.out.println(message)
  }

  private def forwardJavaScriptLog(entry: JavascriptLogEntry, logger: Logger): Unit = {
    val message = formatJavaScript(entry)
    logByLevel(entry.getLevel, message, logger)
  }

  private def handleJavaScriptException(entry: JavascriptLogEntry,
                                         logger: Logger,
                                         queue: ConcurrentLinkedQueue[BiDiSession.JavaScriptError]): Unit = {
    val message = formatJavaScript(entry)
    logger.error(message)
    val stack = Option(entry.getStackTrace).map(_.toString)
    queue.offer(BiDiSession.JavaScriptError(entry.getText, stack))
  }

  private def formatConsole(entry: ConsoleLogEntry): String = {
    val args = Option(entry.getArgs).map(_.asScala.toList).getOrElse(Nil).map(_.toString).mkString(", ")
    val prefix = "[console." + entry.getMethod + "] "
    if (args.isEmpty) prefix + entry.getText else prefix + entry.getText + " | args: " + args
  }

  private def formatJavaScript(entry: JavascriptLogEntry): String = {
    val base = "[javascript] " + entry.getText
    Option(entry.getStackTrace).fold(base)(stack => base + "\n" + stack.toString)
  }

  private[selenium] def logByLevel(level: BiDiLogLevel, message: String, logger: Logger): Unit = level match {
    case BiDiLogLevel.DEBUG => logger.debug(message)
    case BiDiLogLevel.INFO => logger.info(message)
    case BiDiLogLevel.WARNING => logger.warn(message)
    case BiDiLogLevel.ERROR => logger.error(message)
    case other => logger.debug("[BiDi:" + other.name() + "] " + message)
  }

  private def toScala[A](optional: java.util.Optional[A]): Option[A] =
    if (optional.isPresent) Some(optional.get()) else None
}

private[selenium] final class BiDiSession private (inspector: BiDiSupport.BiDiInspector,
                                                    queue: ConcurrentLinkedQueue[BiDiSession.JavaScriptError],
                                                    logger: Logger)
    extends AutoCloseable {

  def drainJavaScriptErrors(): List[BiDiSession.JavaScriptError] = {
    @tailrec
    def loop(acc: List[BiDiSession.JavaScriptError]): List[BiDiSession.JavaScriptError] = {
      val next = queue.poll()
      if (next eq null) acc.reverse
      else loop(next :: acc)
    }
    loop(Nil)
  }

  override def close(): Unit = {
    val closeResult = scala.util.Try(inspector.close())
    closeResult.failed.foreach(err => logger.warn("Failed to close BiDi LogInspector cleanly: " + err.getMessage))
  }
}

private[selenium] object BiDiSession {
  final case class JavaScriptError(message: String, stackTrace: Option[String])

  def apply(inspector: BiDiSupport.BiDiInspector,
            queue: ConcurrentLinkedQueue[JavaScriptError],
            logger: Logger): BiDiSession =
    new BiDiSession(inspector, queue, logger)
}
