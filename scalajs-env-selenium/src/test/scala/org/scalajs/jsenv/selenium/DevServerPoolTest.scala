package org.scalajs.jsenv.selenium

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

import scala.collection.mutable.ArrayBuffer
import scala.util.Try

import org.scalajs.logging.Logger as JSLogger

import org.junit.Assert.*
import org.junit.Test

class DevServerPoolTest {

  private val EmptyNodeModules: List[Path] = List.empty

  private class TestLogger extends JSLogger {
    val messages = ArrayBuffer.empty[String]
    def log(level: org.scalajs.logging.Level, message: => String): Unit = messages.synchronized {
      messages += s"${level.toString.toUpperCase}: $message"
    }
    def log(level: org.scalajs.logging.Level, message: => String, throwable: Throwable): Unit = messages.synchronized {
      messages += s"${level.toString.toUpperCase}: $message - ${throwable.getMessage}"
    }
    override def trace(t: => Throwable): Unit = ()
    override def time(title: String, nanos: Long): Unit = ()
  }

  @Test
  def testBasicAcquireAndRelease(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-pool-test")
    val logger = new TestLogger

    try {
      // Acquire a server
      val handle1 = DevServerPool.acquire(tempDir, EmptyNodeModules, None, logger)
      val port1 = handle1.port

      assertTrue("Port should be positive", port1 > 0)
      assertEquals("URL should match port", s"http://localhost:$port1", handle1.url)

      val stats1 = DevServerPool.getPoolStats
      assertEquals("Should have 1 active server", 1, stats1.activeServers)
      assertEquals("Should have 1 total reference", 1, stats1.totalReferences)

      // Release the handle
      handle1.close()

      val stats2 = DevServerPool.getPoolStats
      assertEquals("Should have 0 active servers after release", 0, stats2.activeServers)
      assertEquals("Should have 0 total references after release", 0, stats2.totalReferences)

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testServerReuse(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-pool-reuse-test")
    val logger = new TestLogger

    try {
      // Acquire first handle
      val handle1 = DevServerPool.acquire(tempDir, EmptyNodeModules, None, logger)
      val port1 = handle1.port

      // Acquire second handle with same configuration
      val handle2 = DevServerPool.acquire(tempDir, EmptyNodeModules, None, logger)
      val port2 = handle2.port

      // Should reuse the same server
      assertEquals("Should reuse same port", port1, port2)

      val stats = DevServerPool.getPoolStats
      assertEquals("Should have 1 active server", 1, stats.activeServers)
      assertEquals("Should have 2 total references", 2, stats.totalReferences)
      assertEquals("Server should have refCount=2", 2, stats.servers.head.refCount)

      // Release first handle
      handle1.close()

      val statsAfter1 = DevServerPool.getPoolStats
      assertEquals("Should still have 1 active server", 1, statsAfter1.activeServers)
      assertEquals("Should have 1 total reference", 1, statsAfter1.totalReferences)

      // Release second handle
      handle2.close()

      val statsAfter2 = DevServerPool.getPoolStats
      assertEquals("Should have 0 active servers", 0, statsAfter2.activeServers)

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testDifferentConfigurations(): Unit = {
    val tempDir1 = Files.createTempDirectory("devserver-pool-config1-test")
    val tempDir2 = Files.createTempDirectory("devserver-pool-config2-test")
    val logger = new TestLogger

    try {
      // Acquire servers with different configurations
      val handle1 = DevServerPool.acquire(tempDir1, EmptyNodeModules, None, logger)
      val handle2 = DevServerPool.acquire(tempDir2, EmptyNodeModules, None, logger)

      // Should create different servers
      assertNotEquals("Should use different ports", handle1.port, handle2.port)

      val stats = DevServerPool.getPoolStats
      assertEquals("Should have 2 active servers", 2, stats.activeServers)
      assertEquals("Should have 2 total references", 2, stats.totalReferences)

      handle1.close()
      handle2.close()

    } finally {
      deleteRecursively(tempDir1)
      deleteRecursively(tempDir2)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testSpecificPortConfiguration(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-pool-port-test")
    val logger = new TestLogger
    
    // Find an available port
    val availablePort = {
      val socket = new java.net.ServerSocket(0)
      val port = socket.getLocalPort
      socket.close()
      port
    }

    try {
      val handle = DevServerPool.acquire(tempDir, EmptyNodeModules, Some(availablePort), logger)
      assertEquals("Should use requested port", availablePort, handle.port)
      handle.close()

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testConcurrentAcquisition(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-pool-concurrent-test")
    val logger = new TestLogger
    val numThreads = 10
    val executor = Executors.newFixedThreadPool(numThreads)
    val barrier = new CyclicBarrier(numThreads)
    val latch = new CountDownLatch(numThreads)
    val handles = new java.util.concurrent.ConcurrentLinkedQueue[DevServerPool.Handle]()
    val errors = new java.util.concurrent.ConcurrentLinkedQueue[Throwable]()

    try {
      // Start multiple threads that try to acquire the same server
      for (i <- 0 until numThreads) {
        executor.submit(new Runnable {
          def run(): Unit = {
            try {
              barrier.await() // Synchronize start
              val handle = DevServerPool.acquire(tempDir, EmptyNodeModules, None, logger)
              handles.add(handle)
            } catch {
              case ex: Throwable => errors.add(ex)
            } finally {
              latch.countDown()
            }
          }
        })
      }

      // Wait for all threads to complete
      assertTrue("All threads should complete", latch.await(30, TimeUnit.SECONDS))

      // Check for errors
      if (!errors.isEmpty) {
        fail(s"Concurrent acquisition had errors: ${errors.peek()}")
      }

      // Verify all handles use the same server
      val ports = handles.toArray(new Array[DevServerPool.Handle](0)).map(_.port).toSet
      assertEquals("All handles should use same port", 1, ports.size)

      val stats = DevServerPool.getPoolStats
      assertEquals("Should have 1 active server", 1, stats.activeServers)
      assertEquals("Should have correct reference count", numThreads, stats.totalReferences)

      // Release all handles
      handles.forEach(_.close())

      val statsAfter = DevServerPool.getPoolStats
      assertEquals("Should have 0 active servers after all releases", 0, statsAfter.activeServers)

    } finally {
      executor.shutdown()
      executor.awaitTermination(5, TimeUnit.SECONDS)
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testHandleIdempotentClose(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-pool-idempotent-test")
    val logger = new TestLogger

    try {
      val handle = DevServerPool.acquire(tempDir, EmptyNodeModules, None, logger)
      
      // Close multiple times should be safe
      handle.close()
      handle.close()
      handle.close()

      val stats = DevServerPool.getPoolStats
      assertEquals("Should have 0 active servers", 0, stats.activeServers)

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testShutdownAllCleansUpAllServers(): Unit = {
    val tempDir1 = Files.createTempDirectory("devserver-pool-shutdown1-test")
    val tempDir2 = Files.createTempDirectory("devserver-pool-shutdown2-test")
    val logger = new TestLogger

    try {
      val handle1 = DevServerPool.acquire(tempDir1, EmptyNodeModules, None, logger)
      val handle2 = DevServerPool.acquire(tempDir2, EmptyNodeModules, None, logger)

      val statsBefore = DevServerPool.getPoolStats
      assertEquals("Should have 2 active servers", 2, statsBefore.activeServers)

      // Forcefully shutdown all
      DevServerPool.shutdownAll()

      val statsAfter = DevServerPool.getPoolStats
      assertEquals("Should have 0 active servers after shutdown", 0, statsAfter.activeServers)

      // Handles should be invalidated
      Try(handle1.server).toOption match {
        case Some(_) => fail("Handle1 should be invalidated after shutdown")
        case None => // Expected
      }

    } finally {
      deleteRecursively(tempDir1)
      deleteRecursively(tempDir2)
    }
  }

  @Test
  def testAccessClosedHandleThrows(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-pool-closed-test")
    val logger = new TestLogger

    try {
      val handle = DevServerPool.acquire(tempDir, EmptyNodeModules, None, logger)
      handle.close()

      try {
        handle.server
        fail("Should throw IllegalStateException when accessing closed handle")
      } catch {
        case _: IllegalStateException => // Expected
      }

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  @Test
  def testNodeModulesPathInKey(): Unit = {
    val tempDir = Files.createTempDirectory("devserver-pool-nodemodules-test")
    val nodeModules1 = Files.createDirectory(tempDir.resolve("node_modules1"))
    val nodeModules2 = Files.createDirectory(tempDir.resolve("node_modules2"))
    val logger = new TestLogger

    try {
      // Same output dir, different node_modules -> different servers
      val handle1 = DevServerPool.acquire(tempDir, List(nodeModules1), None, logger)
      val handle2 = DevServerPool.acquire(tempDir, List(nodeModules2), None, logger)

      assertNotEquals("Should use different ports for different node_modules", handle1.port, handle2.port)

      val stats = DevServerPool.getPoolStats
      assertEquals("Should have 2 active servers", 2, stats.activeServers)

      handle1.close()
      handle2.close()

    } finally {
      deleteRecursively(tempDir)
      DevServerPool.shutdownAll()
    }
  }

  private def deleteRecursively(path: Path): Unit = {
    if (Files.exists(path)) {
      if (Files.isDirectory(path)) {
        Files.list(path).forEach(deleteRecursively(_))
      }
      Files.delete(path)
    }
  }
}
