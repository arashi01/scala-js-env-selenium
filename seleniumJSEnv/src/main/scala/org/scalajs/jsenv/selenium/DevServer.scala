package org.scalajs.jsenv.selenium

import com.sun.net.httpserver.{HttpExchange, HttpHandler, HttpServer}

import java.net.{InetSocketAddress, URLDecoder}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import java.util.concurrent.{ExecutorService, Executors, TimeUnit}
import scala.collection.concurrent.TrieMap
import scala.util.Try

/** State management for DevServer lifecycle */
private case class ServerState(server: HttpServer,
                               executor: ExecutorService,
                               port: Int)

/** Simple, hardened static file server used for http:// materialisation.
 *
 * It only serves files from a configured output directory and node_modules
 * directory (if provided). It protects against path traversal and makes a best
 * effort attempt to set appropriate content types for JS/JSON/importmap/HTML/etc.
 */
private[selenium] final class DevServer(outputPath: Path,
                                        nodeModulesPath: Option[Path],
                                        port: Option[Int] = None) extends AutoCloseable {

  // Ensure directory exists before resolving
  Files.createDirectories(outputPath)
  private val outputRoot = outputPath.toRealPath()
  private val nodeModulesRoot = nodeModulesPath.map(_.toRealPath())

  private val serverState = new AtomicReference[ServerState](null)
  private val fileRegistry = TrieMap.empty[String, Path]
  private val shutdownHookRegistered = new AtomicBoolean(false)
  private val isShutdown = new AtomicBoolean(false)

  def start(): Int = synchronized {
    if (isShutdown.get()) {
      throw new IllegalStateException("DevServer has been shutdown and cannot be restarted")
    }

    serverState.get() match {
      case null =>
        val executor = Executors.newCachedThreadPool()
        // TODO: Consider using an explicit dynamic/private port range (49152-65535) if port is None?
        val server = HttpServer.create(new InetSocketAddress(port.getOrElse(0)), 0)
        server.createContext("/", new SecureFileHandler())
        server.setExecutor(executor)
        server.start()

        val actualPort = server.getAddress.getPort
        val state = ServerState(server, executor, actualPort)
        serverState.set(state)

        // Register shutdown hook for JVM exit cleanup
        if (shutdownHookRegistered.compareAndSet(false, true)) {
          Runtime.getRuntime.addShutdownHook(new Thread(() => {
            Try(close()) // Ignore exceptions during shutdown FIXME
          }))
        }

        actualPort
      case state => state.port
    }
  }

  def stop(): Unit = synchronized {
    close()
  }

  override def close(): Unit = synchronized {
    if (isShutdown.compareAndSet(false, true)) {
      val currentState = serverState.getAndSet(null)

      if (currentState != null) {
        // Clean shutdown sequence with error isolation
        Try(currentState.server.stop(1)) // Allow 1 second for graceful shutdown, ignore failures

        Try {
          currentState.executor.shutdown()
          // Give executor time to shutdown gracefully
          if (!currentState.executor.awaitTermination(2, TimeUnit.SECONDS)) {
            currentState.executor.shutdownNow
          }
        } // Ignore executor shutdown failures
      }
      Try(fileRegistry.clear) // Ignore registry cleanup errors FIXME: log
    }
  }

  def getPort: Int = {
    if (isShutdown.get) {
      throw new IllegalStateException("DevServer has been shutdown")
    }
    serverState.get() match {
      case null => start()
      case state => state.port
    }
  }

  def getUrl: String = {
    if (isShutdown.get()) {
      throw new IllegalStateException("DevServer has been shutdown")
    }
    s"http://localhost:$getPort"
  }

  def getContentDir: Path = outputRoot

  /** Registers a single file under a virtual path, returned as absolute URL. */
  def registerFile(path: String, file: Path): String = {
    if (isShutdown.get()) {
      throw new IllegalStateException("DevServer has been shutdown")
    }
    fileRegistry.put(path, file)
    s"$getUrl$path"
  }

  /** Serves the given import map JSON content under a stable path. */
  def serveImportMap(importMap: String): String = {
    if (isShutdown.get()) {
      throw new IllegalStateException("DevServer has been shutdown")
    }
    val tmp = Files.createTempFile("importmap-", ".json")
    Files.write(tmp, importMap.getBytes(StandardCharsets.UTF_8))
    tmp.toFile.deleteOnExit()
    registerFile("/__importmap.json", tmp)
  }

  private class SecureFileHandler extends HttpHandler {
    def handle(exchange: HttpExchange): Unit = {
      val result = for {
        requestPath <- Try(URLDecoder.decode(exchange.getRequestURI.getPath, StandardCharsets.UTF_8.name()))
        _ <- Try {
          // Check registry first for virtual files
          fileRegistry.get(requestPath) match {
            case Some(file) =>
              serveFile(exchange, file, Some(requestPath))
            case None =>
              // Determine root and relative path based on request
              val (root, relativePath) = requestPath match {
                case p if p.startsWith("/node_modules/") && nodeModulesRoot.isDefined =>
                  (nodeModulesRoot.get, p.stripPrefix("/node_modules/"))
                case p =>
                  (outputRoot, p.stripPrefix("/"))
              }

              // Security: resolve and check path containment
              val resolved = Try(root.resolve(relativePath).normalize()).toOption
              resolved match {
                case Some(path) if path.startsWith(root) =>
                  if (Files.isRegularFile(path)) {
                    serveFile(exchange, path)
                  } else {
                    sendError(exchange, 404, "Not Found")
                  }
                case Some(_) =>
                  sendError(exchange, 403, "Forbidden - Path traversal not allowed")
                case None =>
                  sendError(exchange, 404, "Not Found")
              }
          }
        }
      } yield ()

      result.recover {
        case ex: Throwable =>
          Try(sendError(exchange, 500, s"Internal Server Error: ${ex.getMessage}"))
      }

      Try(exchange.close()) // Always attempt to close the exchange
    }

    private def serveFile(exchange: HttpExchange, file: Path, requestPath: Option[String] = None): Unit = {
      if (!Files.exists(file)) {
        sendError(exchange, 404, "Not Found")
        return
      }

      val fileName = requestPath.getOrElse(file.getFileName.toString)
      val contentType = guessContentType(fileName)

      Try {
        val bytes = Files.readAllBytes(file)
        val headers = exchange.getResponseHeaders
        headers.set("Content-Type", contentType)
        headers.set("Content-Security-Policy", "default-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:*; script-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:*")
        headers.set("Cache-Control", "no-cache")
        headers.set("Access-Control-Allow-Origin", "*")
        headers.set("Access-Control-Allow-Methods", "GET, OPTIONS")
        headers.set("Access-Control-Allow-Headers", "Content-Type")

        exchange.sendResponseHeaders(200, bytes.length)
        val out = exchange.getResponseBody
        out.write(bytes)
        out.close()
      }.recover {
        case ex => sendError(exchange, 500, s"Error serving file: ${ex.getMessage}")
      }
    }

    private def sendError(exchange: HttpExchange, code: Int, message: String): Unit = {
      Try {
        val response = message.getBytes(StandardCharsets.UTF_8)
        exchange.getResponseHeaders.set("Content-Type", "text/plain; charset=utf-8")
        exchange.getResponseHeaders.set("Content-Security-Policy", "default-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:*; script-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:*")
        exchange.sendResponseHeaders(code, response.length)
        val out = exchange.getResponseBody
        out.write(response)
        out.close()
      }
    }

    private def guessContentType(fileName: String): String = {
      fileName.toLowerCase match {
        case f if f.endsWith(".js") || f.endsWith(".mjs") =>
          "application/javascript; charset=utf-8"
        case f if f.endsWith(".importmap") || f == "__importmap.json" || f == "/__importmap.json" =>
          "application/importmap+json"
        case f if f.endsWith(".json") =>
          "application/json; charset=utf-8"
        case f if f.endsWith(".html") =>
          "text/html; charset=utf-8"
        case f if f.endsWith(".css") =>
          "text/css; charset=utf-8"
        case f if f.endsWith(".wasm") =>
          "application/wasm"
        case f if f.endsWith(".map") =>
          "application/json; charset=utf-8"
        case f if f.endsWith(".svg") =>
          "image/svg+xml"
        case f if f.endsWith(".png") =>
          "image/png"
        case f if f.endsWith(".jpg") || f.endsWith(".jpeg") =>
          "image/jpeg"
        case f if f.endsWith(".gif") =>
          "image/gif"
        case f if f.endsWith(".ico") =>
          "image/x-icon"
        case f if f.endsWith(".txt") =>
          "text/plain; charset=utf-8"
        case _ =>
          Option(Files.probeContentType(Paths.get(fileName)))
            .getOrElse("application/octet-stream")
      }
    }
  }
}
