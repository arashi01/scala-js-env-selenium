package org.scalajs.jsenv.selenium

import io.undertow.Undertow
import io.undertow.server.HttpHandler
import io.undertow.server.HttpServerExchange
import io.undertow.server.handlers.BlockingHandler
import io.undertow.util.Headers
import io.undertow.util.HttpString
import io.undertow.util.Methods

import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.atomic.AtomicReference

import scala.collection.concurrent.TrieMap
import scala.jdk.CollectionConverters.*
import scala.util.Try
import scala.util.control.NonFatal

import org.scalajs.logging.Logger as JSLogger

/** State management for DevServer lifecycle */
private case class ServerState(server: Undertow,
             shutdownHook: Thread,
             port: Int)

private[selenium] object DevServer {
  private val AccessControlAllowOrigin = new HttpString("Access-Control-Allow-Origin")
  private val AccessControlAllowMethods = new HttpString("Access-Control-Allow-Methods")
  private val AccessControlAllowHeaders = new HttpString("Access-Control-Allow-Headers")

  def apply(outputPath: Path,
      nodeModulesPaths: List[Path],
            port: Option[Int],
            logger: JSLogger): DevServer =
    new DevServer(outputPath, nodeModulesPaths, port, logger)

  def apply(outputPath: Path,
      nodeModulesPaths: List[Path],
            logger: JSLogger): DevServer =
    new DevServer(outputPath, nodeModulesPaths, None, logger)
}

/** Simple, hardened static file server used for http:// materialisation.
 *
 * It only serves files from a configured output directory and node_modules
 * directory (if provided). It protects against path traversal and makes a best
 * effort attempt to set appropriate content types for JS/JSON/importmap/HTML/etc.
 */
