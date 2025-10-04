package org.scalajs.jsenv.selenium.plugin

import com.github.plokhotnyuk.jsoniter_scala.core.*
import com.github.plokhotnyuk.jsoniter_scala.macros.*
import sbt.*
import sbt.util.Logger

import java.nio.file.{Files, Path}
import scala.collection.mutable
import scala.util.{Try, Using}

/** Best-effort Node.js module discovery and import map generation for sbt builds.
 *
 * The plugin inspects `node_modules` to produce stable import maps that favour
 * browser-friendly module resolutions while. We keep all the dirty parsing logic
 * here to avoid bloating the core runtime.
 */
object NodeModuleDiscovery {

  // Package.json representations covering the common permutations we support
  private case class BasicPackage(name: Option[String],
                                  module: Option[String],
                                  main: Option[String])

  private implicit val codecBasicPackage: JsonValueCodec[BasicPackage] = JsonCodecMaker.make

  private case class PackageWithStringExports(name: Option[String],
                                              module: Option[String],
                                              main: Option[String],
                                              exports: Option[String])

  private implicit val codecPackageWithStringExports: JsonValueCodec[PackageWithStringExports] = JsonCodecMaker.make

  private case class PackageWithFlatExports(name: Option[String],
                                            module: Option[String],
                                            main: Option[String],
                                            exports: Option[Map[String, String]])

  private implicit val codecPackageWithFlatExports: JsonValueCodec[PackageWithFlatExports] = JsonCodecMaker.make

  // JSON ADTs for parsing `exports` robustly (string | object | array of fallbacks)
  private sealed trait ExportNode

  private case class ExportString(value: String) extends ExportNode

  private case class ExportObject(fields: Map[String, ExportNode]) extends ExportNode

  private case class ExportArray(values: List[ExportNode]) extends ExportNode

  // Codec for ExportNode that supports string, object, and array
  private implicit val codecExportNode: JsonValueCodec[ExportNode] = new JsonValueCodec[ExportNode] {
    override def nullValue: ExportNode = ExportObject(Map.empty)

    override def decodeValue(in: JsonReader, default: ExportNode): ExportNode = {
      in.nextToken() match {
        case '"' =>
          in.rollbackToken()
          ExportString(in.readString(null))
        case '{' =>
          val b = Map.newBuilder[String, ExportNode]
          if (!in.isNextToken('}')) {
            in.rollbackToken()
            var continue = true
            // while-loop retained for streaming JSON performance
            while (continue) {
              val key = in.readKeyAsString()
              val v = decodeValue(in, default)
              b += ((key, v))
              if (!in.isNextToken(',')) {
                if (!in.isCurrentToken('}')) in.objectEndOrCommaError()
                continue = false
              }
            }
          }
          ExportObject(b.result())
        case '[' =>
          val lb = List.newBuilder[ExportNode]
          if (!in.isNextToken(']')) {
            in.rollbackToken()
            var continue = true
            // while-loop retained for streaming JSON performance
            while (continue) {
              lb += decodeValue(in, default)
              if (!in.isNextToken(',')) {
                if (!in.isCurrentToken(']')) in.arrayEndOrCommaError()
                continue = false
              }
            }
          }
          ExportArray(lb.result())
        case 'n' =>
          in.readNullOrError(default, "expected string, object or array for exports")
        case _ =>
          in.decodeError("expected string, object or array for exports")
      }
    }

    override def encodeValue(x: ExportNode, out: JsonWriter): Unit = x match {
      case ExportString(v) => out.writeVal(v)
      case ExportObject(fields) =>
        out.writeObjectStart()
        fields.foreach { case (k, v) =>
          out.writeKey(k)
          encodeValue(v, out)
        }
        out.writeObjectEnd()
      case ExportArray(values) =>
        out.writeArrayStart()
        var i = 0
        // while-loop retained for streaming JSON performance
        while (i < values.size) {
          encodeValue(values(i), out)
          i += 1
        }
        out.writeArrayEnd()
    }
  }

  // Full package model that includes complex `exports`
  private case class ComplexPackage(name: Option[String],
                                    module: Option[String],
                                    main: Option[String],
                                    exports: Option[ExportNode])

  private implicit val codecComplexPackage: JsonValueCodec[ComplexPackage] = JsonCodecMaker.make

  // Resolved package descriptor
  private case class ResolvedPackage(name: String,
                                     directory: Path,
                                     mainFile: Path,
                                     exports: Map[String, Path])

  private val packageCache = mutable.Map.empty[Path, ResolvedPackage]

