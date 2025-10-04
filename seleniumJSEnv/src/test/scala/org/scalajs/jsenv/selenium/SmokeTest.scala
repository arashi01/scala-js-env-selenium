package org.scalajs.jsenv.selenium

import org.scalajs.jsenv._
import org.junit.Test
import java.nio.file.{Files, Paths}
import java.nio.charset.StandardCharsets
import scala.concurrent.duration._
import scala.concurrent.Await

class SmokeTest {
  
  @Test
  def testBasicJSExecution(): Unit = {
    val config = SeleniumConfig(
      browser = BrowserConfig(
        browser = Browser.Chrome,
        headless = true
      ),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.Script,
        serverConfig = Server.Disabled
      ),
      timeoutConfig = TimeoutConfig(
        script = 5.seconds,
        page = 5.seconds
      )
    )
    
    // Create a simple JS file that logs to console and throws an error to end execution
    val tempDir = Files.createTempDirectory("selenium-smoke-test")
    val jsFile = tempDir.resolve("test.js")
    Files.write(jsFile, 
      """console.log('Hello from SeleniumJSEnv!'); 
        |console.log('Script executing successfully');
        |// Trigger completion by throwing a controlled error
        |throw new Error('EXPECTED_COMPLETION_SIGNAL');""".stripMargin.getBytes(StandardCharsets.UTF_8))
    
    val env = new SeleniumJSEnv(config)
    val input = Seq(Input.Script(jsFile))
    val runConfig = RunConfig()
    
    val run = env.start(input, runConfig)
    
    try {
      // Expect this to throw due to our intentional error
      try {
        Await.result(run.future, 10.seconds)
        assert(assertion = false, "Expected an error to end script execution")
      } catch {
        case ex: Exception if ex.getMessage.contains("JavaScript error") =>
          println("✓ Basic JS execution test passed (script completed with expected error)")
        case ex: Exception =>
          println(s"✗ Unexpected error: ${ex.getMessage}")
          throw ex
      }
    } finally {
      run.close()
      // Cleanup
      Files.deleteIfExists(jsFile)
      Files.deleteIfExists(tempDir)
    }
  }
  
  @Test
  def testImportMapGeneration(): Unit = {
    val tempDir = Files.createTempDirectory("selenium-esm-test")
    
    // Create a fake node_modules/lodash structure
    val nodeModules = tempDir.resolve("node_modules")
    val lodashDir = nodeModules.resolve("lodash")
    Files.createDirectories(lodashDir)
    
    // Create a minimal package.json for lodash
    val packageJson = lodashDir.resolve("package.json")
    Files.write(packageJson, 
      """{
        |  "name": "lodash",
        |  "main": "lodash.js",
        |  "module": "lodash.js"
        |}""".stripMargin.getBytes(StandardCharsets.UTF_8))
    
    // Create a minimal lodash.js
    val lodashJs = lodashDir.resolve("lodash.js")
    Files.write(lodashJs, 
      """export function capitalize(str) { 
        |  return str ? str.charAt(0).toUpperCase() + str.slice(1) : ''; 
        |}
        |export default { capitalize };""".stripMargin.getBytes(StandardCharsets.UTF_8))
    
    // First, test import map generation with new API
    val importMap = Map("lodash" -> "http://localhost:8080/node_modules/lodash/lodash.js")
    val resolver = ModuleResolver(importMap)
    val importMapJson = resolver.generateImportMap()
    println(s"Generated import map: $importMapJson")
    
    // Verify it contains lodash mapping
    assert(importMapJson.contains("lodash"), s"Import map should contain lodash: $importMapJson")
    
    // Now test with devServer but simpler JS that signals completion
    val testJs = tempDir.resolve("test.js")
    Files.write(testJs,
      """console.log('Import map test without actual import'); 
        |console.log('DevServer is running and serving content');
        |// Signal completion with an error  
        |throw new Error('COMPLETION_SIGNAL');""".stripMargin.getBytes(StandardCharsets.UTF_8))
    
    val config = SeleniumConfig(
      browser = BrowserConfig(
        browser = Browser.Chrome,
        headless = true
      ),
      moduleConfig = ModuleConfig(
        moduleKind = ModuleKind.ESModule,
        nodeModulesPath = Some(nodeModules),
        serverConfig = Server.Embedded(None)
      ),
      timeoutConfig = TimeoutConfig(
        script = 10.seconds,
        page = 10.seconds
      )
    )
    
    val env = new SeleniumJSEnv(config)
    val input = Seq(Input.ESModule(testJs))
    val runConfig = RunConfig()
    
    val run = env.start(input, runConfig)
    
    try {
      // Expect this to complete with an error (our completion signal)
      try {
        Await.result(run.future, 15.seconds)
        assert(false, "Expected script to complete with error signal")
      } catch {
        case ex: Exception if ex.getMessage.contains("JavaScript error") =>
          println("✓ Import map generation test passed (DevServer and ESM loading worked)")
        case ex: Exception =>
          println(s"✗ Unexpected error in import map test: ${ex.getMessage}")
          throw ex
      }
    } finally {
      run.close()
      // Cleanup
      Files.walk(tempDir).sorted(java.util.Comparator.reverseOrder()).forEach(Files.delete)
    }
  }
}