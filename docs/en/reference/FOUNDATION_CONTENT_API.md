# Experimental content API 5.0.0

The Paper backend registers `Blueprints`, `CustomBlocks` and `CustomMobs` with the Bukkit `ServicesManager`. Obtain these services after ExpertBridge enables. Open an owner with your plugin name and call its methods on the Bridge owner thread.

## Content registry

Load `ContentRegistry` from the Bukkit `ServicesManager` on the Bridge owner thread. `find(id)` and `entries()` report the owner, type and revision. Register definitions through their typed services. IDs are shared across blocks, mobs, blueprints, networks, items and model packs and are exclusive to one type and owner. A new revision of a block, mob or blueprint must exceed the current revision. Closing the registration or disabling its owner releases the entry.

Use `NetworkVisuals.create(pluginName, id, revision, style)` for a network with a stable ID. The overload that only receives a style assigns a temporary ID. Close an active network before reusing its ID.

## Items and armor

`CustomItems` describes per-stack state, item models, equipment layers and attached 3D geometry. See the [custom item and equipment guide](CUSTOM_ITEMS.md).

## Blueprints

`Blueprints.Definition` specifies an ID, revision, shape in local coordinates, ports and palette. Give the cell palette three WorldVisuals BLOCK templates. Supply individual port templates for input, output and bidirectional connections. Pass the viewer, world anchor, rotation, selected layer and current state of each cell to `Owner.open`. An empty result means the client's capability or render budget is unavailable. The owning plugin decides how to present a fallback in that case.

`View.update` accepts individual cell changes and the expected revision. `View.place` moves or rotates the blueprint within the world and selects a layer. Changing world, disconnecting the viewer, unregistering the definition or closing the owner removes the client projections. The owner validates builds and handles gameplay actions.

The `Owner.open` overload with `ticksPerLayer` reveals occupied layers and their ports from bottom to top. Zero shows the full blueprint immediately. Selecting a single layer displays it immediately. A hidden cell uses its latest state when revealed. Revealing layers leaves the `View` revision unchanged.

Use `Definition.appearances` for alternative palettes covering all three cell states. For example, `View.setAppearance(view.revision(), Optional.of("working"))` switches to the palette for a running machine. `Optional.empty()` restores the default. The cell and port positions and IDs are preserved.

## Physical blocks

`CustomBlocks.Definition` maps named states to server `BlockData` and optional models. Each model specifies a native item-model key from the resource pack, a local transform and the `replaceCarrier` flag. The transform origin is the center of the block. The client accounts for the transform when deciding whether a static model is inside the camera frustum. Use `false` to render over the carrier. With replacement enabled, Bridge masks the carrier geometry after the client receives the model. The carrier is visible when the client lacks the capability, the state differs or the model is missing. All players use native collisions, lighting and raycasts.

Pass `Optional.of(new CustomBlocks.Animation(frames, loop))` as the fourth argument of `CustomBlocks.Model` to animate a state. A clip has 2 to 16 keyframes with absolute local transforms. The first frame starts at 0 ms and subsequent times increase up to 60,000 ms. The client interpolates translation, rotation and scale. The final pose of a one-shot clip stays visible until the state changes. Use matching start and end poses for a seamless loop.

Placement and entering a state start its clip. Updating properties within that state preserves the running clip. Tracking clients share server ticks. A chunk reload accounts for elapsed time since the state was entered. Clients supporting static block models use `Model.transform()`. A definition can include a `CustomBlocks.Description` to expose a name and description in `definitions()`.

Pass `List.of(new CustomBlocks.Detail(16, new ActionId("workshop:capacitor_far")))` as the fifth argument of `Model` to select a simpler item model from 16 blocks away. Each state accepts up to four increasing distances from 4 to 256 blocks. The client uses the farthest eligible installed model and falls back through closer models to the base. Both models share the state transform and clip. `bridge.worldVisuals().blockDetails(viewer)` reports the negotiated feature. Earlier clients with custom block support receive the base model.

