// adk4s is not on Maven Central yet: clone https://github.com/zakariahere/adk4s and run `sbt +publishLocal` once.
val adk4sVersion = "0.1.0-SNAPSHOT"

ThisBuild / scalaVersion := "3.3.8"

lazy val root = (project in file("."))
  .settings(
    name := "my-agent",
    scalacOptions ++= Seq("-deprecation", "-feature", "-Wunused:all"),
    libraryDependencies ++= Seq(
      "io.github.zakariahere" %% "adk4s-core"        % adk4sVersion,
      "io.github.zakariahere" %% "adk4s-openai"      % adk4sVersion,
      "org.slf4j"              % "slf4j-nop"         % "1.7.36",
      "io.github.zakariahere" %% "adk4s-testkit"     % adk4sVersion % Test,
      "org.typelevel"         %% "munit-cats-effect" % "2.2.1"      % Test
    ),
    run / fork         := true,
    run / connectInput := true,
    Compile / mainClass := Some("myagent.Main")
  )
