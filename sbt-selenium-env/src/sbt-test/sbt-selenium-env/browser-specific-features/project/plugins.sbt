addSbtPlugin("org.scala-js" % "sbt-selenium-env" % sys.props.getOrElse("plugin.version", sys.error("'plugin.version' environment not set")))
