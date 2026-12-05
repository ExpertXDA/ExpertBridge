# Resource readiness profiles

Check `hasResourceProfiles()` on the backend before using `ExpertBridgeApi.resourceProfiles()`. Obtain a `Provider` for your plugin namespace and publish an immutable `Profile` on the owning thread before distributing its assets. A profile holds a finite set of entries and dependencies. Entry IDs belong to the provider namespace. A dependency becomes required when a required branch uses it.

- `OrdinaryPack` uses the exact UUID and SHA-1 sent in the Minecraft offer. Call `packOffered` before sending it and `packResult` on its final result. Pass `true` for actual `SUCCESSFULLY_LOADED`.
- `Bundle` uses an immutable `PreparedResourceBundle`. Readiness includes independent acknowledgment of client application and final residency of that bundle.
- `VisualAsset` refers to a definition, mesh, material or clip prepared through the regular Visuals renderer. Read the digest of a registered definition and its dependencies with `Visuals.definitionDigest(id)`.
- `AudioBank` uses the matching audio manifest SHA-256. Include the bank's bundle as a dependency so the profile can start loading it.
- `Program` refers to a registered WorldVisuals program. Read its digest with `WorldVisuals.programDigest(id)`.
- `Module` uses a live `Physics.Owner` and its kernel. The client acknowledges the prepared module through the regular physics exchange.

`provider.prepare(viewer, profileId)` starts bounded preparation. `provider.status(viewer, profileId)` reports its state and current session identity. `onReady` receives `CatalogReady(viewer, profile, revision, ownerGeneration, epoch, backend)` when all required branches are acknowledged. Check the current status before using the profile because a new revision or session invalidates prior readiness. Revisions must increase strictly. Close the subscription and the provider when the plugin stops.

Bridge can prepare independent assets while Minecraft applies a vanilla pack. ERP owns the native commit. The Minecraft status callback and GPU or physics warmup finish independently.

`provider.release(viewer, profileId)` deselects the profile for a viewer. `provider.withdraw(profileId)` deselects it for every viewer. Other profiles, explicit `Visuals.prepare` calls and live leases retain shared assets. Visuals v16 retires client preparation by its exact request sequence. Older clients clean up on the next snapshot or at the end of the session.

To replace a WorldVisuals profile, ExpertMagic withdraws the old profile, keeps shared definitions and publishes the revision after registering the selected programs. Once an old program has no live instances, `WorldVisuals.unregister` releases the server definition. A client with `expertbridge:world/program-retirement-v1` releases the compiled program after its instances stop. The retirement refers to the previous program ID and SHA-256.

Visuals v17 retires stale meshes and definitions over the same protected session. Under pressure Bridge evicts definitions outside required profiles and live instances. A mesh remains resident while any retained definition references it. Leaving the session releases its runtime and GPU resources.

On backends with `hasSessionCatalogs()`, call `provider.selectCatalog(viewer, catalogId, profiles)` to select a joint startup catalog. The catalog belongs to its provider, and other providers may publish its profiles. Declare the full selection including the chosen variant while its assets are still preparing. An undeclared profile keeps the catalog in `COLLECTING`. Each publisher uses its normal `prepare` call. The joint catalog observes the same requests and leases.

`catalogStatus` reports current component revisions, generations and readiness. `onReady` receives the catalog ID. Changes in selection, revision or generation advance the joint revision. A backend or epoch change clears the old selection. `releaseCatalog` ends observation. Minecraft still acknowledges vanilla packs after application.

On Paper, `/expertbridge resources <player>` with `expertbridge.admin.status` shows the current catalog state, the fallback reason and component revisions and stages. Transfer counters and bundle acknowledgments are reported separately.

`resources.startup-idle-ms` limits time without preparation progress. `resources.startup-watchdog-ms` caps overall preparation. Defaults are 60 and 180 seconds. An acknowledgment after timeout cannot restore the timed-out request. A new revision, a new session or explicit `release` followed by `prepare` starts a new request. Minecraft and the server still control required vanilla packs.

The historical `ResourceProfileProbe.java` lab used two revisions of one profile with a vanilla pack, a GUI bundle, WorldVisuals and Spring-chain WASM in a native Fabric client. The SDK also ships a standalone [Spring-chain example](../../../examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java).

## Player skin paint

Visuals v18 supports `Visuals.SKIN_OVERLAY_GROUP` for `Kind.MODEL` parts on `Attachment.entity`. Provide two models for the same part, first for wide arms and second for slim arms. Both use the standard 64×64 UV grid and can use higher-resolution PNGs. Register the PNGs as two `VisualMesh.Asset` entries in `skin_uv` and prepare a shared Visuals definition through the normal profile.

The client uses the player model's pose and UVs. Bridge avatars reuse the computed body vertices in a second pass. `Visuals.View` controls the local view, and `Surface` controls brightness transitions. Select the overlay when `visuals.version(viewer) >= Visuals.SKIN_OVERLAY_VERSION`. ExpertMagic selects its earlier form definition for older clients.
