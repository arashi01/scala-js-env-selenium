import scala.scalajs.js
import scala.scalajs.js.annotation._
import scala.scalajs.js.Dynamic.global

@js.native
@JSGlobal("console")
object ConsoleB extends js.Object {
  def log(message: String): Unit = js.native
}

@js.native
@JSImport("uuid", "v4")
object UUIDv4 extends js.Object {
  def apply(): String = js.native
}

/**
 * Production class that demonstrates node_modules fallback resolution.
 * Project-B has NO local package.json, so it should fallback to root node_modules.
 * This class is tested by FallbackResolverTest in src/test/scala.
 */
class FallbackResolver {
  
  /**
   * Generates a UUID using the npm package from root node_modules.
   * @return a UUID v4 string
   */
  def generateUUID(): String = {
    UUIDv4()
  }
  
  /**
   * Validates a UUID has expected format.
   * @param uuid the UUID to validate
   * @return true if valid
   */
  def validateUUID(uuid: String): Boolean = {
    val segments = uuid.split("-")
    segments.length == 5 && uuid.length == 36
  }
  
  /**
   * Logs a message using browser console.
   * @param message the message to log
   */
  def logMessage(message: String): Unit = {
    ConsoleB.log(message)
  }
}