`Owner.place` places the carrier into a free cell in a loaded chunk. `Owner.setState` accepts a declared state name. `Owner.update` applies a partial property update and passes the result to `StateSelector`, which returns a state name. Default values define the property types. Both update operations take the expected revision and return an empty result on conflict. Chunk storage preserves typed properties and reads earlier records. Register the same IDs, states and property types after restart.

If a new definition revision changes a state's carrier, existing blocks retain their physical properties and show their saved carriers. The owner can apply the new carrier explicitly with `setState` and the current instance revision, including when keeping the same state name. Applying a changed carrier advances the instance revision and preserves its properties. A model-only definition change applies to existing blocks with the same carrier. Registering a definition after its chunks have loaded restores the saved blocks' models. Other saved blocks receive their models when their chunks load.

If the next model arrives before the carrier update, the client can keep the previously displayed model while the physical state still matches it. Once the new carrier arrives, the client switches to its matching model. If the native state matches neither presentation, the client shows the carrier.

```java
var owner = blocks.owner(plugin.getName());
var block = new ActionId("workshop:capacitor");
var states = Map.of("idle", "minecraft:smooth_stone", "charged", "minecraft:smooth_stone");
var turn = new CustomBlocks.Animation(List.of(
    new Visuals.Keyframe(0, Visuals.Transform.IDENTITY),
    new Visuals.Keyframe(500, new Visuals.Transform(Visuals.Vec.ZERO,
        new Visuals.Rotation(0, .70710677f, 0, .70710677f), Visuals.Vec.ONE))), false);
var models = Map.of(
    "idle", new CustomBlocks.Model(new ActionId("workshop:capacitor_idle"), Visuals.Transform.IDENTITY, true),
    "charged", new CustomBlocks.Model(new ActionId("workshop:capacitor_charged"),
        turn.frames().getLast().transform(), true, Optional.of(turn)));
owner.register(new CustomBlocks.Definition(block, 1, "idle", states, models,
        Map.of("charge", new CustomBlocks.IntegerValue(0))),
    event -> true,
    candidate -> ((CustomBlocks.IntegerValue) candidate.properties().get("charge")).value() >= 10
        ? "charged" : "idle");
var placed = owner.place(position, block).orElseThrow();
owner.update(position, placed.revision(), Map.of("charge", new CustomBlocks.IntegerValue(12)));
```

`Owner.register(definition, policy, selector, lifecycle)` connects typed events. `Lifecycle.allow` can veto placement, mining start and completion, interaction, state changes, projectile hits, neighbor updates, explosions and removal through the API. An exception in the check denies the action. `Lifecycle.observed` receives confirmed changes and allowed native interactions. Chunk load and unload are observations. On a state transition, `block()` reports the previous instance and `after()` the new one. Breaking is confirmed after the platform removes the carrier.

To follow native state changes, pass `nativeStateGroups` as the last argument to `Definition`. For `redstone_lamp[lit=false]` and `redstone_lamp[lit=true]`, use `List.of(Set.of("off", "on"))`. A state can belong to one group. Each variant in the group uses distinct full `BlockData` for the same material. On a native state change, Bridge preserves the properties, increments the revision and publishes the new state's model. `Lifecycle.observed` receives `NATIVE_STATE_CHANGE` with the previous and current instances. The native carrier is visible outside the declared group states. The model returns when the carrier matches a group state again.

When a chunk unloads with saving enabled, Bridge commits an already applied transition to a declared state before `CHUNK_UNLOAD`. The unload event reports the new instance. After load, the model uses the same revision and animation start time.

A direct server edit that temporarily substitutes a different material shows the physical block. Restoring a declared `BlockData` restores the model in the same loaded chunk. Returning to the previous state keeps the revision and animation phase. Returning to a different declared state emits the usual `NATIVE_STATE_CHANGE`.

