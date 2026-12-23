#!/usr/bin/env bash
# Actual avatar registry/receiver probes. Never starts a game/native/socket runtime.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
BASE=$(cd "$HERE/../../.." && pwd)
CLASSES=${1:?Pass compiled API/core/common classes}
DEPENDENCIES=${2:?Pass pure offline Gson and JOML jars only}
OUT=${3:?Pass isolated output directory}
LOVS=${4:?Pass LovsPlayer consumer source checkout}
mkdir -p "$OUT/classes"
python3 "$HERE/make_stubs.py" "$OUT" "$BASE/tools/tests/free-touch-lifecycle/stubs"
find "$OUT/stubs" "$HERE/src" -name '*.java' | sort > "$OUT/sources.txt"
for file in Avatars AvatarFreeTouches; do echo "$BASE/api/src/main/java/dev/expertbridge/api/$file.java" >> "$OUT/sources.txt"; done
for file in ClientAvatars ClientAvatarFreeTouchInput ClientAvatarFreeTouchRender AvatarScalarAdapter ImportedRolePose; do echo "$BASE/minecraft-common/src/main/java/dev/expertbridge/client/$file.java" >> "$OUT/sources.txt"; done
for file in ServerAvatars AvatarWire AvatarProfiles AvatarAssetCache FreeTouchWire; do echo "$BASE/core/src/main/java/dev/expertbridge/core/$file.java" >> "$OUT/sources.txt"; done
for file in paper/PaperFreeTouchAppearance paper/PaperAppearanceProfiles domain/AppearanceSettings; do echo "$LOVS/src/main/java/pro/webhm/lovsplayer/$file.java" >> "$OUT/sources.txt"; done
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -proc:none -source 21 -target 21 -encoding UTF-8 -cp "$CLASSES:$DEPENDENCIES" -d "$OUT/classes" @"$OUT/sources.txt"
java -XX:-UsePerfData -ea -cp "$OUT/classes:$CLASSES:$DEPENDENCIES:$LOVS/src/main/resources" dev.expertbridge.client.ActivationGapProbe
python3 - "$LOVS/src/main/java/pro/webhm/lovsplayer/paper/PaperFreeTouchRuntime.java" "$BASE/minecraft-common/src/main/java" <<'PY'
from pathlib import Path
import sys
import re
source=Path(sys.argv[1]).read_text()
ensure=source.split('void ensure(UUID viewer){',1)[1].split('Cameras.Pose cameraPose()',1)[0]
assert ensure.startswith('if(!api.avatarFreeTouches().releaseSupported(viewer))throw '), 'Per-viewer release2 guard must precede bind'
assert ensure.index('releaseSupported(viewer)')<ensure.index('bindContact(')
constructor=source.split('Bound(UUID id,UUID a,UUID b){',1)[1].split('boolean valid(){',1)[0]
assert constructor.index('releaseSupported(a)')<constructor.index('registerProfile(')
assert constructor.index('releaseSupported(b)')<constructor.index('registerProfile(')
calls=[]
for file in Path(sys.argv[2]).rglob('*.java'):
    for method,argument in re.findall(r'ClientAvatarFreeTouchRender\.(sample|interested)\(([^,)]+)',file.read_text()):
        assert file.name=='ClientAvatarRuntime.java' and argument=='binding', (file,method,argument)
        calls.append(method)
assert sorted(calls)==['interested','sample','sample'], calls
print('PASS production binding isolation source contract: all three sampler/interest calls use selected binding, never actor-only helpers')
print('PASS producer source contract: both participants and every ensure(viewer) require release2 before marked profile registration/bind; this is structural, not Bukkit execution')
PY
