# GUI resource bundles (Visuals v14)

`Visuals.GUI_RESOURCE_VERSION` (14), described as `resources.gui.v1`, adds data-only native GUI packs to the existing encrypted, consent-bound bundle transport. There is no URL download, separate HTTP endpoint, shader loader, or executable extension. Clients advertise the Visuals version; servers reject bundles containing `assets/` for clients below v14. Audio and mesh transport remain available at v13.

Use `installResourceBundle(viewer, namespace, zipBytes)`. Entries use standard resource-pack paths:

- `assets/<namespace>/textures/**/*.png`
- `assets/<namespace>/font/**/*.ttf`
- `assets/<namespace>/font/**/*.json`

The namespace must match the bundle namespace and cannot be `minecraft`, `realms`, or `expertbridge`. Paths must be lowercase safe identifier paths, without traversal or duplicate ZIP entries. No pack metadata/version override, shader, model, language, sound replacement, or other `assets/` content is accepted. Existing `mesh/` and `audio/` bundle entries keep their established processing.

PNG limits: 4 MiB each, 4096 pixels per axis, 16,777,216 aggregate pixels per bundle, actual PNG decode checked in memory. TTF limits: 2 MiB each, eight files, bounded SFNT table directory with all offsets inside the file. Font JSON: 16 KiB each, nesting depth 16, at most four providers. Only `ttf` (same namespace and included font file, size 1–48, oversample 1–3, shift +/-32) and a `reference` to `minecraft:default` are supported. Other providers and properties are rejected. Maximum 256 GUI assets per bundle; eight installed namespaces, eight TTF files, 16,777,216 texture pixels and 32 MiB encoded installed GUI bytes across the entire session. The existing archive limits remain 8 MiB compressed transport, 32 MiB expanded content and 2048 entries. Only two pending GUI reload installs may queue.

Assets remain in memory, never extracted as a plaintext filesystem resource pack. The encrypted on-disk bundle cache remains unchanged. The native resource-manager hook appends immutable session snapshots only for CLIENT_RESOURCES; native packs are otherwise untouched. Manual resource reloads retain the active snapshot. Disconnect, trust reset and backend epoch resets clear assets and trigger a cleanup reload. Successful ResourceReady is sent only after the corresponding native reload future completes; stale session completions cannot acknowledge a new session. Native reload failures remove the installed snapshot and perform a cleanup native reload before reporting failure.

Consumers address ordinary native identifiers: texture `lovsplayer:textures/gui/quick_wheel.png`, font `lovsplayer:misa_pencil`. For readiness, `ClientResourcePacks.ready("lovsplayer")` and `contains(Identifier)` require completed native reload; the font resource entry checked by contains is `lovsplayer:font/misa_pencil.json`. The exact preserved Caveat file and original font JSON (18 px, oversample 3, default-font fallback) are accepted without modification. Application-specific artwork is not embedded into Bridge.

## Native window and HUD appearance

At UI schema 43, attach `UiPresentation.Appearance` to a window or passive HUD root. It accepts four native font IDs for body text, controls, headings and emphasized controls, plus panel, control and message radii and a hover color. Font IDs belong to the same namespace as the UI owner. An empty ID uses Minecraft's default font. The renderer uses the default font until the installed pack is ready and then remeasures the current UI using the new fonts. The active UI font never changes Minecraft's global font.

Use the ordinary `UiPresentation` on clients below schema 43. Schema 43 HUD presentation allows passive appearance only. Window blur, window transitions and interaction sounds remain restricted to windows.

Validation probe: compile `tools/GuiResourceValidationProbe.java` alongside the client helper and run `dev.expertbridge.client.GuiResourceValidationProbe <original assets/lovsplayer directory>` against the mapped Minecraft runtime classpath. It checks original artwork/font preservation and nine malformed/unsupported inputs. Core `ResourceBundleTest` covers v13/v14 transport gating. Live in-game screenshots and loader-native reload/error/disconnect exercises are still required before visual parity is claimed.
