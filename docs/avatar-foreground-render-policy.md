# Foreground source rendering policy

This is a source/mapped-code and CPU-only verification checkpoint, not pixel parity or native Mixin acceptance.

## Boundary

An admitted, non-spectator replacement is handled at `LivingEntityRenderer.submit` HEAD, before sleeping-bed eye translation, living scale, shake/death/upside-down/spin rotations, avatar flying/swimming rotations, native 0.9375 scale or model translation. `AvatarForegroundTransform` owns the frozen source root and the source yaw/mirror/scale/−1.501 transform. No native flags are cleared or overwritten to approximate this boundary.

The hook removes the current dispatcher's render offset from a balanced local pose, then applies the source world policy. Frozen skin/hair, Bridge equipment and attached text all receive that pose. Optional native feature layers retain the native `setupAnim` preparation and existing explicit feature policy; native armor remains separately suppressed in favor of frozen Bridge equipment. An invisible foreground actor submits no body/features. Spectators and states without an admitted frame remain native. Native additive appearance does not enter this hook.

After restoring the incoming pose, the hook calls `EntityRenderer.submit` exactly once with `invokespecial`, retaining native labels/leashes. It does not call itself or `LivingEntityRenderer.submit`. Dispatcher shadows remain outside the hook, including the native removal of render offset before the avatar shadow pass. Existing name policy and source visibility masks remain in place. Skin custom geometry did not gain a new outline pass.

`state.scale = sourceScale / 0.9375` remains native metadata; it is no longer multiplied into replacement geometry. That division was not itself a bug.

## Loader event compatibility

Exact cached Forge 61.2.4 and NeoForge 21.11.48 patched `LivingEntityRenderer` both insert cancellable living-pre and living-post events. A bare HEAD cancellation would lose these. `ClientAvatarRenderEvents` therefore wraps only the admitted replacement using platform-installed official callbacks, with Fabric's default no-op. Order matches patched native code: living-pre; balanced geometry/layers; `EntityRenderer.submit` labels/leashes; living-post. If pre cancels, no geometry, superclass or post runs. Exceptions do not synthesize a post. Both callbacks receive the original stack depth, with any listener pose edits retained. The incoming dispatcher offset is captured before living-pre.

Both patched `AvatarRenderer` implementations wrap their call to `LivingEntityRenderer.submit` in separate avatar/player pre/post events. Those wrappers remain untouched, including the outer post after a canceled living-pre. Nonreplacement/native-appearance/spectator paths execute their original native living events instead of the adapter, never both. The adapter does not emulate other mods' injections into the skipped method body; native compatibility remains a separate acceptance requirement.

The exact cached target inheritance, method descriptors and superclass calls were inspected without class initialization. New adapter and changed startup classes each compiled with Java 21 against the exact cached Forge/NeoForge dependencies. These isolated `javac` checks did not run Gradle, remapping, game startup or loader events. Evidence: `review-check/foreground-render-repair/loader-targets.javap.txt`, `loader-compile-results.json`, `forge-events.javap.txt` and `neoforge-events.javap.txt`.

## Deliberate source crouch differences

Original 1.20.1 `PlayerEntityRenderer.getPositionOffset` returns a fixed −0.125 Y for sneaking, independent of source rig scale. The old base `EntityRenderer.getPositionOffset` returns `Vec3d.ZERO`; it has no additional passenger offset. `EntityRenderDispatcher` applies the player offset before the canceled player renderer. Original `AvatarRenderer.renderPosition` contains only interpolated entity position, so source scene/together root compensation does not remove the dispatcher offset. Ordinary non-together rendering also translates −0.1171875 Y. These offsets are outside the source model scale.

The original camera/hand/contact helpers do not all use the dispatcher convention. The frozen policy therefore intentionally has distinct spaces:

- WORLD: −0.125 when crouched, plus −0.1171875 when ordinary and crouched.
- BONE_CAMERA: ordinary crouch −0.1171875, without dispatcher offset, matching `touchEye`.
- CONTACT and FIRST_PERSON: source root without either extra offset, matching source contact/world-arm helper convention.

