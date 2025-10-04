// ES module test that exercises real JS imports resolved via ModuleResolver
package org.scalajs.test.esmodules

import scala.scalajs.js
import scala.scalajs.js.annotation._
import scala.scalajs.js.Dynamic.{global => g}

@js.native
@JSGlobal("console")
object Console extends js.Object {
  def log(msg: String): Unit = js.native
}

@js.native
@JSImport("lodash-es", JSImport.Namespace)
object Lodash extends js.Object {
  def map[A, B](array: js.Array[A], f: js.Function1[A, B]): js.Array[B] = js.native
}

@js.native
@JSImport("uuid", "v4")
@js.native
object UUIDv4 extends js.Object { def apply(): String = js.native }

@js.native
@JSImport("nanoid", "nanoid")
@js.native
object Nanoid extends js.Object { def apply(): String = js.native }

object ESModuleTest {
  def main(args: Array[String]): Unit = {
    Console.log("✓ ES Module environment is working!")

    // Browser environment check
    if (js.typeOf(g.window) != "undefined") {
      Console.log("✓ Browser environment detected")
      Console.log(s"✓ User Agent: ${g.navigator.userAgent.asInstanceOf[String]}")
    } else {
      Console.log("✗ Not in browser environment")
    }

    // Import from lodash-es (ESM only)
  val res = Lodash.map[Int, Int](js.Array(1, 2), (x: Int) => x * 2)
    assert(res.toSeq == Seq(2, 4), s"Unexpected lodash-es map result: ${res.mkString(",")}")
    Console.log("✓ lodash-es import and function call succeeded")

    // Import from uuid (has complex exports per environment)
    val uuid = UUIDv4()
    assert(uuid.nonEmpty, "UUID v4 should not be empty")
    Console.log(s"✓ uuid import resolved: $uuid")

    // Import from nanoid (package with conditional exports/default)
    val id = Nanoid()
    assert(id.length > 0, "nanoid id should not be empty")
    Console.log(s"✓ nanoid import resolved: $id")

    println("ES Module integration test completed!")
  }
}