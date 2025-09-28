package org.scalajs.jsenv.selenium

import org.junit.Test
import org.junit.Assert._
import java.nio.file.{Files, Paths}
import java.nio.charset.StandardCharsets
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.net.URI
import scala.util.Try

class DevServerTest {

  @Test
  def testServerStartStop(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    
    try {
      val server = new DevServer(tempDir, None)
      
      // Test that server starts and gets a port
      val port = server.start()
      assertTrue("Port should be positive", port > 0)
      assertEquals("Port should be consistent", port, server.getPort)
      
      val url = server.getUrl
      assertEquals(s"URL should match", s"http://localhost:$port", url)
      
      // Test that server can be stopped
      server.stop()
    } finally {
      Files.deleteIfExists(tempDir)
    }
  }

  @Test
  def testFileServing(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    
    try {
      // Create a test file
      val testFile = tempDir.resolve("test.js")
      Files.write(testFile, "console.log('test');".getBytes(StandardCharsets.UTF_8))
      
      val server = new DevServer(tempDir, None)
      val port = server.start()
      
      // Test file serving
      val client = HttpClient.newHttpClient()
      val request = HttpRequest.newBuilder()
        .uri(URI.create(s"http://localhost:$port/test.js"))
        .build()
      
      val response = client.send(request, HttpResponse.BodyHandlers.ofString())
      
      assertEquals("Status should be 200", 200, response.statusCode())
      assertEquals("Content should match", "console.log('test');", response.body())
      assertEquals("Content-Type should be JavaScript", "application/javascript; charset=utf-8", 
        response.headers().firstValue("Content-Type").orElse(""))
        
      server.close()
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testPathTraversalProtection(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    
    try {
      val server = new DevServer(tempDir, None)
      val port = server.start()
      
      val client = HttpClient.newHttpClient()
      
      // Test various path traversal attempts
      val maliciousPaths = Seq("../../../etc/passwd", "../../../windows/system32", "/%2e%2e/etc/passwd")
      
      maliciousPaths.foreach { path =>
        val request = HttpRequest.newBuilder()
          .uri(URI.create(s"http://localhost:$port/$path"))
          .build()
        
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        
        // Path traversal should either be blocked (403) or not found (404)
        assertTrue(s"Path traversal should be blocked or not found for $path", 
          response.statusCode() == 403 || response.statusCode() == 404)
      }
      
      server.close()
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testContentTypeDetection(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    
    try {
      // Create files with different extensions
      val jsFile = tempDir.resolve("script.js")
      val jsonFile = tempDir.resolve("data.json")
      val htmlFile = tempDir.resolve("page.html")
      val cssFile = tempDir.resolve("style.css")
      
      Files.write(jsFile, "console.log('js');".getBytes(StandardCharsets.UTF_8))
      Files.write(jsonFile, "{}".getBytes(StandardCharsets.UTF_8))
      Files.write(htmlFile, "<html></html>".getBytes(StandardCharsets.UTF_8))
      Files.write(cssFile, "body {}".getBytes(StandardCharsets.UTF_8))
      
      val server = new DevServer(tempDir, None)
      val port = server.start()
      val client = HttpClient.newHttpClient()
      
      // Test content types
      val testCases = Map(
        "script.js" -> "application/javascript; charset=utf-8",
        "data.json" -> "application/json; charset=utf-8",
        "page.html" -> "text/html; charset=utf-8",
        "style.css" -> "text/css; charset=utf-8"
      )
      
      testCases.foreach { case (file, expectedType) =>
        val request = HttpRequest.newBuilder()
          .uri(URI.create(s"http://localhost:$port/$file"))
          .build()
        
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        
        assertEquals(s"Content-Type for $file", expectedType, 
          response.headers().firstValue("Content-Type").orElse(""))
      }
      
      server.close()
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testImportMapServing(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    
    try {
      val server = new DevServer(tempDir, None)
      val port = server.start()
      
      val importMapJson = """{"imports":{"lodash":"./node_modules/lodash/lodash.js"}}"""
      val importMapUrl = server.serveImportMap(importMapJson)
      
      assertTrue("Import map URL should contain import map path", importMapUrl.contains("__importmap.json"))
      
      val client = HttpClient.newHttpClient()
      val request = HttpRequest.newBuilder()
        .uri(URI.create(importMapUrl))
        .build()
      
      val response = client.send(request, HttpResponse.BodyHandlers.ofString())
      
      assertEquals("Status should be 200", 200, response.statusCode())
      assertEquals("Content should match", importMapJson, response.body())
      assertEquals("Content-Type should be import map", "application/importmap+json", 
        response.headers().firstValue("Content-Type").orElse(""))
      
      server.close()
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testNodeModulesServing(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    val nodeModules = tempDir.resolve("node_modules")
    val lodashDir = nodeModules.resolve("lodash")
    Files.createDirectories(lodashDir)
    
    try {
      // Create a fake lodash file
      val lodashFile = lodashDir.resolve("lodash.js")
      Files.write(lodashFile, "export default {};".getBytes(StandardCharsets.UTF_8))
      
      val server = new DevServer(tempDir, Some(nodeModules))
      val port = server.start()
      
      val client = HttpClient.newHttpClient()
      val request = HttpRequest.newBuilder()
        .uri(URI.create(s"http://localhost:$port/node_modules/lodash/lodash.js"))
        .build()
      
      val response = client.send(request, HttpResponse.BodyHandlers.ofString())
      
      assertEquals("Status should be 200", 200, response.statusCode())
      assertEquals("Content should match", "export default {};", response.body())
      assertEquals("Content-Type should be JavaScript", "application/javascript; charset=utf-8", 
        response.headers().firstValue("Content-Type").orElse(""))
      
      server.close()
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testFileRegistration(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    
    try {
      // Create a file outside the server directory
      val externalFile = Files.createTempFile("external", ".js")
      Files.write(externalFile, "console.log('external');".getBytes(StandardCharsets.UTF_8))
      
      val server = new DevServer(tempDir, None)
      val port = server.start()
      
      // Register the external file
      val fileUrl = server.registerFile("/external.js", externalFile)
      assertTrue("File URL should be returned", fileUrl.contains("/external.js"))
      
      val client = HttpClient.newHttpClient()
      val request = HttpRequest.newBuilder()
        .uri(URI.create(fileUrl))
        .build()
      
      val response = client.send(request, HttpResponse.BodyHandlers.ofString())
      
      assertEquals("Status should be 200", 200, response.statusCode())
      assertEquals("Content should match", "console.log('external');", response.body())
      
      server.close()
      Files.deleteIfExists(externalFile)
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testNotFoundResponse(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    
    try {
      val server = new DevServer(tempDir, None)
      val port = server.start()
      
      val client = HttpClient.newHttpClient()
      val request = HttpRequest.newBuilder()
        .uri(URI.create(s"http://localhost:$port/nonexistent.js"))
        .build()
      
      val response = client.send(request, HttpResponse.BodyHandlers.ofString())
      
      assertEquals("Status should be 404", 404, response.statusCode())
      assertEquals("Body should be Not Found", "Not Found", response.body())
      
      server.close()
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }

  @Test
  def testCORSHeaders(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-test")
    
    try {
      val testFile = tempDir.resolve("test.js")
      Files.write(testFile, "console.log('test');".getBytes(StandardCharsets.UTF_8))
      
      val server = new DevServer(tempDir, None)
      val port = server.start()
      
      val client = HttpClient.newHttpClient()
      val request = HttpRequest.newBuilder()
        .uri(URI.create(s"http://localhost:$port/test.js"))
        .build()
      
      val response = client.send(request, HttpResponse.BodyHandlers.ofString())
      
      assertEquals("Status should be 200", 200, response.statusCode())
      assertEquals("CORS header should be set", "*", 
        response.headers().firstValue("Access-Control-Allow-Origin").orElse(""))
      assertEquals("Cache control should be set", "no-cache", 
        response.headers().firstValue("Cache-Control").orElse(""))
      
      server.close()
    } finally {
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }
}