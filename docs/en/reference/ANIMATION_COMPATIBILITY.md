# Third-party animators and custom player models

This page records compatibility work from ExpertBridge 1.3.0-dev.11 on Minecraft 1.21.11 and Java 21. Use the current [compatibility guide](../COMPATIBILITY.md) for release coverage.

## Pose order

1. Vanilla and installed animators, including Not Enough Animations, PAL and Emotecraft, calculate the player's regular pose.
2. Bridge applies its layers at the end of `PlayerModel.setupAnim`. Other humanoids, zombies and wolves use their own adapters.
3. `ADDITIVE` composes with the calculated pose. `REPLACE_REST` replaces only the specified bone channels, using mask and weight. Head and off-hand animation can continue while Bridge controls the other arm.
4. Stop, lease expiry and consent revocation remove the Bridge layers. The next frame uses the currently evaluated third-party pose.

Bridge priorities apply inside the Bridge layer stack. Compose shared movement with masks and additive layers. Skin and part visibility stay with the native model or installed customizer. A GUI preview owns its own pose state. Held items use native hand transforms, including wrist channels and the vanilla first-person hand.

## CPM, EMF and attachments

The Custom Player Models adapter runs after CPM resolves its roots, including `disableVanilla`. Bridge applies the difference between the evaluated pose and its own result, preserving nested transformations. The root channel reaches all limbs. Bends are applied to the recorded mesh in limb coordinates, including nested geometry.

For Entity Model Features the adapter runs after native CEM expressions. EMF 3.3.12 exposes an animation hook. EMF 3.0.12 uses a final callback in the root animation runnable. The adapter divides geometry around joints and preserves UVs, colors, lighting and normals. A zero scale is handled without invalid floating-point results.

PAL can animate a whole-player `body` matrix outside vanilla `ModelPart`. The optional socket adapter reads that matrix and pivot, so attachments follow its position, rotation and scale together with the final limb pose. It resolves optional classes only when PAL is installed. It keeps no manager or player reference across frames or worlds. An adapter failure is logged and pose negotiation can continue.

For a local offline-mode player, the visual identity resolver accepts the canonical `OfflinePlayer:<name>` UUID and the local server player-info UUID. The world and entity ID must still agree. Remote entities and NPCs retain exact UUID matching.

## Historical game verification

| Minecraft 1.21.11 profile | Combinations tested |
| --- | --- |
| Fabric 0.19.2 + Fabric API 0.141.6 | PAL 1.1.12 alone. Emotecraft build 176, PAL 1.1.12, Not Enough Animations 1.11.2 and 3D Skin Layers 1.11.4 together. Older Emotecraft build 163 and PAL 1.1.11. |
| NeoForge 21.11.48 | PAL 1.1.12 alone. Emotecraft build 176, PAL 1.1.12, Not Enough Animations 1.11.2 and 3D Skin Layers 1.11.4 together. |
| Forge 61.2.4 | Bridge without PAL or Emotecraft. |

Real graphical clients against local Paper 1.21.11 build 132 verified the active PAL layer, built-in Emotecraft dance, pause/resume, right-hand masking, additive quaternion, recovery on Stop, body transform and sockets. The extended run included previews, NPCs, zombies, wolves, scene markers and server entity position and bounds. The combinations establish coverage for those models and settings. Custom armor, accessories and other visual replacements require their own tests. The legacy Player Animator release was outside this matrix.

In that profile, Fabric Not Enough Animations 1.12.7 hit `ArrayList cannot be cast to AnnotationNode` during Mixin application even with Bridge absent. The accepted profile used NEA 1.11.2. Some NeoForge 21.11.48 joins also reported `Duplicate handler name: neoforge:vanilla_filter`. The historical report keeps the failed attempts and successful repeats.

See [PAL 1.21.11](https://github.com/ZigyTheBird/PlayerAnimationLibrary/tree/1.21.11) and [Emotecraft 1.21.11](https://github.com/KosmX/emotes/tree/1.21.11).
