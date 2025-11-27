package org.scalajs.jsenv.selenium.plugin

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime

import scala.collection.JavaConverters._
import scala.collection.immutable.ListMap
import scala.collection.mutable
import scala.util.Try
import scala.util.Using
import scala.util.control.NonFatal

import sbt.*
import sbt.util.Logger

/** Best-effort Node.js module discovery and import map generation for sbt builds.
 *
 * The plugin inspects `node_modules` to produce stable import maps that favour
 * browser-friendly module resolutions. We keep all the dirty parsing logic
 * here.
 */
object NodeModuleDiscovery {

  // Resolved package descriptor
  private case class ResolvedPackage(name: String,
                                     directory: Path,
                                     mainFile: Path,
                                     exports: ListMap[String, Path])

  private case class CacheEntry(lastModified: FileTime, result: Option[ResolvedPackage])

  private val packageCache = mutable.Map.empty[Path, CacheEntry]

  /** Generate an import map with relative paths resolved against the provided node_modules directories. */
  def generateImportMap(nodeModulesPaths: List[File], log: Logger): Map[String, String] = {
    val (existing, missing) = nodeModulesPaths.partition(dir => dir.isDirectory)

    missing.foreach { dir =>
      log.warn(s"Node modules directory does not exist: ${dir.getAbsolutePath}")
    }

    if (existing.isEmpty) {
      log.debug("No node_modules directories discovered")
      Map.empty
    } else {
      val imports = mutable.LinkedHashMap.empty[String, String]

      existing.foreach { nodeModules =>
        log.debug(s"Scanning node_modules at: ${nodeModules.getAbsolutePath}")
        val rootPath = nodeModules.toPath
        val packages = discoverPackages(rootPath, log)

        packages.foreach { pkg =>
          val mainPath = pathToRelative(pkg.mainFile, rootPath)
          imports.getOrElseUpdate(pkg.name, mainPath)

          pkg.exports.foreach { case (subpath, target) =>
            val key = normalizeImportKey(pkg.name, subpath)
            val targetPath = pathToRelative(target, rootPath)
            imports.getOrElseUpdate(key, targetPath)
          }
        }
      }

      imports.toMap
    }
  }

  private def discoverPackages(root: Path, log: Logger): Seq[ResolvedPackage] = {
    if (!Files.isDirectory(root)) return Seq.empty

    listDirectories(root, log).flatMap { child =>
      val name = child.getFileName.toString
      if (name.startsWith("@")) {
        listDirectories(child, log).flatMap(loadPackage(_, log))
      } else if (!name.startsWith(".")) {
        loadPackage(child, log).toSeq
      } else {
        Seq.empty
      }
    }
  }

  private def listDirectories(root: Path, log: Logger): Seq[Path] = {
    Try {
      Using.resource(Files.list(root)) { stream =>
        stream.iterator().asScala.filter(Files.isDirectory(_)).toList
      }
    }.recover { case NonFatal(t) =>
      log.debug(s"Unable to scan ${root.toAbsolutePath}: ${t.getMessage}")
      Seq.empty
    }.get
  }

  private def loadPackage(dir: Path, log: Logger): Option[ResolvedPackage] = {
    val pkgFile = dir.resolve("package.json")
    if (!Files.exists(pkgFile)) return None

    val lastModified = Files.getLastModifiedTime(pkgFile)

    packageCache.synchronized {
      packageCache.get(dir) match {
        case Some(CacheEntry(ts, cached)) if ts == lastModified =>
          cached
        case _ =>
          val result = parsePackage(dir, pkgFile, log)
          packageCache.update(dir, CacheEntry(lastModified, result))
          result
      }
    }
  }

