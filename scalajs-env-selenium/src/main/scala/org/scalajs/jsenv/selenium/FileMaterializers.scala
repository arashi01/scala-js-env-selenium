package org.scalajs.jsenv.selenium

import java.net.*
import java.nio.file.*
import java.util
import java.util.concurrent.atomic.AtomicReference

import scala.util.Try

private[selenium] sealed abstract class FileMaterializer {
  private val tmpSuffixRE = """[a-zA-Z0-9-_.]*$""".r

  private[this] val tmpFilesRef = new AtomicReference[List[Path]](Nil)

  def materialize(path: Path): URL = {
    val tmp = newTmp(path.toString)
    Files.copy(path, tmp, StandardCopyOption.REPLACE_EXISTING)
    toURL(tmp)
  }

  final def materialize(name: String, content: String): URL = {
    val tmp = newTmp(name)
    Files.write(tmp, util.Arrays.asList(content))
    toURL(tmp)
  }

  final def close(): Unit = {
    val filesToDelete = tmpFilesRef.getAndSet(Nil)
    filesToDelete.foreach(f => Try(Files.delete(f)))
  }

  private def newTmp(path: String): Path = {
    val suffix = tmpSuffixRE.findFirstIn(path).orNull
    val p = createTmp(suffix)
    tmpFilesRef.updateAndGet(current => p :: current)
    p
  }

  protected def createTmp(suffix: String): Path
  protected def toURL(file: Path): URL
}


/** materialises virtual files in a temp directory (uses file:// schema). */
private class TempDirFileMaterializer extends FileMaterializer {
  override def materialize(path: Path): URL = {
    try {
      path.toFile.toURI.toURL
    } catch {
      case _: UnsupportedOperationException =>
        super.materialize(path)
    }
  }

  protected def createTmp(suffix: String): Path = Files.createTempFile(null, suffix)
  protected def toURL(file: Path): URL = file.toUri.toURL
}

private class ServerDirFileMaterializer(contentDir: Path, webRoot: URL) extends FileMaterializer {
  Files.createDirectories(contentDir)

  protected def createTmp(suffix: String): Path =
    Files.createTempFile(contentDir, null, suffix)

  protected def toURL(file: Path): URL = {
    val rel = contentDir.relativize(file)
    assert(!rel.isAbsolute)
    val nameURI = new URI(null, null, rel.toString, null)
    webRoot.toURI.resolve(nameURI).toURL
  }
}
