#!/usr/bin/env bash
# Offline receiver regression. Requires freshly compiled API/core classes and a
# dependency classpath containing Gson. Never starts Minecraft/OpenAL or sockets.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
BASE=$(cd "$HERE/../../.." && pwd)
CORE_CLASSES=${1:?Pass freshly compiled API/core classes}
DEPENDENCIES=${2:?Pass the dependency classpath (including Gson)}
OUT=${3:-$BASE/build/media-lifecycle-check}
mkdir -p "$OUT/classes"
find "$HERE/stubs" "$HERE/src" -name '*.java' | sort > "$OUT/sources.txt"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -proc:none -source 21 -target 21 -encoding UTF-8 -cp "$CORE_CLASSES:$DEPENDENCIES" -d "$OUT/classes" @"$OUT/sources.txt" "$BASE/minecraft-common/src/main/java/dev/expertbridge/client/ClientSceneMedia.java"
java -XX:-UsePerfData -ea -Dbridge.media.fixtures="$HERE/fixtures" -cp "$OUT/classes:$CORE_CLASSES:$DEPENDENCIES" dev.expertbridge.client.ClientSceneMediaLifecycleProbe