For melting, burning, leaf decay and material changes through `BlockFormEvent` or `EntityChangeBlockEvent`, `Lifecycle.allow` receives `NATIVE_REPLACEMENT` and can veto it. Examples include mud drying into clay and an enderman trying to pick up a block. A burn includes the ignition position in `source` when the server provides one. Entity-driven changes include the entity UUID in `actor`. After the server applies the replacement, Bridge removes the instance and its model and delivers the previous instance to `Lifecycle.observed`. A later vanilla placement at that position starts with its own state.

If the chunk unloads with saving enabled after the physical replacement, Bridge removes the saved entry during unloading. In this case, `Lifecycle.observed` runs in the unload tick.

For item placement, assign a `CustomItems` ID from the same owner to `Definition.placementItem`. The item must place one native block with `BlockData` matching a declared state. Paper or Leaf checks placement, consumes the stack cost and notifies protection plugins. A veto from `Lifecycle.allow` cancels placement. After success, Bridge stores the properties, registers the physical instance and shows the model to viewers.

If a plugin updates the definition while Minecraft is committing an approved placement, Bridge saves the state and properties from the placement request. It uses the model from the current definition when its carrier matches the placed block.

`Definition.behavior()` defines ordered interaction regions and sounds. Each region uses two corners in block-local coordinates. On right click, `BlockEvent.hit()` reports the position, face, hand and ID of the first matching region. An interaction check can allow one region and deny another. Targeting uses the carrier's native geometry.

`PLACE`, `USE` and `BREAK` sounds take a sound ID, volume and pitch. Bridge plays them in the blocks category after successful placement, main-hand use or breaking. The ID can name a sound from a resource pack. To let players waterlog and drain a block with a plain bucket, put the dry and wet variants of the same carrier in one `nativeStateGroups` group. `Lifecycle.allow` receives an `ENVIRONMENT` event with the player and the proposed instance in `after`. `Lifecycle.observed` receives `NATIVE_STATE_CHANGE` once the block changes. Bridge protects stationary carriers from fluid flow and pistons. The API can also select a `waterlogged=true` state directly.

Disabling the owner releases registrations and removes projections while preserving carriers and their properties. Model updates are batched for chunks sent to the viewer. Modeled states use stable solid carriers without block entities and run on the Paper or Leaf owner thread.

## Mobs

To check a mesh authored in Blockbench, export a static GLB 2.0 pose and build a catalog with the ExpertBlockbench adapter. Run these commands from the adapter's project directory with your GLB and Bridge 5.0.0 JAR paths.

```powershell
python adapters/bridge/catalog_input.py model.glb mob-sdk.tsv
java -classpath "expertbridge-core-5.0.0.jar;expertbridge-api-5.0.0.jar" adapters/bridge/BridgeCatalog.java mob-sdk.tsv mob-catalog.zip bridgeexamples:authored_model
```

Install `expertbridge-visual-examples-5.0.0.jar` and place the ZIP at `plugins/ExpertBridgeVisualExamples/mob-catalog.zip` before startup. The example accepts one mesh in the `bridgeexamples` namespace. Run `/bridgevisual authored <player> <huskUuid>` to bind the imported body to an existing Husk in the viewer's world. Run `/bridgevisual clear <player>` to release the binding.

If the GLB has animations, bake a clip file from the same GLB with the same `--scale` and `--parts` options used for geometry. Run the converter from the ExpertBridge repository.

```powershell
python tools/import-glb-mob-clips.py model.glb mob-catalog.zip mob-clips.tsv --clip idle --loop idle --clip deploy
```

Place `mob-clips.tsv` beside the ZIP. The example checks the catalog's SHA-256, loads tracks with the public `CustomMobs.Clip` API and maps `idle` to the corresponding mob state. Run `/bridgevisual authored-play <player> deploy` to trigger the second clip. In the absence of a clip file, the example plays a sample motion on one node.

The converter supports `LINEAR` translation, quaternion rotation and positive uniform scaling of rigid parts. It accounts for parent motion when baking into the flat catalog. A Bridge track holds up to 16 keys. The JSON written to standard output reports the maximum error for each clip at the source key times.

The first clip on an already visible replacement body node blends from its authored pose over 150 ms. When the model first appears to a viewer, its clip starts at the current server phase.

