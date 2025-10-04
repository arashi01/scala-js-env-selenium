package roundtrip

import scala.scalajs.js
import scala.scalajs.js.Dynamic.global

/**
 * Production class that demonstrates JSCom communication.
 * JSCom allows bidirectional communication between Scala.js and JavaScript.
 * This class is tested by JSComHandlerTest in src/test/scala.
 */
class JSComHandler {
  
  /**
   * Initializes JSCom with a message handler.
   * @param callback function to handle incoming messages
   */
  def initCom(callback: js.Function1[String, Unit]): Unit = {
    val com = global.scalajsCom
    com.init(callback)
  }
  
  /**
   * Sends a message via JSCom.
   * @param message the message to send
   */
  def sendMessage(message: String): Unit = {
    val com = global.scalajsCom
    com.send(message)
  }
  
  /**
   * Sets up ping-pong communication pattern.
   * Responds with "pong" when receiving "ping".
   */
  def setupPingPong(): Unit = {
    initCom((msg: String) => {
      if (msg == "ping") {
        sendMessage("pong")
      }
    })
    sendMessage("ready")
  }
  
  /**
   * Gets the JSCom object if available.
   * @return true if JSCom is available
   */
  def isComAvailable(): Boolean = {
    !js.isUndefined(global.scalajsCom)
  }
}
