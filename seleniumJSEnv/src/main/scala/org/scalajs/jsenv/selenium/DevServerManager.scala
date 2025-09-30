package org.scalajs.jsenv.selenium

import java.net.BindException
import java.nio.file.Path

import scala.annotation.tailrec
import scala.util.control.NonFatal

/** Helper to encapsulate DevServer lifecycle management. */
private[selenium] object DevServerManager {

	private val RandomPortAttempts = 3

	private val forcedRandomPort = new java.util.concurrent.atomic.AtomicReference[Option[Int]](None)

	private def popForcedRandomPort(): Option[Int] = forcedRandomPort.getAndSet(None)

	private[selenium] def forceNextRandomPort(port: Int): Unit = forcedRandomPort.set(Some(port))

	final case class Handle(server: DevServer, port: Int) extends AutoCloseable {
		def url: String = s"http://localhost:$port"
		override def close(): Unit = server.close()
	}

	def start(outputPath: Path,
					nodeModulesPath: Option[Path],
					port: Option[Int],
					logger: Logger): Handle = {

		def attempt(bindPort: Option[Int]): Handle = {
			val server = DevServer(outputPath, nodeModulesPath, bindPort, logger)
			try {
				val actualPort = server.start()
				Handle(server, actualPort)
			} catch {
				case NonFatal(t) =>
					server.close()
					throw t
			}
		}

		port match {
			case Some(requested) =>
				try {
					attempt(Some(requested))
				} catch {
					case ex: BindException =>
						logger.error(s"seleniumHttpPort $requested is already in use; unable to start the embedded Selenium dev server.")
						throw ex
				}

			case None =>
				val maxAttempts = math.max(1, RandomPortAttempts)
				val forcedPort = popForcedRandomPort()
				forcedPort.foreach(port => logger.debug(s"Attempting to bind Selenium dev server on forced port $port"))

				@tailrec
				def bind(attemptIndex: Int): Handle = {
					val candidatePort = if (attemptIndex == 0) forcedPort else None
					try {
						attempt(candidatePort)
					} catch {
						case ex: BindException if attemptIndex + 1 < maxAttempts =>
							val attemptNumber = attemptIndex + 1
							logger.warn(s"Failed to bind Selenium dev server on selected port (attempt $attemptNumber of $maxAttempts). Retrying with a new port...")
							bind(attemptNumber)
						case ex: BindException =>
							logger.error(s"Unable to bind Selenium dev server after $maxAttempts attempts. Consider disabling it with seleniumHttpServerDisabled := true or investigate port usage.")
							throw ex
					}
				}

				bind(0)
		}
	}
}