These are not required to be equal in crouched cases. Uncrouched matrices are equal. The modern dispatcher uses `state.scale * −0.125`, so its offset must be removed before the fixed source offset is applied, especially at nondefault scale.

The ordinary branch is captured from the same explicit free-touch visual state that selects the ordinary pose, not inferred from missing transitions or pose values. Current producers were traced: free-touch recipient uses ordinary replacement; its initiator is native appearance; together uses peer control; downed/rescue roots and main/affection/sleep scenes are authored. The free-touch owner retains visual-state interest during its authorized visual tail. Foreground preview reuses the same frozen WORLD policy. Generic `NativeBones.get` attachments and ribbon body avoidance use WORLD. Only `NativeBones.camera` uses BONE_CAMERA, including the actual camera bone read and its FOV warmup. Cache entries include actor and request space, so extraction order or an equipment-socket upgrade cannot substitute camera anchors for world anchors. Both spaces still consume the same frozen avatar evaluation. `ClientCameraConstraints` uses `get` only to ensure that evaluation exists; its own source clearance matrix is unchanged. Contact and first-person submission consume their corresponding source spaces.

## Materials

Replacement skin and hair always use source `DEFAULT_UV`, mapped to `OverlayTexture.NO_OVERLAY`. Native `hasRedOverlay` is not copied into the frozen replacement. WORLD, BODY and both arm snapshots retain the same rule when collector execution is delayed. Native additive appearance already used this overlay and retains it.

Source hair has a distinct `SKIN_CUTOUT_CULLED` material mapped to `RenderTypes.entityCutout`. The generic `SKIN_CUTOUT` contract remains `entityCutoutNoCull`. Original `SharedHeadRig` uses entity cutout and emits both windings with opposite normals. In the mapped 1.21.11 pipeline, no-cull additionally enables `PER_FACE_LIGHTING`; the culled mapping preserves the source policy, but its actual pixel effect has not been measured.

Equipment does not inherit replacement overlay/color policy. `EquipmentLayerRenderer.renderLayers` still owns item dye/tint, glint and trim; its frozen model accepts the native color/light/overlay arguments unchanged.

## Evidence and verification

Original recovered sources: `client/AvatarRenderer.java` worldTransform 120–123, world draw 185–247, touchEye 318–339; `mixin/PlayerRendererMixin.java` 29–41; `body/SharedHeadRig.java` 687–704. Old dispatcher/player mapped decompilation is retained in `review-check/remaining-port-gaps/old-decompiled`. Current native mapped sources are in `native-appearance-check/source/new` and `review-check/remaining-port-gaps/decompiled`.

Permanent `AvatarForegroundPolicyTest` checks source matrices over multiple yaw/scale/crouch/ordinary values, incoming-offset compensation, restoration on failure, uncrouched local/remote/first-person matrix equivalence, hurt/unhurt source overlays for all frozen views, material separation, and exact mapped HEAD/superclass bytecode structure. Native nonstandard flags and every bed direction are covered structurally: the foreground hook/transform does not read or mutate them and runs before native setup. This is not an execution test of a transformed Minecraft renderer.

`AvatarRenderEventContractTest` adds normal/canceled/exception/invisible/default event lifecycle coverage. All 38 tests pass, including focused existing equipment, first-person, native appearance, preview-dynamics and binary32 integration tests. Fabric, Forge and NeoForge all include this common source; the mapped common compile and bytecode descriptors were checked, but native remap/build/startup on all three loaders and framebuffer comparisons remain pending. No game, graphics/audio, socket, download or native transport retry was run for this repair.

## World bone follow-up

Independent review caught and corrected an initial regression that applied BONE_CAMERA to every `NativeBones` consumer. In crouched cases this placed generic world attachments and ribbon avoidance 0.125 above rendered geometry. The original 38-test checkpoint remains unchanged in `review-check/foreground-render-repair`; the separate `bone-space-followup` package records this correction. Permanent `NativeBonesSpaceTest` checks rendered head-corner/attachment agreement, source camera asymmetry, both cache request orders, socket-upgrade isolation and actual call-site routing without starting Minecraft.
