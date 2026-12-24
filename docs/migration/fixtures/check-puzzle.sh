#!/usr/bin/env bash
# Run from the checkout with Java 11 and sbt. Only compile legacy model sources.
set -eu
root=$(git rev-parse --show-toplevel)
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
cd "$dir"
mkdir project
echo 'sbt.version=1.6.2' > project/build.properties
model=shared/src/main/scala/pt/rmartins/battleships/shared/model
git -C "$root" archive 2f0017ea964e76beddd5dd779946c1acd61a472a "$model/game" "$model/utils" > model.tar
tar xf model.tar
cat > build.sbt <<'SBT'
scalaVersion := "2.13.8"
Compile / unmanagedSourceDirectories += baseDirectory.value / "shared"
libraryDependencies ++= Seq(
  "com.avsystem.commons" %% "commons-core" % "2.2.9",
  "dev.zio" %% "zio-json" % "0.1.5"
)
SBT
cp "$root/docs/migration/fixtures/CheckPuzzle.scala" .
cp "$root/docs/migration/fixtures/submarine.json" .
"${SBT:-sbt}" 'runMain CheckPuzzle'