When registering a variant, `node.model()` and `node.tip()` must index entries in that node's `Visuals.Part.models()`. Bridge uses `MOB_BODY` for the root attachment. `Owner.register()` reports invalid node state with the node name.

Register assets with `Visuals`, then declare a `CustomMobs.Definition` with a vanilla entity type and variants. A variant specifies the asset, scale, transform, node states, body mode and clip library. `Owner.spawn` creates a server entity in a loaded chunk. `Owner.bind` attaches a definition to an existing entity of the matching type.

Applying a variant sets the effective `Attribute.SCALE` to `scale`, accounting for existing modifiers. Closing the binding removes Bridge's transient modifier. To reapply the scale after another plugin changes the attribute, call `Mob.setVariant()` with the current revision and variant. If the scale is unattainable, binding returns an empty result or the variant change returns `false`.

For a mesh-backed node, keep its existing `Model.group()` and add a simpler part to the same `VisualMesh.Asset` with the key `VisualMesh.detailPartKey("body", 16)`. Each successive distance needs fewer triangles. For vertex-keyed groups, use the same timeline and frame count, with suffixed frames such as `VisualMesh.detailPartKey("kfloop_1200_body_1", 16)`. All variants use the mesh's embedded texture and count toward its part, geometry and encoded-size limits. The client selects geometry by camera distance without resetting node clips or changing the native mob. Earlier mesh clients keep using the base group.

`Mob.setVariant` updates the server's scale when the expected revision matches. Bridge adds a temporary `Attribute.SCALE` modifier to the entity and preserves the attribute's base value for world saves. The platform calculates width, height and eye position based on the type and pose. `Mob.bounds` reports these measurements. `transform` controls the visual model. `Body.REPLACE` hides the vanilla body and its layers when every visible replacement part is ready. The client uses each `VisualMesh` part's geometry and current pose for frustum culling. Names, leashes and shadows remain native. Visible replacement parts receive the vanilla Glowing outline in the entity's team color. A mob hidden from the viewer by invisibility follows vanilla invisibility and outline rendering. When Visuals v20 or the model is unavailable, the vanilla mob is visible. The four-argument convenience constructor uses `Body.OVERLAY`.

On chunk unload, Bridge removes the client models and retains bindings for persistent entities in memory. Loading the entity restores its variant, revision, server scale and clips that are still active. `Mob.bounds()` returns an empty result during unload. `Mob.close()` can close the binding while the entity is unloaded. Bindings for non-persistent entities close on unload. After a server restart, the owning plugin registers the definitions and binds its entities again.

A native teleport that keeps the entity UUID carries its binding to the new world. At the next binding update, Bridge restores its transient scale modifier, removes the old visual instances and sends the model at its current animation phase to new-world viewers.

A clip contains named node tracks of equal duration. Bridge interpolates keyframes and blends adjacent clips. Use `Motion` to bind locomotion, attack, damage and death. `mob.play("cast", 1.25)` plays a registered clip at 125% speed for all tracking clients. Tracks for separate nodes play simultaneously. When tracks overlap, clip priority and start order determine which track wins. `mob.stop("cast")` resumes the base animation or the next active clip. Damage and other gameplay remain authoritative on the server.

When a variant changes, clips started with `Mob.play()` keep their phase and speed if the clip's name and definition still match. `Mob.stop()` can cancel an active clip on an unloaded mob while its binding still exists.

`Motion.ATTACK` starts on a confirmed melee strike or projectile launch, so ranged attacks are visible when the mob fires. During a jump Bridge uses `JUMP` up to the apex, switches to `FALL`, then resumes ground locomotion on landing.

The final argument of `CustomMobs.Variant` maps model nodes to real equipment slots. For each node use `new CustomMobs.Equipment(slot, Map.of(itemId, modelIndex))`. The index selects from `Visuals.Part.models()`. Bridge looks up the custom item ID first, then its material ID. An empty slot or unknown item hides the node. An equipment change switches the model in the same instance and preserves its attachment and clip. Multiple nodes can share a slot to represent different parts of a set.

