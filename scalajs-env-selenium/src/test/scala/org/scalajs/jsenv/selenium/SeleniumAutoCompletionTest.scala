package org.scalajs.jsenv.selenium

import scala.concurrent.duration.*

import org.scalajs.jsenv.test.kit.TestKit

import org.junit.Test

/** Additional tests to validate automatic completion heuristics. */
class SeleniumAutoCompletionTest {

  private val kit = new TestKit(
    SeleniumJSEnvSuite.createTestEnv(),
    30.seconds,
    TestKit.InputKind.Script
  )

  @Test
  def completesAfterSynchronousCode(): Unit = {
    kit.withRun("console.log('sync complete');") { run =>
      run.expectOut("sync complete\n")
      run.succeeds()
    }
  }

  @Test
  def completesAfterPromiseMicrotask(): Unit = {
    val code =
      """
        |Promise.resolve().then(function() {
        |  console.log('microtask complete');
        |});
        |""".stripMargin

    kit.withRun(code) { run =>
      run.expectOut("microtask complete\n")
      run.succeeds()
    }
  }

  @Test
  def completesAfterTimeout(): Unit = {
    val code =
      """
        |setTimeout(function() {
        |  console.log('timeout complete');
        |}, 20);
        |""".stripMargin

    kit.withRun(code) { run =>
      run.expectOut("timeout complete\n")
      run.succeeds()
    }
  }
}
