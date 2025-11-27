package org.scalajs.jsenv.selenium

import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpServer

import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

import scala.collection.concurrent.TrieMap
import scala.util.Try

import org.scalajs.logging.Logger as JSLogger

/** State management for DevServer lifecycle */
private case class ServerState(server: HttpServer,
                               executor: ExecutorService,
                               shutdownHook: Thread,
                               port: Int)

private[selenium] object DevServer {
  def apply(outputPath: Path,
            nodeModulesPath: Option[Path],
            port: Option[Int],
            logger: JSLogger): DevServer =
    new DevServer(outputPath, nodeModulesPath, port, logger)

  def apply(outputPath: Path,
            nodeModulesPath: Option[Path],
            logger: JSLogger): DevServer =
    new DevServer(outputPath, nodeModulesPath, None, logger)
}

/** Simple, hardened static file server used for http:// materialisation.
 *
 * It only serves files from a configured output directory and node_modules
 * directory (if provided). It protects against path traversal and makes a best
 * effort attempt to set appropriate content types for JS/JSON/importmap/HTML/etc.
 */
private[selenium] final class DevServer private(outputPath: Path,
                                                nodeModulesPath: Option[Path],
                                                port: Option[Int],
                                                logger: JSLogger) extends AutoCloseable {

  private[this] val log: JSLogger = logger

  Files.createDirectories(outputPath) // Ensure directory exists before resolving
  private val outputRoot: Path = outputPath.toRealPath()
  private val nodeModulesRoot: Option[Path] = nodeModulesPath.map(_.toRealPath())

  private val serverState: AtomicReference[ServerState] = new java.util.concurrent.atomic.AtomicReference(null)
  private val fileRegistry: TrieMap[String, Path] = TrieMap.empty
  private val importMapFiles: TrieMap[String, Path] = TrieMap.empty

  def start(): Int = synchronized {
    serverState.get() match {
      case null =>
        val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable =>
          val thread: Thread = new Thread(runnable, "selenium-devserver")
          thread.setDaemon(true)
          thread
        }
        val server: HttpServer = HttpServer.create(new InetSocketAddress(port.getOrElse(0)), 0)
        server.createContext("/", new SecureFileHandler())
        server.setExecutor(executor)

        val shutdownHook: Thread = new Thread(new Runnable {
          override def run(): Unit = Try(close())
        }, "selenium-devserver-shutdown")

        try {
          server.start()
          Runtime.getRuntime.addShutdownHook(shutdownHook)

          val actualPort: Int = server.getAddress.getPort
          val state: ServerState = ServerState(server, executor, shutdownHook, actualPort)
          serverState.set(state)
          log.info(s"HTTP server listening on http://localhost:$actualPort")
          actualPort
        } catch {
          case t: Throwable =>
            log.error(s"Failed to start HTTP server: ${t.getClass.getSimpleName}: ${t.getMessage}")
            Try(server.stop(0))
            Try {
              executor.shutdownNow()
              executor.awaitTermination(1, TimeUnit.SECONDS)
            }
            throw t
        }
      case state =>
        log.debug(s"HTTP server already running on http://localhost:${state.port}")
        state.port
    }
  }

  def stop(): Unit = synchronized(close())

  override def close(): Unit = synchronized {
    val currentState: ServerState = serverState.getAndSet(null)

    if (currentState != null) {
      val currentPort: Int = currentState.port
      Try(Runtime.getRuntime.removeShutdownHook(currentState.shutdownHook)).recover {
        case _: IllegalStateException => () // Expected during JVM shutdown
        case ex => log.warn(s"Failed to remove shutdown hook: ${ex.getMessage}")
      }
      Try(currentState.server.stop(0))

      Try {
        currentState.executor.shutdown()
        if (!currentState.executor.awaitTermination(2, TimeUnit.SECONDS)) {
          currentState.executor.shutdownNow()
          currentState.executor.awaitTermination(1, TimeUnit.SECONDS)
        }
      }
      log.info(s"HTTP server stopped (was on port $currentPort)")
    }

    fileRegistry.clear()
    importMapFiles.values.foreach(path => Try(Files.deleteIfExists(path)))
    importMapFiles.clear()
  }

  def getPort: Int = {
    serverState.get() match {
      case null => start()
      case state => state.port
    }
  }

  def getUrl: String = s"http://localhost:$getPort"

  def getContentDir: Path = outputRoot

  /** Registers a single file under a virtual path, returned as absolute URL. */
  def registerFile(path: String, file: Path): String = {
    require(serverState.get() != null, "Selenium HTTP server must be started before registering files")
    fileRegistry.put(path, file)
    log.debug(s"Registered virtual path '$path' → ${file.toAbsolutePath}")
    s"$getUrl$path"
  }

  /** Serves the given import map JSON content under a stable path. */
  def serveImportMap(importMap: String): String = {
    val tmp: Path = Files.createTempFile("importmap-", ".json")
    Files.write(tmp, importMap.getBytes(StandardCharsets.UTF_8))
    tmp.toFile.deleteOnExit()
    importMapFiles.put(tmp.toString, tmp)
    val registered: String = registerFile("/__importmap.json", tmp)
    log.debug("ES module import map registered at /__importmap.json")
    registered
  }

  private class SecureFileHandler extends HttpHandler {
    def handle(exchange: HttpExchange): Unit = {
      val result: Try[Unit] = for {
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
              val resolved: Option[Path] = Try(root.resolve(relativePath).normalize()).toOption
              resolved match {
                case Some(path) if path.startsWith(root) =>
                  if (Files.isRegularFile(path)) {
                    serveFile(exchange, path)
                  } else {
                    log.debug(s"File not found or not a regular file: $requestPath")
                    sendError(exchange, 404, "Not Found")
                  }
                case Some(path) =>
                  log.warn(s"Path traversal attempt blocked: $requestPath (resolved to $path outside $root)")
                  sendError(exchange, 403, "Forbidden — Path traversal not allowed")
                case None =>
                  sendError(exchange, 404, "Not Found")
              }
          }
        }
      } yield ()

      result.recover {
        case ex: Throwable =>
          log.error(s"Unhandled exception serving HTTP request ${exchange.getRequestURI}: ${ex.getClass.getSimpleName}: ${ex.getMessage}")
          Try(sendError(exchange, 500, s"Internal Server Error: ${ex.getMessage}"))
      }

      Try(exchange.close()) // Always attempt to close the exchange
    }

    private def serveFile(exchange: HttpExchange, file: Path, requestPath: Option[String] = None): Unit = {
      if (!Files.exists(file)) {
        log.debug(s"Requested file does not exist: $file")
        sendError(exchange, 404, "Not Found")
        return
      }

      val fileName: String = requestPath.getOrElse(file.getFileName.toString)
      val contentType: String = guessContentType(fileName)

      Try {
        val bytes: Array[Byte] = Files.readAllBytes(file)
        val headers: Headers = exchange.getResponseHeaders
        headers.set("Content-Type", contentType)
        headers.set("Content-Security-Policy", "default-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:* https:; script-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:* https:")
        headers.set("Cache-Control", "no-cache")
        headers.set("Access-Control-Allow-Origin", "*")
        headers.set("Access-Control-Allow-Methods", "GET, OPTIONS")
        headers.set("Access-Control-Allow-Headers", "Content-Type")

        exchange.sendResponseHeaders(200, bytes.length)
        val out: OutputStream = exchange.getResponseBody
        out.write(bytes)
        out.close()
      }.recover {
        case ex =>
          log.error(s"I/O error serving file '$fileName': ${ex.getClass.getSimpleName}: ${ex.getMessage}")
          sendError(exchange, 500, s"Error serving file: ${ex.getMessage}")
      }
    }

    private def sendError(exchange: HttpExchange, code: Int, message: String): Unit = {
      Try {
        val path: String = Option(exchange.getRequestURI).map(_.getPath).getOrElse("<unknown>")
        code match {
          case status if status >= 500 =>
            log.error(s"[$status] $message for $path")
          case 404 =>
            log.debug(s"[$code] $message for $path")
          case status =>
            log.warn(s"[$status] $message for $path")
        }
        val response: Array[Byte] = message.getBytes(StandardCharsets.UTF_8)
        exchange.getResponseHeaders.set("Content-Type", "text/plain; charset=utf-8")
        exchange.getResponseHeaders.set("Content-Security-Policy", "default-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:* https:; script-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:* https:")
        exchange.sendResponseHeaders(code, response.length)
        val out: OutputStream = exchange.getResponseBody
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
