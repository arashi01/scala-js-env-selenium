package org.scalajs.test.pageload

import scala.scalajs.js
import scala.scalajs.js.Dynamic.{global => g}

/**
 * Production class for testing page load strategies.
 * Tests document ready state and load events.
 */
object PageLoadHandler {
  
  def getReadyState(): String = {
    g.document.readyState.asInstanceOf[String]
  }
  
  def isDocumentLoaded(): Boolean = {
    getReadyState() == "complete"
  }
  
  def hasDocument(): Boolean = {
    !js.isUndefined(g.document)
  }
  
  def getDocumentTitle(): String = {
    if (hasDocument()) g.document.title.asInstanceOf[String]
    else ""
  }
  
  def logPageLoadInfo(): Unit = {
    println(s"✓ Document ready state: ${getReadyState()}")
    println(s"✓ Document loaded: ${isDocumentLoaded()}")
    println(s"✓ Document title: ${getDocumentTitle()}")
  }
}
