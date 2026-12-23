# Custom items and equipment models

`CustomItems` is available through the Bukkit `ServicesManager` in ExpertBridge 5.0.0 on Minecraft Java 1.21.11. Open `owner(plugin.getName())` on the Bridge owner thread. Item and pack definition IDs share the `ContentRegistry`. Closing the owner releases its registrations and withdraws its pack offers.

## Preparing the model

Build a standard Minecraft 1.21.11 resource pack. Blockbench exports Java Block/Item models to `assets/<namespace>/models/item/`. Define item model selection in `assets/<namespace>/items/`. The model JSON can set separate transforms for first person, third person, inventory and dropped items. Use `minecraft:display_context` to select a separate 2D icon. Animate textures with `.png.mcmeta`.

Define armor equipment models in `assets/<namespace>/equipment/`. The `humanoid` and `humanoid_leggings` layers use their corresponding directories under `textures/entity/equipment/`. Minecraft applies these textures to its native equipment geometry.

Call `NativeModelPack.inspect(id, revision, bytes)` on a worker thread to index item and equipment JSON and compute SHA-1 and SHA-256 for the exact ZIP under size and entry limits. Minecraft validates the materials and resolves model references during resource reload. `registerPack` associates the index with the owner. `offerPack` supplies the URL and SHA-1 to the native Minecraft downloader. Check `packReady` for the viewer before showing custom models. `presentation(viewer, item)` returns a copy with the carrier model when the pack is still unavailable. Use it for server GUIs and other per-viewer presentations. Vanilla inventory synchronization uses the server stack.

When one screen uses Bridge resources and native models, call `ResourceProfiles.Provider.prepare` and `offerPack` from the same server handler. For clients with GUI-resource support, Bridge processes resource profiles before issuing native pack offers. Packs already announced can apply in one reload. A successful `offerPack` means the request was accepted. Use `packReady` to confirm that the viewer applied the current revision.

Bridge closes groups of `CustomItems` pack offers automatically, including through Velocity. If your plugin sends ordinary packs directly, call `visuals.expectVanillaPack(playerId, packId)` before each vanilla offer and `visuals.finishVanillaPackBatch(playerId)` after sending the entire group. ExpertResourcePacks can apply the group when it has received all announced offers and they are ready. Vanilla still handles consent and download results.

## Item state

`Definition` connects the ID, revision, vanilla carrier, item model, optional armor layer, durability and cooldown. `State` provides a charge between 0 and 1, an sRGB color, glint and lore. Each Custom Model Data list uses index 0 for its respective charge float, color or glint flag. A model can use `minecraft:range_dispatch` for charge stages. Visual updates preserve vanilla durability.

`create` and `update` use the server-side `ItemStores.Item`. Use `PaperItems.encode/decode` to convert a Bukkit ItemStack. Supply the current stack from the server slot and its expected revision when updating. Bridge compares that revision with the input snapshot. The owner applies the returned stack to the inventory and enforces gameplay rules. PDC tags select the definition and should be treated as identifiers.

`preview` returns the full item stack JSON for `UiItemGrid`. `startCooldown` uses a Minecraft cooldown group keyed by the definition ID and rejects another start while that cooldown is active.

## Custom geometry on worn armor

The third argument of `Armor` accepts a `Visuals` asset ID. The asset may use authored meshes with multiple parts, materials and transforms. The equipment pack defines the native layer and the appearance on unmodified clients. Use a transparent resource-pack texture if the design calls for a transparent native layer.

`trackEquipment(wearer)` associates a living entity's equipment with the owner's definitions. Bridge selects the model for the current slot and attaches it to `BODY_ROOT`. Asset parts can name their own bones. The binding exposes the visual instance ID to the animation API and ends when closed or when the entity dies or unloads. Removing the armor removes its custom geometry. The server allows up to 128 active bindings.
