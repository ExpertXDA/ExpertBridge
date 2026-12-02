# Arcane Renaissance client renderer

Development package: `1.3.0-dev.16`, Minecraft 1.21.11 / Java 21. Visual wire protocol v10 negotiates the larger resource budget and hash-checked bundled audio bank. Existing v9 clients retain their original 64-resource / 4 MiB encoded budget; v10 clients accept 256 resources / 16 MiB encoded. The server checks pending and cached resources before accepting a definition. A rejected definition remains available for the caller's legacy fallback.

The existing `Visuals` transport supplies immutable textured meshes, hierarchical nodes, transform clips, surface light modulation, tint, material, generation, source age and bounded leases. Gameplay is never sent to or executed by this renderer. The new quality policy is opt-in for resource paths beginning with `arcane/`; existing casting assets keep their original rendering policy.

## Quality and accessibility

F8 → Settings → «Магические эффекты» opens local quality controls. Values are stored atomically in `config/expertbridge/arcane-vfx.properties`:

```properties
quality=HIGH
detail=1.0
brightness=1.0
```

| Profile | Render distance | Detail distance | Mote distance | Secondary node budget |
|---|---:|---:|---:|---:|
| LOW | 40 | 12 | disabled | 96 |
| MEDIUM | 48 | 24 | 12 | 192 |
| HIGH | 64 | 40 | 24 | 384 |
| ULTRA | 64 | 56 | 40 | 768 |

Only nodes explicitly named `detail_*` and `mote_*` are disposable. Main silhouettes and danger boundaries must use other names. The global secondary budget and detail multiplier never remove those essential nodes. Quality affects presentation only. Brightness attenuates explicitly authored materials, down to 15%; it does not modify scene exposure or existing casting.

Essential mesh distance is measured to a conservative geometry bound at the current composed scale, so a large danger boundary remains visible to a nearby viewer even when its origin is far away. Decoration still uses center distance. The geometry bound is conservative rather than an exact signed-distance surface; vanilla frustum rejection remains active.

For an Arcane origin outside the native client chunk cache, the local display carrier is anchored to the loaded player section. Its transformation retains the true world position and conservative world bounds; it never requests or loads chunks. This avoids vanilla entity-section admission discarding a nearby edge of a large mesh. Minecraft 1.21.11 `ClientLevel.hasChunkAt` is insufficient for this check because its `hasChunk` returns true unconditionally; the implementation queries `ClientChunkCache.getChunk(..., FULL, false)`. Disconnect disposal runs on the Minecraft render thread, including Fabric's Netty disconnect callback, and queued departures cannot clear a newer physical connection.

Arcane mesh displays have conservative bounds derived from authored vertices and current scale, including allowance for the native item transformation. Vanilla performs frustum rejection using these bounds. Geometry faces, normals and extents are baked once per mesh part and released with their owning resource, avoiding per-frame normal construction and vertex-array allocation. Texture and native display limits remain bounded by the existing transport.

## Audio

`python tools/sync-arcane-audio.py` copies the verified ExpertSound mono Vorbis bundle from the sibling ExpertMagic workspace. It verifies codec/channel metadata and records SHA-256 hashes in `evidence/arcane-renaissance/audio-bundle.json`. All loaders include the same `minecraft-common/src/main/resources/assets/expertmagic` bank. Server delivery uses `PLAYERS`, so standard client volume controls apply.

After a v10 server requests the bank, the client verifies the manifest, every OGG and `sounds.json` against SHA-256, and checks native sound-manager event registration. It acknowledges the manifest hash and individual available event keys for that connection epoch. `Visuals.audioBanks(viewer)` exposes the verified banks; `Visuals.soundReady(viewer, "expertmagic:arcane.ignis.release")` is the server readiness check. Missing, stale-epoch or legacy-client acknowledgements cannot enable custom audio. Native resource reload changes the sound references and triggers revalidation; failed validation revokes readiness. No package-version string comparison is required. Older servers never request or receive the new audio packet.

## Actual limits

The bounded v10 bank accepts at most 256 event keys, 24,000 key characters, 1,024 manifest files, a 256 KiB manifest, and 32 MiB total source data. The current full-r2 bundle contains 248 keys and 268 original mono OGG files (2,691,857 OGG bytes). Multiple randomized files share one event identity. The sync tool checks each variant against its published source manifest before writing any file.

Emissive materials remain visible without world light; they are not dynamic world light sources. No neighboring block light, physical refraction, framebuffer distortion, HDR bloom, custom shadow pass or GPU instancing is introduced by this build. Those effects require a separate renderer capability and must not be inferred from a glowing mesh.

Arcane textures with fractional PNG alpha select a depth-tested translucent layer even when the instance tint is fully opaque. Emissive translucent meshes do not write depth, avoiding opaque water shells and soft-edge cutouts. Existing casting assets keep the previous layer selection. Identical PNG bytes share one GPU texture by SHA-256, independently of mesh identifier, and the last reference releases that texture and render-layer cache. The runtime permits 256 mesh assets but still limits unique textures to 64 and decoded RGBA to 16 MiB; complete content must respect both limits.

## Validation

The root build runs `:core:test :paper:build :fabric:build :neoforge:build`. The Forge build is separate under `forge/`; a fresh staging directory may require one online Minecraft Mavenizer generation before subsequent offline builds. `-PbridgeMavenizerRebuild=true --offline` permits regeneration from local Mavenizer input caches, when they are complete.

ExpertMagic's `tools/arcane-renaissance/client-run.py` launches disposable loopback Paper/Fabric JVMs. Its instrumented native framebuffer driver excludes physical input and does not use desktop automation. The `preview` hook calls the production mesh/animation renderer but does not execute spells, so its evidence is renderer evidence, not gameplay acceptance. It saves screenshot sequences, timing metadata, video, native diagnostic state and `SoundSystem.play` events.

The owned client uses an isolated OpenAL Soft wave backend and writes its real mixed PCM output to `client-mixed-output.wav`. This captures the actual game mixer, not microphone or system audio. The process-only configuration follows [OpenAL Soft's wave backend configuration](https://github.com/kcat/openal-soft/blob/master/alsoftrc.sample); the `ALSOFT_CONF` override is handled by [OpenAL Soft configuration loading](https://github.com/kcat/openal-soft/blob/master/alc/alconfig.cpp). No global audio settings are changed. Successful file capture alone does not prove that every expected sound played; correlate it with the event trace.

Visual inspection, technical evidence and the user's artistic acceptance remain separate. See individual run `result.json` files for the exact artifact hashes and tested scope.
