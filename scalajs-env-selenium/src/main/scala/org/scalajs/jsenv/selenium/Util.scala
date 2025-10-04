package org.scalajs.jsenv.selenium

/** Common internal utilities */
private[selenium] object Util {
  /** Escapes a string for safe inclusion inside a single-quoted JS string
    * that may be embedded in an HTML <script> tag.
    *
    * This covers:
    * - Standard JS string escapes (backslash, quotes, control chars)
    * - HTML/script breaking sequences like </script>, <!-- and -->
    */
  def escapeJs(s: String): String =
    s.replace("\\", "\\\\")
      .replace("'", "\\'")
      .replace("\"", "\\\"")
      .replace("\n", "\\n")
      .replace("\r", "\\r")
      .replace("\t", "\\t")
      .replace("\b", "\\b")
      .replace("\f", "\\f")
      // Ensure inline <script> tags are not broken by the content
      .replace("</", "<\\/")
      .replace("<!--", "\\x3C!--")
      .replace("-->", "--\\x3E")
}

