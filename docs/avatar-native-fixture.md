# Historical internal native renderer fixture

The examples and assertion counts below are retained from an earlier checkpoint, including its then-current avatar API version and UI schema. They are **not current version declarations or final acceptance results**. The current API source is authoritative for negotiation; use [foreground render policy](avatar-foreground-render-policy.md), [native appearance source audit](avatar-native-appearance-gap.md) and the current Paper integration docs for the implemented paths. Sleep/affection effect consumers now exist; the historical “separate requirement” is not a claim that they are absent.

Latest native acceptance is still not_run after the earlier Java NIO permission denial. No new game, graphics, audio or network attempt is certified by this documentation update. Working versions remain temporary previews until review/freeze.

## Original fixture and checkpoint evidence

### Internal native renderer fixture

This is a verification checkpoint, not a visual-parity certification or production release.

## Generic profile and binding

Use the same ExpertBridge API instance and owning plugin namespace throughout. Avatars.VERSION is now 2 (binding placement is encoded and acknowledged).

```java
var params = new java.util.EnumMap<Avatars.Parameter, Double>(Avatars.Parameter.class);
params.put(Avatars.Parameter.FIRST_PERSON_VIEW, 1D); // 1 body, 2 left arm, 3 right arm
params.put(Avatars.Parameter.HAIR_ENABLED, 1D);
params.put(Avatars.Parameter.HAIR_AXIS, 2D);
params.put(Avatars.Parameter.HAIR_MOTION, 8D);
params.put(Avatars.Parameter.HAIR_BONES, 4D);
// NATIVE_FEATURES and NAME_TAG default 0, matching the original replacement renderer.
var recipe = new Avatars.HumanoidRecipe(params, Avatars.RootAnchor.CENTER, 0, "", 1);
var profile = new Avatars.Profile("native-fixture", Avatars.Mode.REPLACE,
    java.util.Set.of(), java.util.List.of(), recipe);
var ownerId = new ActionId("fixture:avatar");
var hash = api.avatars().registerProfile(ownerId, profile);
var placement = new Avatars.Placement("minecraft:overworld", x, y, z, yaw, .9375f);
var binding = api.avatars().bind(viewerUuid, spawnedActorUuid, ownerId, hash, 30000, placement);
```

Check viewer support accepts(profile) before binding. Wait for bindingReady(viewerUuid,binding.token()) before dependent animation/control/contact actions. A placement change requires a new binding. Renew preserves placement but increments revision; fresh bindingReady waits for the new ACK. Existing authorized contacts use their minimum acknowledged revision.

Use player inventory equipment normally; armor is copied from the actual AvatarRenderState and uses the native equipment asset/dye/trim/glint renderer. Skin comes from actual PlayerSkin, so use the same local diagnostic texture in the test clients. Test classic and slim models separately.

## Same-clock animation

Use AvatarRigSchema.rig() exactly. The fixture clip can be constructed as:

```java
var rig = AvatarRigSchema.rig();
var clip = new Animations.Clip(new ActionId("fixture:turn"), rig, 2000,
    java.util.List.of(), java.util.List.of(),
    java.util.List.of(new Animations.ScalarTrack("bone.chest.ry",
        Animations.ScalarUnit.DEGREES, Animations.CurveInterpolation.MONOTONE_CUBIC,
        java.util.List.of(new Animations.ScalarKey(0, 0),
                          new Animations.ScalarKey(1000, 35),
                          new Animations.ScalarKey(2000, 0)))), 0, 2000);
var owner = api.animations().owner("fixture");
owner.registerRig(rig);
owner.registerClip(clip);
var layer = new Animations.Layer("avatar", 0, Animations.Blend.REPLACE_REST, 1,
    java.util.Map.of(), 0, 0);
// Register/track the real spawned actor using the existing platform TargetProvider.
// Its viewers() bindings must name the exact entity UUID, entity ID and dimension.
owner.play(target, layer, clip.id(), Animations.Playback.ONCE);
```

The server target admission must resolve the viewer's acknowledged installed avatar profile. Do not bypass this with a globally accepted custom PLAYER rig. Registering an asset alone is not permission to bind arbitrary actor identities.

Original role fixtures additionally set ROLE_INITIATOR and ROLE_DUET per role. Ordinary authored poses are converted once after sample composition. Transition expression outputs are already converted and bypass that step. scene.joinWeight defaults to 1; it is authoritative scene data, not a new client timer.

## Required checks

- Validate all mixin target descriptors during actual client startup, not just javac.
- Body UVs/limb seams/head/slim width against original; outer-layer alpha diagnostic skin.
- Native chest/legs/feet/head armor, helmet second cube, dye/trim/glint.
- Hair skin UVs, strips, inertia/gravity and first-person head/hair omission.
- First-person body and selected anatomical arm; no second generic hand overlay.
- Frame-local contact grant only after consent and two acknowledged actor bindings. Camera input alone must never activate contact.
- Camera/body/contact share placement and one frozen pose. Test transition endpoints and an origin beyond one million blocks.
- Native cape/elytra/held-item/arrows/name-tag passes are suppressed by default for this imported recipe. Sleep hearts remain a separate scene-effect requirement.

Current checks: 4,404 native geometry assertions and 231 avatar API/wire/server assertions. Latest complete API/core/minecraft-common compilation passed against actual mapped Minecraft1.21.11 dependencies, including the current schema27 UI source. Camera HEAD offset (0,+.25,0) with zero local angles exactly corresponds to the original head matrix eye (0,-.25,0), because public bone axes include local Z180; regression checks cover this conversion. No screenshots have yet established visual parity.