The death track replaces active tracks at the confirmed server death event. A viewer who begins tracking later receives the current phase of the death clip while the native entity still exists. Plugins can raise the priority of a damage track on a living mob while keeping death playback authoritative.

## Network visualization

Obtain `NetworkVisuals` from the Bukkit `ServicesManager` and create a network with `create(pluginName, style)`. Call `prepare(viewer)` before opening the view and wait for `ready(viewer, dimension)`. `Style` supplies display palettes for flow states and cargo models.

`View.energy(id, edge)` sets the endpoints, state, color index, intensity and pulse frequency of a segment. Update individual segments by ID. With `View.cargo`, provide a route with up to five segments, starting distance and speed. A speed of zero holds cargo in place. Cargo waits when it reaches the end. Supply the next subroute for a longer journey. Place transparent channels separately as physical blocks. Closing the view or disabling the owner removes the displays.

The fifth `Cargo` argument defines pauses at internal waypoints. For example, `Map.of(1, 30)` pauses cargo at the first waypoint after the start for 30 server ticks. It then resumes moving. Waypoints behind the starting distance are skipped. To stop or change speed manually, send the same cargo ID with the current distance and new speed. The server plugin confirms the actual delivery.

For larger networks, pass up to five edges to `View.energyGroup(id, edges)`. Each group uses one of the 192 shared entries and updates by its own ID. A 512-segment network needs 103 groups. Keep group IDs and edge order stable between updates. If the queue is full, retry on the next tick. Bridge renews segments for as long as their view remains open.

## Interactive map

`UiMap.Scene` opens as a `UiDocument.Kind.MAP` node in a standard or styled window. Use `uis.capabilities(player).filter(c -> c.supports(document))` to check schema 40. An older client can receive a separate document with text and buttons.

In a column with `UiDocument.VIEWPORT_WINDOW`, the map takes the available height and rearranges the layer buttons to fit the window. In a styled window, set dimensions in the layout rules.

```java
var extent = new UiMap.Extent(0, 0, 160, 100);
var field = UiMap.Tile.field("density", extent, 2, 2,
        List.of(0.0, 0.4, 0.7, 1.0),
        List.of(new UiMap.Stop(0, 0xff142c46), new UiMap.Stop(1, 0xff96a95e)));
var station = new UiMap.Marker("station", new UiMap.Point(80, 50),
        0xffefda8a, "Station", "Observation post", true);
var layer = new UiMap.Layer("field", "Density", true, List.of(field), List.of(), List.of(station));
var map = new UiMap.Scene("survey", extent, List.of(layer));
var atlas = UiNodes.node("atlas", UiDocument.Kind.MAP).at(8, 24).size(280, 160)
        .text("Survey map").map(map).action(new ActionId("survey:select")).build();
```

Build the document per viewer and include only permitted layers in `Owner.open`. A layer marked initially hidden is still sent to the viewer. `Tile.field` converts values or noise to ARGB before sending. Define areas and regions of uncertainty with an `Area` outline, fill and hatching. A positive area lifetime starts on first client receipt. Repeating the same definition keeps its original expiry.

To update cells, use `Scene.withTile(layerKey, tile)`, build the next document with the same node and map keys, and call `Owner.update`. The UI revision carries the updated document. Using the same map ID preserves zoom, position and layer selection. The node action contains the chosen marker ID. Bridge validates both the marker and the document revision. Recheck the viewer's gameplay permissions in the handler. Call `Owner` on the server thread.

Scroll to zoom, drag to pan and use the buttons above the map to toggle layers. A focused map also supports the arrow keys, plus, minus, Home and digits. Brackets select an available marker and Enter submits its ID. A map holds up to 8 layers, 24 tiles with a combined total of 8,192 cells, 24 areas and 64 markers. A document can contain up to four maps and still follows the overall snapshot limit.

## Timeline