  /** Generate an import map with relative paths resolved against the provided node_modules directory. */
  def generateImportMap(nodeModulesPath: Option[File], log: Logger): Map[String, String] = {
    nodeModulesPath match {
      case Some(nodeModules) if nodeModules.exists() =>
        log.info(s"Scanning node_modules at: ${nodeModules.getAbsolutePath}")
        val rootPath = nodeModules.toPath
        val packages = discoverPackages(rootPath, log)
        val imports = mutable.LinkedHashMap.empty[String, String]

        packages.foreach { pkg =>
          // Main export - always use the resolved main file
          imports(pkg.name) = pathToRelative(pkg.mainFile, rootPath)

          // Subpath exports with proper slash handling
          pkg.exports.foreach { case (subpath, target) =>
            val key = if (subpath == ".") {
              pkg.name // This would duplicate main, but we'll handle that
            } else {
              // Ensure proper slash between package name and subpath
              val cleanSubpath = subpath.stripPrefix("./")
              if (cleanSubpath.nonEmpty) s"${pkg.name}/$cleanSubpath" else pkg.name
            }
            // Only add if different from main entry
            val targetPath = pathToRelative(target, rootPath)
            if (key != pkg.name || targetPath != imports.getOrElse(pkg.name, "")) {
              imports(key) = targetPath
            }
          }
        }

        imports.toMap
      case Some(nodeModules) =>
        log.warn(s"Node modules directory does not exist: ${nodeModules.getAbsolutePath}")
        Map.empty
      case None =>
        log.debug("No node_modules directory specified")
        Map.empty
    }
  }

  private def discoverPackages(root: Path, log: Logger): Seq[ResolvedPackage] = {
    if (!Files.isDirectory(root)) return Seq.empty
    val packages = mutable.ArrayBuffer[ResolvedPackage]()

    def logFailure(target: Path, cause: Throwable): Unit =
      log.debug(s"Unable to scan ${target.toAbsolutePath}: ${cause.getMessage}")

    Try {
      Using.resource(Files.list(root)) { stream =>
        stream.forEach { child =>
          if (Files.isDirectory(child)) {
            val name = child.getFileName.toString
            if (name.startsWith("@")) {
              Try {
                Using.resource(Files.list(child)) { scopeStream =>
                  scopeStream.forEach { scopedPkg =>
                    if (Files.isDirectory(scopedPkg)) {
                      loadPackage(scopedPkg).foreach(packages += _)
                    }
                  }
                }
              }.recover { case t => logFailure(child, t) }
            } else if (!name.startsWith(".")) {
              loadPackage(child).foreach(packages += _)
            }
          }
        }
      }
    }.recover { case t => logFailure(root, t) }

    packages.toSeq
  }

  private def loadPackage(dir: Path): Option[ResolvedPackage] = {
    packageCache.synchronized {
      packageCache.get(dir).orElse {
        val pkgFile = dir.resolve("package.json")
        if (!Files.exists(pkgFile)) None
        else {
          Try {
            val jsonStr = Files.readString(pkgFile)

            // Enhanced parsing with fallback strategy - but only if JSON is valid
            parsePackageJson(dir, jsonStr) match {
              case Some((name, mainFile, exports)) =>
                val pkg = ResolvedPackage(name, dir, mainFile, exports)
                packageCache.update(dir, pkg)
                Some(pkg)
              case None =>
                None // Malformed JSON should be ignored
            }
          }.recover {
            case _ => None // Any file reading errors should also be ignored
          }.get
        }
      }
    }
  }

  private def parsePackageJson(dir: Path, jsonStr: String): Option[(String, Path, Map[String, Path])] = {
    // Try different parsing strategies in order of complexity

    // 1. Check if this is a complex exports case first (contains `exports` that isn't a simple string/flat map)
    if (jsonStr.contains("\"exports\"")) {
      Try {
        parseComplexExports(dir, jsonStr)
      }.toOption.foreach(result => return Some(result))
    }

    // 2. Try simple flat exports
    Try {
      val pkg = readFromString[PackageWithFlatExports](jsonStr)
      val name = pkg.name.getOrElse(dir.getFileName.toString)
      val mainFile = resolveMainFile(dir, pkg.module, pkg.main, None)
      val exports = pkg.exports.getOrElse(Map.empty).map { case (k, v) =>
        k -> dir.resolve(v.stripPrefix("./").replace('\\', '/'))
      }.filter { case (_, path) => Files.exists(path) }
      (name, mainFile, exports)
    }.toOption.foreach(result => return Some(result))

    // 3. Try string exports
    Try {
      val pkg = readFromString[PackageWithStringExports](jsonStr)
      val name = pkg.name.getOrElse(dir.getFileName.toString)
      val mainFile = resolveMainFile(dir, pkg.module, pkg.main, pkg.exports)
      val exports = pkg.exports match {
        case Some(s) =>
          val exportPath = dir.resolve(s.stripPrefix("./").replace('\\', '/'))
          if (Files.exists(exportPath)) Map("." -> exportPath) else Map.empty[String, Path]
        case None => Map.empty[String, Path]
      }
      (name, mainFile, exports)
    }.toOption.foreach(result => return Some(result))

    // 4. Basic package without exports
    Try {
      val pkg = readFromString[BasicPackage](jsonStr)
      val name = pkg.name.getOrElse(dir.getFileName.toString)
      val mainFile = resolveMainFile(dir, pkg.module, pkg.main, None)
      (name, mainFile, Map.empty[String, Path])
    }.toOption.foreach(result => return Some(result))

    // 5. If all parsing attempts fail, return None (malformed JSON should be ignored)
    None
  }

