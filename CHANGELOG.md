# Changelog

## 5.1.1

- Simple Voice Chat applies each listener's player volume and mute settings to forwarded speech. Audio sequence numbers survive switching away from SVC and back during an ExpertChat call.
- Plasmo Voice receives the speaker profile in private calls so per-player volume and mute apply to direct audio.
- Paper-side fixes use the existing wire protocol. Fabric, Forge and NeoForge clients remain compatible with servers on 5.1.0.

## 5.1.0

- On Paper, stock Simple Voice Chat and Plasmo Voice clients can connect before joining a call. Voice routing, microphone permission and audience checks still apply. The native adapters support separate public hosts and UDP ports. Existing installations can keep the official voice plugins in AUTO mode.
- Preserve active voice capture across resource loading overlays. Opening a new microphone session still requires a normal game screen.
- Reuse validated geometry, textures and visual programs on reconnect. Coalesce repeated cache announcements and avoid repeated preparation scans on idle frames.
- Fabric reads `config/expertbridge/native-catalog.tsv` before registries freeze. Paper exports this file under `plugins/ExpertBridge`. JEI and creative previews use the local IDs. Standard inventory packets retain the carrier stack. Client world queries can identify mapped blocks and mobs when the server presentation is active.
- Paper protects marked items from vanilla trading, crafting and several other material uses. The new CustomBiomes service reads registered datapack biomes and updates loaded chunks.
- The update dialog displays GitHub release notes. Configure `multimedia.voice-join-version` to show a clickable voice requirement on admission.
- A compatible server can provide a local crosshair policy for player names. The client checks the target and occlusion each frame.

## 5.0.5

- Radial menus can display a different PNG for each sector. Hover to enlarge and highlight the icon and read its caption below the wheel. Release the binding to select. Missing textures fall back to the sector label.
- Single-block previews support face highlighting, mode captions and actions on click. Drag to rotate and scroll to zoom. This includes the previously unpublished 5.0.4 changes.
- Compact translucent windows can use ink-style controls and animate article page changes. Reduced motion skips the page transition.
- These client features use existing UI messages. Servers can keep Paper 5.0.1 and send text labels to older clients.

## 5.0.3

- Fixed a small Fabric bug that hid your own accessories and familiars when a proxy and the game server used different player UUIDs.

## 5.0.2

- Server plugins can offer independent workbench actions to Fabric clients. The client scopes buttons to the current menu, keeps them clear of the recipe book and disables them while an item is on the cursor.
- JEI integration reads per-player categories, item variants, recipes, uses and vanilla exclusions from server providers. JEI remains optional.
- Add a bounded, server-supplied appearance pack for wardrobe previews, equipment, camera sequences and effects. Resource files and catalog entries live on the server. The client runs only its local renderers and releases session data on disconnect.
- Support pasting an image into the Photo dialog with Ctrl+V when Minecraft runs in headless mode. Preview the image before uploading.
- Keep compatibility with the Paper 5.0.1 adapter. These optional capabilities require corresponding server providers.

## 5.0.1

- Add additive client scene extension hooks: a shared renderer for WorldVisuals player imprints and native UI previews, with scoped local input and cleanup. No wire protocol changes.

## 5.0.0

- Add Fabric creative tabs for server-defined content, with search, server-side item grants and pick-block support.
- Expand client-side rendering for custom blocks, items and mobs, including formed multiblocks and animated models.
- Add inventory-backed station screens, interactive 3D previews and richer interfaces for companion plugins.
- Integrate MoonStrix Foundation recipes into JEI on Fabric. JEI stays optional and the server controls recipe visibility.
- Improve Aurora messenger, voice and media integration with ExpertChat.

## 4.1.1

- Check GitHub at game startup, then download, verify and install a compatible stable release after confirmation. Restart the game and keep the previous JAR for rollback.

## 4.0.4

- Reuse the active microphone for voice notes and report capture errors separately.
- Keep visible attachments across UI layout rebuilds and retry after a refreshed grant.
- Add scoped speech processing for configured plugins and eligible players.

## 4.0.3

- Added public-key pinning for HTTPS attachment grants in UI schema 38.
- Added larger inline photo and GIF previews, a waveform player for voice notes, and reduced-motion-aware transitions.
- Added photo, microphone and expression icons and local draft insertion from picker buttons.
- Fixed voice-note playback and layout in measured chat history.

## 4.0.2

- Added viewport-sized UI layouts and scrollable menus in the standard chat composer.
- Added image and voice note attachments in the chat composer. Preview refreshes preserve pending toolbar input.
- Added an on-screen video source picker for live channels and render the local player's model skin in portraits.
- Added delegated PCM processing for speech channels with scoped microphone consent.

## 4.0.1

- Preserves colors and formatting in Bridge chat entries on clients that support styled notices.
- Enables group creation, passwords and proximity modes in stock Simple Voice Chat clients using the native compatibility listener.

## 4.0.0

- Adds audio and video channels to the Paper and Leaf SDK, including direct and spatial audio, programmatic sources, and explicit permissions per participant.
- Routes one managed voice room across ExpertBridge, Simple Voice Chat and Plasmo Voice. Audio and video transports start on demand and use separate ports.
- Adds client microphone controls, local video preview, and explicitly started Minecraft, monitor, window and camera capture on supported systems.
- Adds room-specific permission for plugins to receive raw microphone PCM and runnable multimedia SDK examples.
- Adds hardware H.264 where available, video in windows and HUD elements, and screens attached to block faces.
- Bounds multimedia admission and resource assembly, and protects encrypted cache files with owner-only permissions.

