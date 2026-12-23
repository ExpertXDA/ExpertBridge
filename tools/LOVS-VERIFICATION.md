# Isolated bridge verification

Run only from this copied ExpertBridge workspace. Do not use tools/build.ps1 with its default StageDir and do not run the original platform_test.py.

Build with JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.8.9-hotspot. Serialize root Gradle invocations, because Fabric Loom uses a shared cache lock. Main command: gradlew.bat :api:test :core:test :paper:build :example:build :fabric:build :neoforge:build --offline --console=plain. Forge is a separate build: forge\gradlew.bat build with forge as working directory. A fresh Forge Mavenizer repo can require an online setup; --offline -PbridgeMavenizerRebuild only works if its entire input cache is complete.

Lab adaptations prepared, not yet executed:
- tools/lovs-platform-test.py copies the existing regression scenario but uses a random run ID and a new qa-runs/<id>/server directory, dynamic loopback port, and a distinct client game directory per loader/run.
- tools/lovs-launch-client.py stores downloaded dependencies in this workspace's qa-runs/launcher-cache, refuses populated mods directories, and writes per-run dependency evidence.
- Shared official caches, loader profiles, server jar, and assets are read only. New worlds, plugins, options, logs, screenshots and process manifests stay in the copied workspace.
- Shutdown uses the server Popen object and the child client's reported PID/window only. No taskkill by name, global keyboard input, production server commands, or existing game manipulation.

Prerequisites before running: successful build of paper, example and matching mod; exactly one non-source jar in paper/build/libs and example/build/libs; check expected hashes/version. The fixture grants BridgeLab input permission only on its freshly created offline loopback server. No real account/session credentials are used. Existing Minecraft licensing/EULA acceptance must cover the local lab.

Suggested commands after approval to run labs: python tools/lovs-platform-test.py --loader fabric; repeat with forge and neoforge, sequentially. Distinct labels and ports avoid existing labs. Read each result JSON and client/server logs; reject errors, timeout, failed handshake or wrong artifact hashes.

Coverage is baseline Bridge input/UI: consent, key binding, hold start/end, double press, chat suppression, hidden bindings, chord, mouse, focus reset, revoke/regrant. It does NOT verify LovsPlayer parity, camera interpolation, body invisibility, clipping, sprint/crouch pose or all interactions. Those need dedicated fixtures before any parity claim. Screenshots and scripted window messages are scoped to the owned child client, not Computer Use.

A free-port reservation is released just before Paper binds; if a collision occurs the owned server exits and the run fails. Do not retry into an existing server. Do not run labs concurrently. The inherited video option has not been audited for this task; omit --video.

## Provisioning result

Use tools/lovs-build.ps1 for root tasks and tools/lovs-build.ps1 -Forge for Forge. The wrapper refuses any tree other than this task workspace and takes an exclusive file lock to serialize cooperating callers. Do not invoke Gradle directly in parallel. Forge uses .gradle-forge-isolated: module and wrapper caches are shared junctions, but MinecraftForge Mavenizer data is a full private copy. Initial Mavenizer stale client/server mapping metadata was repaired only in this copy after verifying all four cached download SHA1 values exactly match the cached official version.json. Offline rebuild regenerates path-sensitive intermediates after relocation. Existing user caches were not cleared.

Latest pre-lab preview build passed: 367 core tests and 13 Fabric tests; Paper, Fabric, NeoForge version 1.3.0-dev.24-camera-preview.1. No claim of clean-source baseline or LovsPlayer visual parity. Source changes were concurrent during earlier diagnostics; final builds are serialized.
