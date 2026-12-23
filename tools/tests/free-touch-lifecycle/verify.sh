#!/usr/bin/env bash
# Actual receiver/camera entrypoints against native-free fixtures. Never starts a game/socket.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
BASE=$(cd "$HERE/../../.." && pwd)
CLASSES=${1:?Pass freshly compiled API/core/common classes}
DEPENDENCIES=${2:?Pass the offline dependency classpath}
OUT=${3:-$BASE/build/free-touch-lifecycle-check}
mkdir -p "$OUT/classes"
find "$HERE/stubs" "$HERE/src" -name '*.java' | sort > "$OUT/sources.txt"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -proc:none -source 21 -target 21 -encoding UTF-8 -cp "$CLASSES:$DEPENDENCIES" -d "$OUT/classes" @"$OUT/sources.txt" "$BASE/minecraft-common/src/main/java/dev/expertbridge/client/ClientAvatarFreeTouchInput.java" "$BASE/minecraft-common/src/main/java/dev/expertbridge/client/ClientCameras.java"
java -XX:-UsePerfData -ea -cp "$OUT/classes:$CLASSES:$DEPENDENCIES" dev.expertbridge.client.FreeTouchLifecycleProbe