## 3.0.0

- Coordinates server resource catalogs and game reloads with the bundled standalone ERP 1.2.1 runtime on Fabric.
- Adds a metered physics ABI, server authority, client prediction and reconciliation, and extension SDK examples.
- Includes chat presentation, local drafts, media and attachments, configurable controls, and loader-specific JAR downloads.
- Checks GitHub for stable Paper/Leaf updates and can stage verified updates for the next restart.
- Limits client resource, input and media work, and strengthens Wasm admission, relay accounting and secret file protection.
- Preserves a paused resource download when another bundle starts in a free client slot.

## 3.0.0-dev.42

- Show direct client JAR downloads in Paper/Leaf chat and highlight the loader reported by the player.
- Include standalone client JARs in release assets for Fabric, NeoForge and Forge.

## 3.0.0-dev.41

- Check GitHub for stable Paper/Leaf updates, notify operators and optionally stage verified server JARs for the next restart.
- Include a standalone Paper JAR with the release assets and show the matching client release after a server upgrade.

## 3.0.0-dev.40

- Apply the per-viewer physics object limit when releasing queued spawn checkpoints to the transport.

## 3.0.0-dev.39

- Reserve time for the next complete server physics step using the step costs already measured in the current tick.

## 3.0.0-dev.38

- Adds private window drafts with explicit submit receipts and expiring activity events.
- Adds server-owned controls in the reserved area above the standard chat input.
- Associates chat presentation with an exact signed delivery or an owner-scoped system delivery ID.
- Adds measured history, cursor requests, row patching, action menus and child window navigation.
- Adds scoped image leases, inline previews, staged file input, local copy saving and view-only item grids.
- Adds interactive toasts, native blur-backed window materials and local accessibility controls.

## 3.0.0-dev.37

- Sends the deferred optional server pack as Bridge opens resource enrollment, before visual providers negotiate.

## 3.0.0-dev.36

- Includes the optional server.properties resource pack in Bridge startup on compatible Paper and Fabric builds.

## 3.0.0-dev.35

- Immediately restores the confirmed client state when the prediction guest traps. The rendered pose retains its normal correction smoothing.

## 3.0.0-dev.34

- Lets Paper and Leaf send an optional startup pack during Bridge enrollment, with a standard Minecraft offer for other clients.

## 3.0.0-dev.33

- Includes the ExpertBridge use and distribution terms in English and Russian.

## 3.0.0-dev.32

- Opens Bridge key settings from Minecraft's controls and shows which actions share a key.
- Groups the published documentation by language and excludes internal lab fixtures from release sources.

## 3.0.0-dev.31

- Separates resource profile validation from viewer lifecycle and GUI asset validation from native reload.
- Uses one version source for release packaging and the separate Forge project.
- Includes the Apache 2.0 license text for Chicory in distributions that contain its runtime.

## 3.0.0-dev.30

- Coordinates Bridge GUI resources with ordinary resource packs through the embedded ERP.
- Shows progress for Bridge resource loading during initial enrollment.
- Uses the independently built ERP artifact as the Fabric nested mod.

## 3.0.0-dev.29

- Releases profile-owned bundles when their last profile closes. A late native reload can no longer restore their readiness. Ordinary resource packs keep their own apply result.

## 3.0.0-dev.28

- Sends exact prediction-stop checkpoints without the regular per-object cadence. Keeps a queued stop ahead of subsequent motion and snaps the client to the confirmed boundary.

## 3.0.0-dev.27

- Reserves time for the rest of the client physics step and resumes after the last attempted object when the prediction budget runs out.

## 3.0.0-dev.26

- Spreads visual and audio readiness acknowledgements across client ticks during large resource loads.
- Builds release candidate archives on Linux with LF line endings in Gradle wrappers.

## 3.0.0-dev.25

- Resynchronizes scene meshes without invalidating verified bundle references in the same trust scope.

## 3.0.0-dev.24

- Retains verified resource archives ahead of derived mesh entries under the existing client cache budget.

## 3.0.0-dev.23

- Reserves separate, bounded unpack slots for cached bundle references and downloaded archives.

## 3.0.0-dev.22

- Restores server audio readiness when an already installed bundle is offered again, including after a mixed warm resource reload.

## 3.0.0-dev.21

- Velocity checks backend frame authentication and player identity before reserving relay queue capacity. Authentication work has a separate per-connection limit.

## 3.0.0-dev.20

- Adds bounded Velocity backend ingress and releases action definitions when their last active peer goes away.
- Bounds client bundle assembly and cached archive copies, including retries after assemblies stop making progress.
- Drops invalid extension frames before platform error logging. Duplicate consent preserves the pending manifest revision.
- Schedules physics objects across owners with a rotating queue and charges overruns to the object that used the slice.
- Includes the complete English-first and Russian guides and reproducible release archives.

## 3.0.0-dev.19

- Fabric includes the same ERP 1.2.1 artifact that can be installed standalone. ERP coordinates the native resource stack and shows Bridge transfer and preparation progress.
- The Java SDK adds resource profiles and bounded Wasm physics. Paper or Leaf remains authoritative for world queries, contacts and gameplay effects. The Spring-chain example supplies its own module.
- Security hardening covers Velocity action ownership and executor admission, local relay credentials, scope-isolated resource caching, native reload admission, trusted skin URLs, bounded Vorbis streams, recovery admission and repository-based packaging.
- Final 3.0.0 acceptance remains open. See [platform coverage](docs/ru/reference/COMPATIBILITY.md) and [build checks](docs/ru/reference/BUILD_UPDATE.md).
