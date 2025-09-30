package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._

import java.net.{BindException, ServerSocket}
import java.nio.file.{Files, Path}
import scala.collection.mutable.ArrayBuffer

class DevServerLifecycleTest {

  private class CapturingLogger extends Logger {
    val infos: ArrayBuffer[String] = ArrayBuffer.empty
    val warns: ArrayBuffer[String] = ArrayBuffer.empty
    val errors: ArrayBuffer[String] = ArrayBuffer.empty

    def info(msg: String): Unit = infos += msg
    def warn(msg: String): Unit = warns += msg
    def error(msg: String): Unit = errors += msg
    def debug(msg: String): Unit = ()
    def trace(msg: String): Unit = ()
  }

  @Test
  def devServerCanRestart(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-restart")
  val server = DevServer(tempDir, None, None)

    try {
      val port1 = server.start()
      assertTrue("First port should be positive", port1 > 0)

      server.close()

      val port2 = server.start()
      assertTrue("Second port should be positive", port2 > 0)
    } finally {
      server.close()
      deleteRecursively(tempDir)
    }
  }

  @Test
  def devServerCloseIsIdempotent(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-idempotent")
  val server = DevServer(tempDir, None, None)

    try {
      server.start()
      server.close()
      server.close() // Should not throw
    } finally {
      deleteRecursively(tempDir)
    }
  }

  @Test
  def devServerRetriesRandomPortWhenFirstAttemptFails(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-random-retry")
    val socket = new ServerSocket(0)
    val logger = new CapturingLogger
    var handleOpt = Option.empty[DevServerManager.Handle]

    try {
      val busyPort = socket.getLocalPort
      DevServerManager.forceNextRandomPort(busyPort)
      val handle = DevServerManager.start(tempDir, None, None, logger)
      handleOpt = Some(handle)

      assertTrue("Fallback port should be positive", handle.port > 0)
      assertNotEquals("Fallback should not reuse occupied port", busyPort, handle.port)
      assertTrue("Expected warning about retrying random port", logger.warns.exists(_.contains("Failed to bind Selenium dev server")))
    } finally {
      handleOpt.foreach(_.close())
      socket.close()
      deleteRecursively(tempDir)
    }
  }

  @Test
  def devServerFailsWhenExplicitPortInUse(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-fixed-port")
    val socket = new ServerSocket(0)
    val logger = new CapturingLogger

    try {
      val busyPort = socket.getLocalPort
      try {
        DevServerManager.start(tempDir, None, Some(busyPort), logger)
        fail("Expected BindException when explicit seleniumHttpPort is occupied")
      } catch {
        case _: BindException =>
          ()
      }
      assertTrue("Expected error log for occupied explicit port", logger.errors.exists(_.contains("seleniumHttpPort")))
    } finally {
      socket.close()
      deleteRecursively(tempDir)
    }
  }

  private def deleteRecursively(path: Path): Unit = {
    val stream = Files.walk(path)
    try {
      stream.sorted(java.util.Comparator.reverseOrder()).forEach(p => p.toFile.delete())
    } finally {
      stream.close()
    }
  }
}
