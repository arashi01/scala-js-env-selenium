inThisBuild(
  Seq(
    version := "2.0.0-SNAPSHOT",
    organization := "org.scala-js",
    scalaVersion := crossScalaVersions.value.head,
    crossScalaVersions := Seq("2.12.20", "2.13.17", "3.3.5"),
    homepage := Some(url("https://scala-js.org/")),
    licenses += ("BSD New", url("https://github.com/scala-js/scala-js-env-selenium/blob/main/LICENSE")),
    scmInfo := Some(ScmInfo(
      url("https://github.com/scala-js/scala-js-env-selenium"),
      "scm:git:git@github.com:scala-js/scala-js-env-selenium.git",
      Some("scm:git:git@github.com:scala-js/scala-js-env-selenium.git"))),
    semanticdbEnabled := true,
    semanticdbVersion := scalafixSemanticdb.revision,
    versionScheme := Some("semver-spec"),
  )
)

val dependencies = new {
  val `scala-collection-compat` = "org.scala-lang.modules" %% "scala-collection-compat" % "2.14.0"
  val `scalajs-js-envs` = "org.scala-js" %% "scalajs-js-envs" % "1.5.0"
  val `scalajs-js-envs-test-kit` = `scalajs-js-envs`.withName("scalajs-js-envs-test-kit")
  val `scala-js-plugin` = "org.scala-js" % "sbt-scalajs" % "1.20.1"
  val `selenium-java` = "org.seleniumhq.selenium" % "selenium-java" % "4.36.0"
  val `jsoniter-scala-core` = "com.github.plokhotnyuk.jsoniter-scala" %% "jsoniter-scala-core" % "2.38.3"
  val `jsoniter-scala-macros` = `jsoniter-scala-core`.withName("jsoniter-scala-macros")
  val `junit-interface` = "com.novocode" % "junit-interface" % "0.11"
  val undertow = "io.undertow" % "undertow-core" % "2.3.20.Final"
}

val `scalajs-env-selenium`: Project =
  project
    .settings(mimaSettings)
    .settings(compileSettings)
    .settings(publishSettings)
    .settings(testSettings)
    .settings(
      libraryDependencies ++= Seq(
        dependencies.`scala-collection-compat`,
        dependencies.`selenium-java`,
        dependencies.`scalajs-js-envs`,
        dependencies.undertow,
        dependencies.`scalajs-js-envs-test-kit` % Test,
        dependencies.`junit-interface` % Test,
      )
    )

val `sbt-selenium-env`: Project =
  project
    .enablePlugins(SbtPlugin)
    .dependsOn(`scalajs-env-selenium` % "compile->compile;test->test")
    .settings(compileSettings)
    .settings(testSettings)
    .settings(scriptedTestSettings)
    .settings(addSbtPlugin(dependencies.`scala-js-plugin`))
    .settings(
      libraryDependencies ++= List(
        dependencies.`jsoniter-scala-core`,
        dependencies.`jsoniter-scala-macros` % Provided,
        dependencies.`junit-interface` % Test,
      )
    )

val `scalajs-env-selenium-root` =
  project
    .in(file("."))
    .settings(publish / skip := true)
    .settings(crossScalaVersions := Nil)
    .aggregate(
      `scalajs-env-selenium`,
      `sbt-selenium-env`,
    )

def mimaSettings = Seq(
  mimaBinaryIssueFilters ++= BinaryIncompatibilities.SeleniumJSEnv,
  mimaFailOnNoPrevious := false,
  mimaPreviousArtifacts := {
    // Released versions - will be Set("2.0.0", "2.0.1", etc.) after releases
    val all: Set[String] = Set.empty
    // Exclusion predicates per Scala binary version
    // Example: Map("3" -> (_.startsWith("2.0."))) would exclude 2.0.x versions for Scala 3
    val exclusions: Map[String, String => Boolean] = Map.empty
    all
      .filterNot(exclusions.getOrElse(scalaBinaryVersion.value, _ => false))
      .map(v => organization.value %% name.value % v)
  }
)

def compileSettings = List(
  scalacOptions ++= {
    val sv = scalaVersion.value
    val wUnused = if (scalaVersion.value.startsWith("2.12.")) "-Ywarn-unused-import" else "-Wunused:imports"
    val source3 = if (!scalaVersion.value.startsWith("3.")) List(
      "-Xsource:3",
      "-Wconf:msg=access modifiers for `copy` method:s", // Disable warning for Scala 3 generated `copy` method visibility
    ) else Nil

    Seq(
      "-deprecation",
      "-feature",
      "-Xfatal-warnings",
      wUnused,
    ) ++ source3
  }
)

def testSettings = List(
  (Test / parallelExecution) := false, // The chrome driver seems to not deal with parallelism very well (#47).
  testOptions += Tests.Argument(TestFramework("com.novocode.junit.JUnitFramework"), "-v", "-a"),
)

def scriptedTestSettings = List(
  scriptedLaunchOpts ++= List(
    s"-Dplugin.version=${version.value}",
    s"-Dscalajs.version=${dependencies.`scala-js-plugin`}",
  ),
  scriptedBufferLog := false,
)

def publishSettings = List(
  publishMavenStyle := true,
  publishTo := {
    val nexus = "https://oss.sonatype.org/"
    if (isSnapshot.value)
      Some("snapshots" at nexus + "content/repositories/snapshots")
    else
      Some("releases" at nexus + "service/local/staging/deploy/maven2")
  },
  pomExtra := (
    <developers>
      <developer>
        <id>nicolasstucki</id>
        <name>Nicolas Stucki</name>
        <url>https://github.com/nicolasstucki/</url>
      </developer>
      <developer>
        <id>sjrd</id>
        <name>Sébastien Doeraene</name>
        <url>https://github.com/sjrd/</url>
      </developer>
      <developer>
        <id>gzm0</id>
        <name>Tobias Schlatter</name>
        <url>https://github.com/gzm0/</url>
      </developer>
      <developer>
        <id>arashi01</id>
        <name>Ali Rashid</name>
        <url>https://github.com/arashi01/</url>
      </developer>
    </developers>
    ),
  pomIncludeRepository := { _ => false },
)
