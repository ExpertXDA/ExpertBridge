# ExpertBridge installation and integration

Target: **ExpertBridge 2.0.1**, Minecraft Java **1.21.11**, Java **21**. This major release replaces experimental built-in scenarios with owner-authored programs. Update server adapters, client mods and consuming plugins together. See [release notes and validation boundaries](RELEASE_2_0_1_RU.md), [reaction API](REACTION_PROGRAM_API.md) and the packaged RELEASE_MANIFEST.json. Paper async preparation and protected dispatch default to true for new configurations; existing explicit settings are preserved. The targeted low-TPS/high-ping gameplay check used Paper/Fabric; Forge and NeoForge are build-verified.

## Players

Install the matching Fabric, Forge or NeoForge JAR. Fabric also needs Fabric API. On first connection choose Allow once, Remember or Deny. Press F8 to open the compact action list. Click the key next to an action, press the desired key/chord and release. Escape cancels capture; Delete/Backspace unbinds. Use minus/plus to hide/show an action. Server-side revoke removes an action automatically while retaining its local assignment.

Detailed trust controls, resets and conflict information live under Settings. UI language follows Minecraft: Russian and English, with English fallback. Plugins may send both localized action labels directly, without a resource pack. Conflicts are reported; other mods' and vanilla bindings are never changed automatically. No action input is sent in chat, text fields, other GUI screens or while unfocused.

## Servers

Paper/Spigot: install the paper JAR in plugins and restart. Edit plugins/ExpertBridge/config.yml. Native servers: install the matching loader JAR in mods; edit config/expertbridge-server.properties. Keep proxy.enabled false for standalone deployment. Native integration uses BridgeServices.require() on the server thread; Bukkit integration uses ServicesManager.

Configure real HTTPS download-links for each loader. Empty/invalid links are omitted; downloads are never started automatically. `/expertbridge status` reports client state; `/expertbridge download` repeats the configured links. NOT_DETECTED is a handshake timeout, not definitive proof that no mod is installed. Missing clients are not kicked by default, and individual plugins can implement fallback controls.

## Velocity

Java-21 testing targets Velocity 3.4.0 build 563. Newer 4.2 requires Java 25. Install the Velocity module on the proxy and the appropriate adapter on every backend. Copy the proxy-generated shared-secret into backend configs, enable proxy mode, and make each backend server-id exactly match its name in Velocity's servers table. Keep the secret private. Configure secure Velocity forwarding and backend access protection independently for production.

Client sessions are owned by the proxy. The internal HMAC channel validates backend identity, player UUID, fresh connection challenges/tokens and monotonic sequence numbers. Backend switches reset holds and backend-scoped actions, while network assignments stay under the same origin and NetworkId. Regrant actual availability when each backend loads the player's state. A different endpoint using the same NetworkId does not inherit trust.

## Developers

Use expertbridge-api as compileOnly; do not shade its classes into your own plugin. Depend on ExpertBridge in your platform metadata. Register through `api.action(definition)`, grant/revoke via ActionHandle, subscribe through handle.onInput, and close the handle when disabling your plugin. ActionId must remain stable across label changes. All Bukkit/native API calls and listeners run on the owning server thread. Velocity integrations use the bridge's serialized executor.

ActionDefinition supports `.localized("ru_ru", category, name, description)` and `en_us`. The API handles consent, transport, input validation and profile isolation. Your plugin owns permissions, equipment/ownership, cooldowns, context and the gameplay operation. Fallback selection is `api.fallbackRequired(uuid)` and must enforce the same gameplay authorization.

See API.md for complete source, lifecycle, event timing and thread contracts. The separately compiled example plugin demonstrates persistent owner grant/revoke and a fallback command, without adding actual scarf abilities.

## Build and evidence

Use the Gradle wrappers, Java 21 and pinned loader dependencies. Build the root project with `gradlew build`; Forge uses its separate `forge/gradlew -p forge build`. Windows tools/build.ps1 copies sources into a short ASCII path. Laboratory modules are test-only and excluded from distribution.

Local profile writes use forced temporary files and atomic replacement on a background worker. Unknown future schemas are preserved. Graceful shutdown waits up to two seconds for queued writes; a crash may retain the preceding atomic snapshot. Binding timing defaults to 250 ms double press and 300 ms hold, configurable locally.

Automated scripts launch actual Minecraft and isolated loopback servers, inject input only into the laboratory client window and collect framebuffer screenshots/logs. No Computer Use is used. Acceptance statuses distinguish PASS, FAIL, BLOCKED and NOT_RUN.

## Build bootstrap and evidence

Use Java 21. Run `python tools/fetch-dependencies.py` before Gradle; dependencies are pinned and SHA-256 checked via `tools/dependencies.json`. Root `gradlew build` builds all root modules; Forge is a separate build (`forge/gradlew -p forge build`). Minecraft server/client caches are not redistributed. The acceptance scripts contain paths to this prepared Windows lab and require adapting those paths on another machine. Product code has no dependency on that laboratory.

See `ACCEPTANCE.md` for exact PASS/NOT_RUN boundaries and `../KNOWN_ISSUES.md` for release gates. Dedicated loader servers passed real dev-runtime tests; installation of final JARs into clean dedicated servers, cross-OS/clean-machine testing and full crash/soak matrices remain unverified. This is a dev release.

Standalone UI plugin quick start: [generator and guide](PLUGIN_QUICKSTART_EN.md).
