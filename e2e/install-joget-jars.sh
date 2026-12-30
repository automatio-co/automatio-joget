#!/usr/bin/env bash
# Joget's Maven repository needs a login, but every installation holds the jars this plugin compiles against.
# Usage: e2e/install-joget-jars.sh <folder with wflow-core-<version>.jar>   prints the version
set -euo pipefail
version=$(basename "$1"/wflow-core-[0-9]*.jar .jar)
version=${version#wflow-core-}
for name in wflow-core wflow-commons wflow-plugin-base wflow-wfengine json; do
    jar=$(ls "$1/$name"-[0-9]*.jar | head -1)
    mvn -q -B org.apache.maven.plugins:maven-install-plugin:3.1.2:install-file "-Dfile=$jar" -DgroupId=org.joget \
        "-DartifactId=$name" "-Dversion=$version" -Dpackaging=jar -DgeneratePom=true >&2
done
echo "$version"