On a server with local world access, check `bridge.hasCinematics()` and register with `bridge.cinematics().register(plugin.getName())` on the owner thread. `owner.play(program, audience, leadTicks)` sets one start tick for the entire audience. Each run has its own UUID. The server sends clock synchronization during playback and clients start tracks from confirmed server ticks.

```java
var title = new Cinematics.Caption(0, 60, "The port is open", 0xffe6ba, 24,
        Cinematics.Transition.SLIDE_UP);
var shade = new Cinematics.Screen(0, 30, 0x00182036, 0x50182036,
        Cinematics.Transition.FADE);
var sound = new Cinematics.Audio(8, 30, "minecraft:block.note_block.chime",
        Cinematics.Channel.SOUND, 0.65f, 1, false);
var program = new Cinematics.Program("minecraft:overworld", 80, true, List.of(title, shade, sound));
var run = owner.play(program, Set.of(firstPlayerId, secondPlayerId), 12);
```

`Environment` changes the viewer's sky and horizontal fog. `Particles` adds a managed emitter. `Audio` accepts a Minecraft sound event or one from an installed pack. Use the `MUSIC` channel for music. Effects are released at track completion, on `run.close()`, on owner disable or when the viewer changes world. Call `play` with the same program to replay.

Use `Track` to connect effects from other APIs, including `WorldVisuals.Program`, animated models and HUD. `Effect.open(view)` receives the viewer ID, elapsed track ticks and reduced-motion preference. Return a `Lease` that releases the resources for that viewer and run. Prepare resources before `play` when needed. For example, use a track to open a prepared world program with an animated model.

```java
var track = new Cinematics.Track(10, 70, view -> {
    UUID instance = UUID.randomUUID();
    var state = new WorldVisuals.State(instance, 1, preparedProgramId, "minecraft:overworld",
            anchor, Visuals.Rotation.IDENTITY, view.elapsedTicks() * 50L,
            view.reducedMotion() ? 0 : 1, WorldVisuals.Clock.SERVER_TICKS, 17, List.of(), 5000);
    if (!worldVisuals.state(view.viewer(), state)) {
        throw new IllegalStateException("Prepared visual program is unavailable");
    }
    return () -> worldVisuals.stop(view.viewer(), instance);
});
```

An `Event` runs once on the server and receives the original audience regardless of client preferences. The `optional` visual mode respects the optional-scenes setting. Reduced motion keeps captions static and suppresses screen fades, animated sky tint and built-in particles. The player retains ordinary controls.

## HUD placement and the demo station

UI schema 41 adds an optional `UiHudPlacement` to HUD documents. Set an anchor at a corner or the center of the upper or lower edge, dimensions, margin and priority. When panels overlap, the client places higher priority panels first and looks for space for the others. A panel that does not fit remains hidden until the layout changes. Equal priorities are resolved by document ID. A `UiHudProgram` receives the assigned panel dimensions as `WIDTH` and `HEIGHT`.

```java
var placement = new UiHudPlacement(UiHudPlacement.Anchor.TOP_RIGHT, 50, 160, 27, 8);
var document = new UiDocument(template, UiDocument.SCHEMA, root, UiDocument.Surface.HUD, placement);
if (uis.capabilities(player).filter(c -> c.supports(document)).isPresent()) {
    owner.hud(player, document);
}
```

Send a standard HUD to older clients. Existing absolute-coordinate programs retain their layout. Assign placement to each program that needs to participate in the shared layout. Hiding a HUD root frees its space.

If `Owner.hud` returns `false` for a supported document, retry on the next tick. You can resend an accepted snapshot with its revision as long as the contents match.

The `content-demo` module supplies `/bridgecontentdemo station`. Bring copper ingots and quartz, load the station and select a recipe and quantity. The server reserves materials when work starts and places the result in the output slot on completion. `/bridgecontentdemo slots` adds the same slots to the standard survival inventory and uses Minecraft's native cursor. `hud` shows processing progress and remaining materials, `map styled` opens a map with a prepared style pack, and `scene` plays a short sequence for nearby viewers.
