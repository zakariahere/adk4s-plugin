// Every Scala snippet the adk4s skills quote lives here, between `// snip:start <name>` and `// snip:end`, and
// scripts/snippets.mjs copies it into the Markdown. CI publishes adk4s locally, then compiles and tests this
// project on Scala 3 and 2.13, so a skill can never teach an API the library does not have.

val Scala213 = "2.13.18"
val Scala3   = "3.3.8"

val adk4s  = "0.1.0-SNAPSHOT"
val otel4s = "1.2.0"

ThisBuild / scalaVersion       := Scala3
ThisBuild / crossScalaVersions := Seq(Scala3, Scala213)

lazy val verify = project
  .in(file("."))
  .settings(
    name := "adk4s-snippets",
    scalacOptions ++= Seq("-deprecation", "-feature", "-Wunused:imports"),
    libraryDependencies ++= Seq(
      "io.github.zakariahere" %% "adk4s-core"      % adk4s,
      "io.github.zakariahere" %% "adk4s-openai"    % adk4s,
      "io.github.zakariahere" %% "adk4s-mcp"       % adk4s,
      "org.typelevel"         %% "otel4s-oteljava" % otel4s,
      "io.opentelemetry"       % "opentelemetry-sdk-extension-autoconfigure" % "1.68.0",
      "io.github.zakariahere" %% "adk4s-testkit"           % adk4s  % Test,
      "org.typelevel"         %% "munit-cats-effect"       % "2.2.1" % Test,
      "org.typelevel"         %% "otel4s-oteljava-testkit" % otel4s  % Test,
      "org.slf4j"              % "slf4j-nop"               % "1.7.36" % Test
    ),
    // Claude goes through anthropic4s, which is Scala 2.13 only: its snippet lives in src/main/scala-2.13.
    libraryDependencies ++= {
      if (scalaBinaryVersion.value == "2.13") Seq("io.github.zakariahere" %% "adk4s-anthropic" % adk4s) else Nil
    }
  )
