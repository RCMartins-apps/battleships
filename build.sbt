import org.scalajs.linker.interface.ModuleKind

ThisBuild / scalaVersion := "3.3.7"
ThisBuild / organization := "pt.rmartins.battleships"

lazy val sharedSettings = Seq(
  Compile / unmanagedSourceDirectories += file("shared/src/main/scala").getCanonicalFile,
  Test / sourceGenerators += Def.task {
    val dest = (Test / sourceManaged).value / "Fixtures.scala"
    val puzzle = IO.read(file("docs/migration/fixtures/submarine.json"))
    IO.write(
      dest,
      "package pt.rmartins.battleships\nobject Fixtures { val puzzle = \"\"\"" + puzzle + "\"\"\" }"
    )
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
lazy val server = project
  .dependsOn(sharedJVM)
  .settings(
    // Keep the entire Netty transport on the patched 4.2 line.
    dependencyOverrides ++= Seq(
      "codec-http",
      "handler-proxy",
      "transport-native-epoll",
      "transport-native-kqueue"
    ).map(m => "io.netty" % ("netty-" + m) % "4.2.22.Final"),
    libraryDependencies ++= Seq(
      "dev.zio" %% "zio-http" % "3.12.1" exclude ("io.netty", "netty-pkitesting"),
      "dev.zio" %% "zio-test-sbt" % "2.1.21" % Test
    ),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework")
  )
lazy val client = project
  .enablePlugins(ScalaJSPlugin)
  .dependsOn(sharedJS)
  .settings(
    libraryDependencies += "com.raquo" %%% "laminar" % "17.2.1",
    scalaJSUseMainModuleInitializer := true,
    scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.ESModule)),
    Compile / fullLinkJS / scalaJSLinkerOutputDirectory := file("web/optimized").getCanonicalFile,
    Compile / fastLinkJS / scalaJSLinkerOutputDirectory := file("web/generated").getCanonicalFile
  )
lazy val root = project.in(file(".")).aggregate(sharedJVM, sharedJS, server, client)

lazy val stageServer = taskKey[File]("Stage server and runtime jars")
server / stageServer := {
  val jars = (server / Runtime / fullClasspathAsJars).value.files
  val out = (server / target).value / "stage" / "lib"
  require(jars.forall(_.isFile) && jars.map(_.getName).distinct.size == jars.size)
  IO.delete(out)
  IO.createDirectory(out)
  jars.foreach(jar => IO.copyFile(jar, out / jar.getName))
  out
}
