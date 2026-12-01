# Avatar equipment and first-person adapter provenance

The authorized recovered LovsPlayer 1.5.0 sources listed below are the geometric reference. Native adapter source is `minecraft-common/src/main/java/dev/expertbridge/client/ClientAvatarEquipment.java` and `ClientAvatarFirstPerson.java`. No original mod execution or desktop changes were used.

## Geometry retained

- Inner/outer inflation 0.5/1.0, lower limb X/Z inflation minus 0.02 and joint minus 0.04.
- Upper/lower arm and leg seven-pixel segments, two-pixel joint cover, original pivots, mirrored left UVs and half-Euler hinge rotation.
- Independent lower body/chest six-pixel halves; no Y inflation on split torso.
- HEAD slot head and hat geometry, including hat inflation plus 0.5 and UV (32,0). Original Minecraft 1.20.1 intermediary `class_970.method_4170` bytecode verifies both parts are enabled for the helmet.
- Both breast armor covers with original asymmetric padding (right 0.4, left 0.42), six original `TorsoMesh.breast*` faces and original 64-high UV normalization. These are deliberately not replaced with a generic cube atlas layout.
- Visibility follows all original ancestor bones. A hidden torso suppresses arms/head but does not suppress independently rooted legs.

## Native material path

The final posed vertices are copied into a fresh native `Model` / `ModelPart.Cube` adapter. It is submitted through real Minecraft 1.21.11 `EquipmentLayerRenderer.renderLayers`. That native renderer remains responsible for equipment assets, dyeable layers, trims, ordered glint, texture selection and use-player-texture layers. Equipment stacks are copied at frame extraction. Queued model rendering never rereads an entity, native player model, mutable profile or animation state.

This uses the actual target API where `Model.renderToBuffer` is final; overriding old model render methods would not work. `SnapshotCube.compile` is the supported native geometry endpoint and retains the provided material color, light, overlay and sprite-wrapped consumer.

## First-person contract

`Mask` and `HandPlan` are immutable decisions. Body view suppresses head/hair. Joined-arm views emit only the selected arm geometry but keep torso ancestors for transforms. Original together-walk submission happens once at MAIN_HAND even when the selected anatomical arm is offhand for a left-handed player. Cancellation must be enabled only when a valid matching-generation final frame is ready. Shared player/hand hooks and registry lifecycle belong to the main avatar runtime integration, not these adapters.

Camera-relative world transformation matches original walkHand/worldTransform; no alternate screen-space animator is introduced. PoseStack push/pop is guarded by finally. Adapters hold no ThreadLocal, mutable model singleton or actor cache requiring disconnect cleanup.

## Validation and remaining limits

Eight focused JUnit tests in `fabric/src/test/java/dev/expertbridge/client/AvatarEquipmentTest.java` exercise split-piece counts, helmet and slot masks, exact cover padding/UV, ancestor visibility, snapshot isolation, normalized posed normals, native delayed Model rendering/material color/light/overlay, handedness and first-person exception cleanup. Compiled and run against real mapped Minecraft 1.21.11 + Fabric/JOML/JUnit jars, not fake Minecraft stubs.

No live-client visual comparison, equipment resource reload screenshot, or real-GPU trim/glint image has been performed. Native-material delegation and headless geometry tests do not establish end-to-end visual parity. FIRST_PERSON/EQUIPMENT_FIT capability activation additionally requires complete shared-frame hook integration and its lifecycle tests.

## Source SHA-256

- `client/AvatarArmorModels.java`: `7871834e1f32e75a740336a7c83dfb562535ce66db3e3f1d2461883d2c7a8b4c`
- `client/AvatarArmorModel.java`: `a11a48685f654636d581dddfe9616cb170849f09147331579d5db3985c6ebd84`
- `client/AvatarArmorLayer.java`: `8e4158d67d4891076134bfbd12bc0b24a2d8259a4df9efd0340424c9ecc65d77`
- `client/AvatarRenderer.java`: `44ba4fca365bcddee85d3bba0214f23b954c51514c60aaf8818c545b5a440f65`
- `mixin/FirstPersonHandMixin.java`: `ea0f08ec7f3f10aa5aee6b821b97289c3096a152edb38669ef1dda2b18a89399`
- `mixin/SceneBodyMixin.java`: `9008a3e77295a0c6b5fd6f82cfac686a44764984bace1f1620aefec8ec2c18d0`
