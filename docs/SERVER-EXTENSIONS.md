# Fabric server extensions in 5.0.2

Use Java 21 and Minecraft 1.21.11. Clients need Fabric API and ExpertBridge. The client includes the resource coordinator. The Paper 5.0.1 adapter still works. Features are optional and identified by channels on the current backend. No server-supplied Java, mixins, shaders, script evaluators or native libraries are loaded.

## Workbench

The [WorkbenchActions SDK](../api/src/main/java/dev/expertbridge/api/WorkbenchActions.java) includes a Paper registration example and the v1 frame format. A provider publishes at most four actions under its own namespace. The client paginates actions from up to eight providers. Register both directions of `expertbridge:workbench`. Respond to a query for an open vanilla crafting table, never to every inventory open. On close or quit call `provider.forget(player)`. A registration can be closed independently. Use the server's inventory close operation to return the crafting grid.

Each click refers to a specific screen, provider, offer and local action. Recheck the vanilla table, distance, region, cursor, knowledge and any required resources in the server callback. The client sends no command line. On Paper 5.0.1 include only `WorkbenchActions*.class` from the 5.0.2 SDK in the provider.

## JEI

[Catalog protocol v4 and example](JEI-CATALOG.md) describes publication of per-player categories, item variants, grids and visibility. JEI is optional. Clients do not install a provider-specific command or a global item subtype rule.

## Appearance data

Run `:fabric:appearanceSdk` to build the small Java-only server codec JAR. Use the `dev.expertbridge.api.AppearancePack` transport and `dev.expertbridge.appearance.common` event records. Bundle those classes in a provider targeting Paper 5.0.1. Do not include the game client. A single provider owns the active appearance profile per backend session. Multiple content sources can compose their catalog before publication.

1. Register `AppearancePack.CHANNEL` and `AppearancePack.SCENE` both ways through Bukkit Messenger on enable. Register INK, ARRIVAL (both ways), NOTICE and CAMERA (outgoing) if used. Check client settings and wait for the Bridge session to become active.
2. Prepare one `new AppearancePack(zipBytes)` off the tick thread. On `AppearancePack.requested(message)`, schedule the ordered `frames()` via the owning thread. Each is at most 28 KiB plus a 41-byte header. Pace sends across players. Invalidate queued work and any acknowledged state on disconnect, epoch or backend change.
3. Wait for `pack.acknowledged(message)` on that player's current transfer. The client acknowledges only after mounting its in-memory resources and installing animation data. Authorize requests against the authenticated server-side player, never against the digest or a client-supplied account ID.
4. Send event bytes only after acknowledgement. Use entity previews named `cosmetics-scene` in the supplied UI namespace. World scenes use a Bridge PlayerImprint. The instance UUID is the scope and display ID. The provider owns the scene lifetime. Stop a world instance and retire its display together.

For example, once a preview window and its data are ready:

```java
var packet = new EffectPacket(EffectPacket.Kind.PREVIEW, UUID.randomUUID(),
        player.getUniqueId(), "demo.flare", seed, true, 0, 0f, 0f, 4f, Preferences.DEFAULT);
player.sendPluginMessage(plugin, AppearancePack.SCENE, packet.encode());
```

The catalog entry for `demo.flare` may select the `death.star_disintegration` preset. The server supplies the name, icon, color, clip and meshes. The client owns the math and the graphics pipeline. New arbitrary rendering algorithms require a client release. For procedural meshes outside the wardrobe, use [WorldVisuals and the normal content APIs](en/reference/FOUNDATION_CONTENT_API.md).

### Pack schema 1

A ZIP has a root `catalog.json` and files under `assets/<namespace>/`. Do not include directory records. The limit is 2 MiB compressed, 4 MiB expanded, 320 entries and 512 KiB per file. Names are lowercase. Parent traversal, duplicate and absolute paths, capability overrides and unsupported file types are rejected.

* `namespace`, `label`, `template`, `actionPrefix` identify a provider. Use e.g. `demo`, `Demo`, `demo:wardrobe`, `demo`. The namespace must be free of other local scene extensions.
* `categories` contains objects with `id`, `name`, `icon`. `items` contains `id`, optional `preset` (defaults to ID), `category`, `name`, `description`, `icon`, `rgb`, `durationMs`, `definitionVersion` and type-specific `detail`. Register each preset once. A preset alias is resolved within this catalog. For persistent effects use the canonical style key in the typed event. Titles, rank labels, palettes and equipment names come from `identity`, `chatStyles` and `equipmentSkins`. Do not include entitlement tables or player secrets.
* Death and arrival templates use `geometry/choreography.json` with `clips` keyed by preset, each holding `tracks` keyed by bone. Keyframes are arrays of seconds and three local coordinates. A mesh is a list of `parts` with 3D `vertices` and indexed `faces`. Include all meshes and textures used by the selected renderer, including the shared `textures/white.png`. The `sounds.json` index refers only to Ogg files in this namespace.
* For companions, auras, trails, accessories, projections and equipment, use the corresponding definition fields in the common SDK. Keep definitions in the same order as the server's saved preset slots. Timing values are in milliseconds except where a field explicitly gives seconds. The optional `synergies` array uses `CosmeticSynergyRegistry.Rule`.
* Disconnect, backend switch or revoked consent retires the renderer state. A dimension change on the same connection does not require downloading the catalog again.
