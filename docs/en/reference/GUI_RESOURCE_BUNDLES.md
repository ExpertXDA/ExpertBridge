# GUI resource bundles (Visuals v14)

`Visuals.GUI_RESOURCE_VERSION` (14), described as `resources.gui.v1`, adds data-only native GUI packs to the existing encrypted, consent-bound bundle transport. There is no URL download, separate HTTP endpoint, shader loader, or executable extension. Clients advertise the Visuals version; servers reject bundles containing `assets/` for clients below v14. Audio and mesh transport remain available at v13.

Use `installResourceBundle(viewer, namespace, zipBytes)`. Entries use standard resource-pack paths:

- `assets/<namespace>/textures/**/*.png`
- `assets/<namespace>/font/**/*.ttf`
- `assets/<namespace>/font/**/*.json`

The namespace must match the bundle namespace, cannot be `minecraft`, `realms`, or `expertbridge`, and must not be declared by any non-Bridge client resource pack. Incoming identifiers are also rejected if a non-Bridge pack already provides them, including packs with incomplete namespace metadata. Paths must be lowercase safe identifier paths, without traversal or duplicate ZIP entries. No pack metadata/version override, shader, model, language, sound replacement, or other `assets/` content is accepted. Existing `mesh/` and `audio/` bundle entries keep their established processing.

PNG limits: 4 MiB each, 4096 pixels per axis, 16,777,216 aggregate pixels per bundle, actual PNG decode checked in memory. TTF limits: 2 MiB each, eight files, bounded SFNT table directory with all offsets inside the file. Font JSON: 16 KiB each, nesting depth 16, at most four providers. Only `ttf` (same namespace and included font file, size 1–48, oversample 1–3, shift +/-32) and a `reference` to `minecraft:default` are supported. Other providers and properties are rejected. Maximum 256 GUI assets per bundle; eight installed namespaces, eight TTF files, 16,777,216 texture pixels and 32 MiB encoded installed GUI bytes across the entire session. The existing archive limits remain 8 MiB compressed transport, 32 MiB expanded content and 2048 entries. Only two pending GUI reload installs may queue.

Give GUI bundles a namespace reserved for the UI, such as `my_plugin_ui`, when the same plugin also ships world models in a native pack. Bridge rejects an overlap with the current native stack before scheduling a reload. If a native pack introduces the conflict during a reload, Bridge discards the conflicting GUI bundle and reports it as unavailable while the native stack and other GUI bundles load.

Assets remain in memory, never extracted as a plaintext filesystem resource pack. The encrypted on-disk bundle cache remains unchanged. The native resource-manager hook appends immutable session snapshots only for CLIENT_RESOURCES; native packs are otherwise untouched. Manual resource reloads retain the active snapshot. Disconnect, trust reset and backend epoch resets clear assets and trigger a cleanup reload. Successful ResourceReady is sent only after the corresponding native reload future completes; stale session completions cannot acknowledge a new session. Native reload failures remove the installed snapshot and perform a cleanup native reload before reporting failure.

Consumers address ordinary native identifiers: texture `lovsplayer:textures/gui/quick_wheel.png`, font `lovsplayer:misa_pencil`. For readiness, `ClientResourcePacks.ready("lovsplayer")` and `contains(Identifier)` require completed native reload; the font resource entry checked by contains is `lovsplayer:font/misa_pencil.json`. The exact preserved Caveat file and original font JSON (18 px, oversample 3, default-font fallback) are accepted without modification. Application-specific artwork is not embedded into Bridge.

Core `ResourceBundleTest` covers v13/v14 transport gating. Native apply and visual parity require a real client run.
