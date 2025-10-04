package org.scalajs.test.proxy

import scala.scalajs.js
import scala.scalajs.js.Dynamic.{global => g}

/**
 * Production class for testing proxy configuration.
 * Tests network requests and connection behavior with proxy settings.
 */
object ProxyHandler {
  
  def hasWindow(): Boolean = {
    !js.isUndefined(g.window)
  }
  
  def hasNavigator(): Boolean = {
    !js.isUndefined(g.navigator)
  }
  
  def getConnectionType(): String = {
    // Try to get connection info if available
    val connection = g.navigator.connection
    if (!js.isUndefined(connection)) {
      val effectiveType = connection.effectiveType
      if (!js.isUndefined(effectiveType)) effectiveType.asInstanceOf[String]
      else "unknown"
    } else "not-available"
  }
  
  def isOnline(): Boolean = {
    g.navigator.onLine.asInstanceOf[Boolean]
  }
  
  def logProxyInfo(): Unit = {
    println(s"✓ Online status: ${isOnline()}")
    println(s"✓ Connection type: ${getConnectionType()}")
  }
}