private[selenium] final class DevServer private(outputPath: Path,
                                                nodeModulesPaths: List[Path],
                                                port: Option[Int],
                                                logger: JSLogger) extends AutoCloseable {

  private[this] val log: JSLogger = logger

  Files.createDirectories(outputPath) // Ensure directory exists before resolving
  private val outputRoot: Path = outputPath.toRealPath()
  private val nodeModulesRoots: List[Path] = nodeModulesPaths.flatMap { entry =>
    Try(entry.toRealPath()).orElse(Try(entry.toAbsolutePath.normalize())).toOption
  }

  private val serverState: AtomicReference[ServerState] = new java.util.concurrent.atomic.AtomicReference(null)
  private val fileRegistry: TrieMap[String, Path] = TrieMap.empty
  private val importMapFiles: TrieMap[String, Path] = TrieMap.empty

  def start(): Int = synchronized {
    serverState.get() match {
      case null =>
        val handler = new BlockingHandler(new SecureFileHandler)
        val undertow = Undertow.builder()
          .addHttpListener(port.getOrElse(0), "localhost")
          .setHandler(handler)
          .build()

        val shutdownHook: Thread = new Thread(
          () => Try(close()): Unit,
          "selenium-devserver-shutdown"
        )

        try {
          undertow.start()
          Runtime.getRuntime.addShutdownHook(shutdownHook)

          val actualPort: Int = undertow.getListenerInfo.asScala.collectFirst {
            case info if info.getAddress.isInstanceOf[InetSocketAddress] =>
              info.getAddress.asInstanceOf[InetSocketAddress].getPort
          }.getOrElse(port.getOrElse(0))

          val state: ServerState = ServerState(undertow, shutdownHook, actualPort)
          serverState.set(state)
          log.info(s"HTTP server listening on http://localhost:$actualPort")
          actualPort
        } catch {
          case NonFatal(t) =>
            log.error(s"Failed to start HTTP server: ${t.getClass.getSimpleName}: ${t.getMessage}")
            Try(undertow.stop())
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
      Try(currentState.server.stop())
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
    override def handleRequest(exchange: HttpServerExchange): Unit = {
      if (exchange.isInIoThread) {
        exchange.dispatch(this)
        return
      }

      val method = exchange.getRequestMethod
      if (method == Methods.OPTIONS) {
        handleOptions(exchange)
        return
      }

      if (method != Methods.GET && method != Methods.HEAD) {
        sendError(exchange, 405, "Method Not Allowed")
        return
      }

      val result = Try {
        val requestPath = decodePath(exchange.getRequestPath)
        fileRegistry.get(requestPath) match {
          case Some(file) =>
            serveFile(exchange, file, requestPath, method == Methods.HEAD)
          case None =>
            resolvePhysicalPath(requestPath) match {
              case Some(path) => serveFile(exchange, path, requestPath, method == Methods.HEAD)
              case None => sendError(exchange, 404, "Not Found")
            }
        }
      }

      result.recover {
        case NonFatal(ex) =>
          log.error(s"Unhandled exception serving HTTP request ${exchange.getRequestPath}: ${ex.getClass.getSimpleName}: ${ex.getMessage}")
          sendError(exchange, 500, s"Internal Server Error: ${ex.getMessage}")
      }
    }

    private def decodePath(path: String): String =
      Option(path).map(p => URLDecoder.decode(p, StandardCharsets.UTF_8.name())).getOrElse("/")

    private def resolvePhysicalPath(requestPath: String): Option[Path] = {
      val normalizedPath = requestPath match {
        case "" => "/"
        case other => other
      }

      if (normalizedPath.startsWith("/node_modules/") && nodeModulesRoots.nonEmpty) {
        val relative = normalizedPath.stripPrefix("/node_modules/")
        resolveFromNodeModules(relative)
      } else {
        val rel = normalizedPath.stripPrefix("/")
        val candidate = outputRoot.resolve(rel).normalize()
        ensureWithinRoot(candidate, outputRoot)
      }
    }

    private def resolveFromNodeModules(relativePath: String): Option[Path] =
      nodeModulesRoots.iterator
        .map { root =>
          val candidate = root.resolve(relativePath).normalize()
          ensureWithinRoot(candidate, root)
        }
        .collectFirst { case Some(path) => path }

    private def ensureWithinRoot(candidate: Path, root: Path): Option[Path] = {
      if (!candidate.startsWith(root)) {
        log.warn(s"Path traversal attempt blocked: resolved $candidate outside $root")
        None
      } else if (!Files.isRegularFile(candidate)) {
        None
      } else {
        Some(candidate)
      }
    }

    private def serveFile(exchange: HttpServerExchange,
                          file: Path,
                          requestPath: String,
                          headOnly: Boolean): Unit = {
      if (!Files.exists(file)) {
        log.debug(s"Requested file does not exist: $file")
        sendError(exchange, 404, "Not Found")
        return
      }

      val fileName = Option(requestPath).filter(_.nonEmpty).getOrElse(file.getFileName.toString)
      val contentType = guessContentType(fileName)

      Try {
        val headers = exchange.getResponseHeaders
        headers.put(Headers.CONTENT_TYPE, contentType)
        applySecurityHeaders(headers)

        val length = Files.size(file)
        headers.put(Headers.CONTENT_LENGTH, java.lang.Long.toString(length))

        exchange.setStatusCode(200)
        if (headOnly) {
          exchange.endExchange()
        } else {
          exchange.startBlocking()
          val out = exchange.getOutputStream
          try Files.copy(file, out) finally out.close()
        }
      }.recover {
        case NonFatal(ex) =>
          log.error(s"I/O error serving file '$fileName': ${ex.getClass.getSimpleName}: ${ex.getMessage}")
          sendError(exchange, 500, s"Error serving file: ${ex.getMessage}")
      }
    }

    private def handleOptions(exchange: HttpServerExchange): Unit = {
      val headers = exchange.getResponseHeaders
      applySecurityHeaders(headers)
      headers.put(Headers.ALLOW, "GET, OPTIONS")
      headers.put(DevServer.AccessControlAllowMethods, "GET, OPTIONS")
      headers.put(DevServer.AccessControlAllowHeaders, "Content-Type")
      headers.put(Headers.CONTENT_LENGTH, "0")
      exchange.setStatusCode(204)
      exchange.endExchange()
    }

    private def sendError(exchange: HttpServerExchange, code: Int, message: String): Unit = {
      val path = Option(exchange.getRequestPath).getOrElse("<unknown>")
      code match {
        case status if status >= 500 =>
          log.error(s"[$status] $message for $path")
        case 404 =>
          log.debug(s"[$code] $message for $path")
        case status =>
          log.warn(s"[$status] $message for $path")
      }

      val headers = exchange.getResponseHeaders
      applySecurityHeaders(headers)
      headers.put(Headers.CONTENT_TYPE, "text/plain; charset=utf-8")
      val response = message.getBytes(StandardCharsets.UTF_8)
      headers.put(Headers.CONTENT_LENGTH, java.lang.Integer.toString(response.length))
      exchange.setStatusCode(code)
      exchange.startBlocking()
      val out = exchange.getOutputStream
      try out.write(response) finally out.close()
    }

    private def applySecurityHeaders(headers: io.undertow.util.HeaderMap): Unit = {
      headers.put(Headers.CONTENT_SECURITY_POLICY, "default-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:* https:; script-src 'self' 'unsafe-inline' 'unsafe-eval' http://localhost:* https:")
      headers.put(Headers.CACHE_CONTROL, "no-cache")
      headers.put(DevServer.AccessControlAllowOrigin, "*")
      headers.put(DevServer.AccessControlAllowMethods, "GET, OPTIONS")
      headers.put(DevServer.AccessControlAllowHeaders, "Content-Type")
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