  private def parseComplexExports(dir: Path, jsonStr: String): (String, Path, Map[String, Path]) = {
    // Parse the package.json with a codec that understands complex `exports`
    val pkg = readFromString[ComplexPackage](jsonStr)
    val name = pkg.name.getOrElse(dir.getFileName.toString)
    val module = pkg.module
    val main = pkg.main

    val exportsMap: Map[String, Path] = pkg.exports
      .map(exp => flattenExports(dir, exp))
      .getOrElse(Map.empty)

    val mainFile = resolveMainFileWithExports(dir, module, main, exportsMap)
    (name, mainFile, exportsMap)
  }

  private val conditionPreference: Seq[String] = Seq(
    // Prefer browser-friendly ESM first
    "browser",
    "import",
    "default",
    // Other common conditions as fallbacks
    "module",
    "node",
    "require"
  )

  // Flatten an ExportNode at the root `exports` into subpath -> Path
  private def flattenExports(dir: Path, node: ExportNode): Map[String, Path] = node match {
    case ExportString(v) =>
      val normalizedPath = v.stripPrefix("./").replace('\\', '/')
      val p = dir.resolve(normalizedPath)
      if (Files.exists(p)) Map("." -> p) else Map.empty
    case ExportArray(values) =>
      // Iterate fallbacks until one works for '.'
      values.iterator.map(n => flattenExports(dir, n).get(".")).collectFirst { case Some(p) => Map("." -> p) }.getOrElse(Map.empty)
    case ExportObject(fields) =>
      val (subpaths, others) = fields.partition { case (k, _) => k == "." || k.startsWith("./") }
      if (subpaths.nonEmpty) {
        subpaths.flatMap { case (k, v) =>
          selectPath(dir, v).map { p => (k, p) }
        }.toMap
      } else {
        // Treat as conditional export for '.'
        selectPath(dir, ExportObject(others)).map(p => Map("." -> p)).getOrElse(Map.empty)
      }
  }

  // Select the best path from an ExportNode according to condition preference and existence
  private def selectPath(dir: Path, node: ExportNode): Option[Path] = node match {
    case ExportString(v) =>
      val normalizedPath = v.stripPrefix("./").replace('\\', '/')
      val p = dir.resolve(normalizedPath)
      Some(p).filter(Files.exists(_))
    case ExportArray(values) =>
      values.view.flatMap(n => selectPath(dir, n)).headOption
    case ExportObject(fields) =>
      // If object has condition keys, try by preference; conditions can be nested
      // 1) Try preferred conditions
      conditionPreference.view
        .flatMap(k => fields.get(k).flatMap(n => selectPath(dir, n)))
        .headOption
        // 2) Else, try any entry in order until we find an existing path
        .orElse {
          fields.view.flatMap { case (_, v) => selectPath(dir, v) }.headOption
        }
  }

  private def resolveMainFile(dir: Path, module: Option[String], main: Option[String], exports: Option[String]): Path = {
    // Priority: exports > module > main > index.js
    val candidates = Seq(
      exports.map(s => dir.resolve(s.stripPrefix("./").replace('\\', '/'))),
      module.map(s => dir.resolve(s.stripPrefix("./").replace('\\', '/'))),
      main.map(s => dir.resolve(s.stripPrefix("./").replace('\\', '/')))
    ).flatten :+ dir.resolve("index.js")

    candidates.find(Files.exists(_)).getOrElse(dir.resolve("index.js"))
  }

  private def resolveMainFileWithExports(dir: Path, module: Option[String], main: Option[String], exports: Map[String, Path]): Path = {
    // Check if exports has a "." entry first
    exports.get(".").filter(Files.exists(_)).getOrElse {
      resolveMainFile(dir, module, main, None)
    }
  }

  private def pathToRelative(path: Path, root: Path): String = {
    val relative = root.relativize(path).toString.replace('\\', '/')
    s"node_modules/$relative"
  }
}
