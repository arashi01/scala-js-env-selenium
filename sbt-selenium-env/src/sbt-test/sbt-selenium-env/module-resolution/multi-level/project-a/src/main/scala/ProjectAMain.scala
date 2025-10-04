import scala.scalajs.js
import scala.scalajs.js.annotation._
import scala.scalajs.js.Dynamic.global

@js.native
@JSGlobal("console")
object Console extends js.Object {
  def log(message: String): Unit = js.native
}

@js.native
@JSImport("nanoid", "nanoid")
object Nanoid extends js.Object {
  def apply(): String = js.native
}

/**
 * Production class that demonstrates nanoid npm package import.
 * This class is tested by NodeModulesResolverTest in src/test/scala.
 * Tests multi-level node_modules resolution (project-level package.json).
 */
class NodeModulesResolver {
  
  /**
   * Generates a nanoid using the npm package.
   * @return a unique nanoid string
   */
  def generateNanoid(): String = {
    Nanoid()
  }
  
  /**
   * Validates a nanoid has expected properties.
   * @param id the nanoid to validate
   * @return true if valid
   */
  def validateNanoid(id: String): Boolean = {
    id.nonEmpty && id.length >= 20
  }
  
  /**
   * Logs a message using browser console.
   * @param message the message to log
   */
  def logMessage(message: String): Unit = {
    Console.log(message)
  }
}
