package org.scalajs.jsenv.selenium

/** Import map resolver that can generate import maps with runtime server URLs.
 *
 * @param importMap Pre-computed import map from build time (module -> relative path)
 */
private[selenium] final case class ModuleResolver(importMap: Map[String, String]) {

  /** Generate import map JSON with the given server URL */
  def generateImportMap(serverUrl: String): String = {
    if (importMap.isEmpty) {
      """{"imports":{}}"""
    } else {
      val imports = importMap.map { case (spec, relativePath) =>
        // Convert relative paths to full URLs with the runtime server
        val fullUrl = if (relativePath.startsWith("http")) {
          relativePath // Already a full URL
        } else {
          val cleanPath = relativePath.stripPrefix("./").stripPrefix("/")
          s"$serverUrl/$cleanPath"
        }
        s""""${Util.escapeJs(spec)}":"${Util.escapeJs(fullUrl)}""""
      }.mkString(",")
      s"""{"imports":{$imports}}"""
    }
  }

  /** Generate import map JSON (for backwards compatibility - uses default server) */
  def generateImportMap(): String = generateImportMap("http://localhost:8080")
}

private[selenium] object ModuleResolver {

  /** Create a ModuleResolver from a Map of module specifiers to URLs/paths */
  def apply(importMap: Map[String, String]): ModuleResolver = {
    new ModuleResolver(importMap)
  }

  /** Create an empty ModuleResolver */
  def empty: ModuleResolver = ModuleResolver(Map.empty)
}
