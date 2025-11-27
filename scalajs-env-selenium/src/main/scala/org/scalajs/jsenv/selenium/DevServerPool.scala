package org.scalajs.jsenv.selenium

import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

import scala.collection.concurrent.TrieMap
import scala.util.Try
import scala.util.control.NonFatal

import org.scalajs.logging.Logger as JSLogger

/** Thread-safe pool for managing shared DevServer instances across multiple test runs.
 *
 * Ensures that only one DevServer exists for a given configuration key
 * (outputPath, nodeModulesPaths, port) and uses reference counting to manage lifecycle.
 * Servers are automatically cleaned up when their reference count reaches zero.
 */
private[selenium] object DevServerPool {

  /** Configuration key that uniquely identifies a server instance */
  private final case class ServerKey(
    outputPath: Path,
    nodeModulesPaths: List[Path],
    port: Option[Int]
  )

  /** Reference-counted server entry */
  private final class ServerEntry(
    val server: DevServer,
    val port: Int,
    val logger: JSLogger
  ) {
    private val refCount = new java.util.concurrent.atomic.AtomicInteger(0)
    private val valid = new java.util.concurrent.atomic.AtomicBoolean(true)

    def acquire(): Int = refCount.incrementAndGet()
    def release(): Int = refCount.decrementAndGet()
    def getRefCount: Int = refCount.get()
    def invalidate(): Unit = valid.set(false)
    def isValid: Boolean = valid.get()
  }

  /** Active server pool - maps keys to running servers */
  private val pool: TrieMap[ServerKey, ServerEntry] = TrieMap.empty[ServerKey, ServerEntry]

  /** Lock for coordinating server creation */
  private val creationLock: Object = new Object

  /** Shutdown hook to cleanup all servers on JVM exit */
  private val shutdownHook: Thread = new Thread(() => shutdownAll(), "devserver-pool-shutdown")

  // Register shutdown hook once
  Try(Runtime.getRuntime.addShutdownHook(shutdownHook))

  private def normalizePath(path: Path): Path =
    path.toAbsolutePath.normalize()

  /** Acquire a server handle with reference counting.
   *
   * If a server already exists for the given configuration, it is reused and its
   * reference count is incremented. Otherwise, a new server is created and started.
   *
   * The returned handle must be closed when no longer needed to properly release
   * the reference and allow cleanup.
   *
  * @param outputPath Root directory for serving files
  * @param nodeModulesPaths Ordered node_modules directories (nearest first)
   * @param port Optional specific port (None = random available port)
   * @param logger Logger for server messages
   * @return A handle that must be closed when done
   */
  def acquire(
    outputPath: Path,
    nodeModulesPaths: List[Path],
    port: Option[Int],
    logger: JSLogger
  ): Handle = {
    val normalizedOutput = normalizePath(outputPath)
    val normalizedNodeModules = nodeModulesPaths.map(normalizePath)
    val key: ServerKey = ServerKey(
      normalizedOutput,
      normalizedNodeModules,
      port
    )

    // Fast path - server already exists
    pool.get(key) match {
      case Some(entry) =>
        val refCount = entry.acquire()
        logger.debug(s"Reusing existing HTTP server on port ${entry.port} (refCount=$refCount)")
        return new Handle(key, entry)

      case None =>
        // Slow path - need to create new server under lock
        creationLock.synchronized {
          // Double-check - another thread may have created it
          pool.get(key) match {
            case Some(entry) =>
              val refCount = entry.acquire()
              logger.debug(s"Reusing existing HTTP server on port ${entry.port} (refCount=$refCount)")
              new Handle(key, entry)

            case None =>
              // Actually create the server
              val nodeModulesLog = if (normalizedNodeModules.isEmpty) "<none>" else normalizedNodeModules.map(_.toString).mkString(", ")
              logger.debug(s"Creating new HTTP server: outputPath=$normalizedOutput, nodeModules=$nodeModulesLog, port=${port.fold("<random>")(_.toString)}")
              val server = DevServer(normalizedOutput, normalizedNodeModules, port, logger)
              
              Try {
                val actualPort = server.start()
                val entry = new ServerEntry(server, actualPort, logger)
                entry.acquire() // Initial reference
                pool.put(key, entry)
                logger.info(s"HTTP server started on port $actualPort (refCount=1)")
                new Handle(key, entry)
              }.recover {
                case NonFatal(ex) =>
                  // Cleanup on failure
                  logger.error(s"Failed to start HTTP server: ${ex.getClass.getSimpleName}: ${ex.getMessage}")
                  Try(server.close())
                  throw ex
              }.get
          }
        }
    }
  }

  /** Release a server reference and cleanup if needed.
   *
   * This is called by Handle.close(). When the reference count reaches zero,
   * the server is stopped and removed from the pool.
   */
  private def release(key: ServerKey, entry: ServerEntry): Unit = {
    val newCount: Int = entry.release()
    entry.logger.debug(s"Released HTTP server reference on port ${entry.port} (refCount=$newCount)")

    if (newCount <= 0) {
      // Last reference released - cleanup
      entry.logger.debug(s"Shutting down HTTP server on port ${entry.port} (refCount reached zero)")
      pool.remove(key)
      Try(entry.server.close()).recover {
        case ex =>
          entry.logger.warn(s"Error closing HTTP server on port ${entry.port}: ${ex.getMessage}")
      }
    }
  }

  /** Forcefully shutdown all servers in the pool.
   *
   * This is called during JVM shutdown or for testing purposes.
   * All servers are stopped regardless of their reference count.
   */
  def shutdownAll(): Unit = {
    val entries: List[ServerEntry] = pool.values.toList
    pool.clear()

    if (entries.nonEmpty) {
      System.err.println(s"[DevServerPool] Emergency shutdown: stopping ${entries.size} HTTP server(s)")
    }

    entries.foreach { entry =>
      entry.invalidate() // Mark as invalid so handles detect shutdown
      Try(entry.server.close()).recover {
        case ex =>
          System.err.println(s"[DevServerPool] Error shutting down HTTP server on port ${entry.port}: ${ex.getMessage}")
      }
    }
  }

  /** Get current pool statistics for debugging/testing */
  private[selenium] def getPoolStats: PoolStats = {
    val entries: List[ServerEntry] = pool.values.toList
    PoolStats(
      activeServers = entries.size,
      totalReferences = entries.map(_.getRefCount).sum,
      servers = entries.map(e => ServerInfo(e.port, e.getRefCount)).toList
    )
  }

  /** Statistics about the current pool state */
  private[selenium] final case class PoolStats(
    activeServers: Int,
    totalReferences: Int,
    servers: List[ServerInfo]
  )

  private[selenium] final case class ServerInfo(port: Int, refCount: Int)

  /** Handle for a pooled server with automatic reference counting.
   *
   * This handle provides access to the server and its URL. It must be closed
   * when no longer needed to properly release the reference.
   */
  final class Handle private[DevServerPool] (
    private val key: ServerKey,
    private val entry: ServerEntry
  ) extends AutoCloseable {

    private val closed: AtomicBoolean = new java.util.concurrent.atomic.AtomicBoolean(false)

    /** Get the server instance */
    def server: DevServer = {
      if (closed.get()) throw new IllegalStateException("Handle has been closed")
      if (!entry.isValid) throw new IllegalStateException("Server has been shut down")
      entry.server
    }

    /** Get the actual port the server is listening on */
    def port: Int = entry.port

    /** Get the base URL of the server */
    def url: String = s"http://localhost:$port"

    /** Release this reference to the server.
     *
     * If this is the last reference, the server will be stopped and removed
     * from the pool. This method is idempotent.
     */
    override def close(): Unit = {
      if (closed.compareAndSet(false, true)) {
        DevServerPool.release(key, entry)
      }
    }
  }
}
