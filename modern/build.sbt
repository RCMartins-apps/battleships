import org.scalajs.linker.interface.ModuleKind

ThisBuild / scalaVersion := "3.3.7"
ThisBuild / organization := "pt.rmartins.battleships"

lazy val sharedSettings = Seq(
  Compile / unmanagedSourceDirectories += file("shared/src/main/scala").getCanonicalFile,
  Test / sourceGenerators += Def.task {
    val dest = (Test / sourceManaged).value / "Fixtures.scala"
    val puzzle = IO.read(file("../docs/migration/fixtures/submarine.json"))
    IO.write(dest, "package pt.rmartins.battleships\nobject Fixtures { val puzzle = \"\"\"" + puzzle + "\"\"\" }")
    Seq(dest)
  }.taskValue,
  Test / unmanagedSourceDirectories += file("shared/src/test/scala").getCanonicalFile,
  libraryDependencies ++= Seq(
    "dev.zio" %%% "zio-json" % "0.7.44",
    "org.scalameta" %%% "munit" % "1.2.1" % Test
  )
)
lazy val sharedJVM = project.settings(sharedSettings)
lazy val sharedJS = project.enablePlugins(ScalaJSPlugin).settings(sharedSettings)
lazy val server = project.dependsOn(sharedJVM).settings(
  libraryDependencies ++= Seq(
    "dev.zio" %% "zio-http" % "3.5.1",
    "dev.zio" %% "zio-test-sbt" % "2.1.21" % Test
  ),
  testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework")
)
lazy val client = project.enablePlugins(ScalaJSPlugin).dependsOn(sharedJS).settings(
  libraryDependencies += "com.raquo" %%% "laminar" % "17.2.1",
  scalaJSUseMainModuleInitializer := true,
  scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.ESModule)),
  Compile / fastLinkJS / scalaJSLinkerOutputDirectory := file("web/generated").getCanonicalFile
)
lazy val root = project.in(file(".")).aggregate(sharedJVM, sharedJS, server, client)
