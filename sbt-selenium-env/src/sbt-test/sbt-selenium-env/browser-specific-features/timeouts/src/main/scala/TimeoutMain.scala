import scala.scalajs.js
import scala.scalajs.js.annotation._
import scala.scalajs.js.timers

object TimeoutMain {
  def main(args: Array[String]): Unit = {
    // Intentionally schedule completion after a small delay; with 1s timeouts this should still succeed
    timers.setTimeout(200) {
      js.Dynamic.global.console.log("timeout executed")
    }
  }
}
