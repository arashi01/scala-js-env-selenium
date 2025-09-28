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
  object Console extends Logger {
    def info(msg: String): Unit = println(s"[info] $msg") // best effort to match sbt output

    def warn(msg: String): Unit = println(s"[warn] $msg")

    def error(msg: String): Unit = System.err.println(s"[error] $msg")

    def debug(msg: String): Unit = println(s"[debug] $msg")

    def trace(msg: String): Unit = println(s"[trace] $msg")
  }
}