  private def parsePackage(dir: Path, pkgFile: Path, log: Logger): Option[ResolvedPackage] = {
    Try {
      val jsonStr = Files.readString(pkgFile)
      ujson.read(jsonStr)
    } match {
      case scala.util.Failure(t) =>
        log.warn(s"Skipping ${dir.toAbsolutePath}: invalid package.json (${t.getMessage})")
        None
      case scala.util.Success(json) =>
        json.objOpt match {
          case None =>
            log.warn(s"Skipping ${dir.toAbsolutePath}: package.json is not a JSON object")
            None
          case Some(obj) =>
            val fields = obj.value
            val name = fields.get("name").flatMap(_.strOpt).filter(_.nonEmpty).getOrElse(dir.getFileName.toString)
            val moduleField = fields.get("module").flatMap(_.strOpt)
            val mainField = fields.get("main").flatMap(_.strOpt)
            val exports = fields.get("exports").map(flattenExports(dir, _)).getOrElse(ListMap.empty)
            val mainFile = resolveMainFile(dir, moduleField, mainField, exports)
            Some(ResolvedPackage(name, dir, mainFile, exports))
        }
    }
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

  private def flattenExports(dir: Path, value: ujson.Value): ListMap[String, Path] = value match {
    case ujson.Str(path) =>
      pathFor(dir, path).map(p => ListMap("." -> p)).getOrElse(ListMap.empty)
    case ujson.Arr(values) =>
      firstOption(values.iterator.map(v => flattenExports(dir, v).get("."))).flatten
        .map(path => ListMap("." -> path))
        .getOrElse(ListMap.empty)
    case obj: ujson.Obj =>
      val subBuilder = Vector.newBuilder[(String, ujson.Value)]
      val conditionalBuilder = Vector.newBuilder[(String, ujson.Value)]

      obj.value.iterator.foreach { entry =>
        val (key, v) = entry
        if (key == "." || key.startsWith("./")) subBuilder += ((key, v))
        else conditionalBuilder += ((key, v))
      }

      val resolvedSubPaths = subBuilder.result().foldLeft(ListMap.empty[String, Path]) { case (acc, (key, v)) =>
        val normalizedKey = if (key == ".") "." else key
        resolveExportTarget(dir, v) match {
          case Some(path) => acc + (normalizedKey -> path)
          case None       => acc
        }
      }

      val conditional = conditionalBuilder.result()

      if (resolvedSubPaths.nonEmpty || conditional.isEmpty) {
        resolvedSubPaths
      } else {
        val conditionalObj = ujson.Obj.from(conditional)
        resolveExportTarget(dir, conditionalObj).map(path => ListMap("." -> path)).getOrElse(ListMap.empty)
      }
    case _ => ListMap.empty
  }

  private def resolveExportTarget(dir: Path, value: ujson.Value): Option[Path] = value match {
    case ujson.Str(path) => pathFor(dir, path)
    case ujson.Arr(values) => firstOption(values.iterator.flatMap(v => resolveExportTarget(dir, v)))
    case obj: ujson.Obj =>
      firstOption(conditionPreference.iterator.flatMap { cond =>
        obj.value.get(cond).flatMap(v => resolveExportTarget(dir, v))
      }).orElse(firstOption(obj.value.iterator.flatMap { case (_, v) => resolveExportTarget(dir, v) }))
    case _ => None
  }

  private def resolveMainFile(dir: Path,
                              module: Option[String],
                              main: Option[String],
                              exports: ListMap[String, Path]): Path = {
    exports.get(".")
      .orElse(module.flatMap(pathFor(dir, _)))
      .orElse(main.flatMap(pathFor(dir, _)))
      .getOrElse(dir.resolve("index.js"))
  }

  private def pathFor(dir: Path, raw: String): Option[Path] = {
    val normalized = normalizePath(raw)
    val candidate = if (normalized.isEmpty) dir else dir.resolve(normalized)
    Some(candidate).filter(Files.exists(_))
  }

  private def normalizeImportKey(pkgName: String, subpath: String): String = {
    if (subpath == ".") pkgName
    else {
      val clean = subpath.stripPrefix("./")
      if (clean.nonEmpty) s"$pkgName/$clean" else pkgName
    }
  }

  private def normalizePath(raw: String): String = raw.stripPrefix("./").replace('\\', '/')

  private def firstOption[T](iterator: Iterator[T]): Option[T] =
    if (iterator.hasNext) Some(iterator.next()) else None

  private def pathToRelative(path: Path, root: Path): String = {
    val relative = root.relativize(path).toString.replace('\\', '/')
    s"node_modules/$relative"
  }
}
