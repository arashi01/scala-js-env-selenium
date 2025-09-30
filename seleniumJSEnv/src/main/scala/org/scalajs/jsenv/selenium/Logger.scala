package org.scalajs.jsenv.selenium

/** Minimal logger abstraction for internal use. */
private[selenium] trait Logger {
  def info(msg: String): Unit

  def warn(msg: String): Unit

  def error(msg: String): Unit

  def debug(msg: String): Unit

  def trace(msg: String): Unit
}

private[selenium] object Logger {
  private val newline = System.lineSeparator()

  private def write(stream: java.io.PrintStream, level: String, message: String): Unit =
    stream.synchronized {
      stream.print(s"[$level] $message$newline")
      stream.flush()
    }

  object Console extends Logger {
    def info(msg: String): Unit = write(scala.Console.out, "info", msg)

    def warn(msg: String): Unit = write(scala.Console.out, "warn", msg)

    def error(msg: String): Unit = write(scala.Console.err, "error", msg)

    def debug(msg: String): Unit = write(scala.Console.out, "debug", msg)

    def trace(msg: String): Unit = write(scala.Console.out, "trace", msg)
  }
}
