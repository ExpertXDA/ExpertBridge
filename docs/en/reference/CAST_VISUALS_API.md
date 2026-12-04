# Declarative surfaces and first-person presentation

[Русский](../../ru/reference/CAST_VISUALS_API.md) · [Visual API](VISUAL_API.md)

Visuals v7 introduced these features in ExpertBridge 1.3.0-dev.12. This reference describes that contract for Minecraft 1.21.11 and Java 21. Clips, layers and final sockets use the [Animation API](ANIMATION_API.md). The consuming plugin owns its spell names, formulas and gameplay rules.

## Preparation and backend selection

`registerMesh(VisualMesh.Asset)` and `register(Visuals.Asset)` register immutable assets. `prepare(viewer, asset)` sends them ahead of instance creation. `ready(viewer, asset)` becomes true after the client has verified all mesh hashes, decoded the PNG, created the native texture, resolved the model groups and acknowledged preparation.

The acknowledgement includes the epoch, asset ID, combined content hash and monotonically increasing request ID. A new snapshot resets readiness. Acknowledgements for an earlier snapshot, hash or epoch are ignored.

```java
if (visuals.prepare(viewer, asset.id()) && visuals.ready(viewer, asset.id())) {
    visuals.put(viewer, instance);
    visuals.lease(viewer, List.of(instance.id()), 6000);
} else {
    // Keep the existing per-viewer vanilla fallback.
}
```

Choose one presentation backend per component and remove the previous instance before sending the replacement snapshot. Preparation can run while gameplay continues. Clients on Visuals v1–v6 receive no v7 assets and can still use their earlier components. Velocity rewrites scoped mesh and asset IDs and translates both readiness acknowledgements and readiness resets to the backend's original IDs, hash and request.

## Surface animation

`surfaceAt(viewer, new Visuals.Surface(instanceId, node, cyclesPerSecond, wavelength, minBrightness), elapsedMillis)` starts a brightness wave along `UV.v`. Geometry stays attached to the surface and keeps its pose, hitbox and depth testing. The client evaluates subsequent frames independently. A snapshot preserves the start time. Removal, generation change, lease expiry and Clear remove the surface.

Frequency accepts 0–4 Hz, wavelength 0.05–8 UV, and minimum brightness 0.1–1. Negative or non-finite inputs are rejected. Set frequency to zero for reduced motion. A minimum brightness of 1 keeps the surface fully lit. Native resources are limited to 64 meshes and 16 MiB of decoded texture data, with a separate 4 MiB encoded cache. Generated textures cannot evict other owners' resources.

## First- and third-person views

`presentation(viewer, new Visuals.Presentation(instanceId, offset, scale))` defines a peripheral view for the owner when using the ordinary first-person camera. Camera-space +X is right, +Y is up and −Z is forward. Bounds are ±1.25 for X, −1.25 to 0.5 for Y, −2 to −0.3 for Z and 0.1–2 for scale. This camera profile replaces the instance's world translation and rotation while retaining its scale and node animation.

F5 and detached camera restore the full world transform immediately. Other viewers keep the world attachment. `View.FIRST_PERSON` is visible only to the owner in ordinary first person, `View.THIRD_PERSON` is hidden in that mode, and `View.ALWAYS` is visible in both. Assets with FIRST_PERSON groups require Visuals v7 or later.

A single instance can use final-bone THIRD_PERSON surfaces and a small FIRST_PERSON marker with INHERIT. The marker covers the first-person cue. Rendering an effect directly on first-person arms or arbitrary armour also depends on the relevant renderer.

## Bone coordinates and item sockets

TORSO, LEFT_ARM, RIGHT_ARM and leg transforms are sampled after the final compositor. Public axes place +X to the right and +Y upward. The arm surface extends down along −Y. LEFT_HAND and RIGHT_HAND are final item sockets and include the additional item transform.

Author vertices in bone-local coordinates without applying a corrective shift or mirror. In Minecraft 1.21.11, the world-render path applies `Ry(pi)` in ItemDisplayRenderer, `T(-.5,-.5,-.5)` in `ItemTransform.NO_TRANSFORM.apply`, then `T(+.5,+.5,+.5)*Ry(pi)` in NativeVisualMesh. The transformations cancel and keep vertex `(0,0,0)` at the socket origin. Older assets may have baked-in offsets. For an XY seal with a Z normal, a rotation of `pi/2` around X places it across a straight forearm.

Animation clips use public axes. For an arm pointing along −Y at rest, positive X pitch swings it toward −Z. The native compositor converts the public quaternion to `(-x,-y,z,w)`.

## Leases and audience

`lease(viewer, ids, timeoutMillis)` extends a batch of existing instances. It leaves their timelines intact. On expiry the server and replica remove the instance, its surfaces, animations and children. Late Animate or Lease messages from an older generation cannot restore it. Snapshots carry the remaining TTL.

`Owner.playTo(target, layer, clip, playback, audiencePredicate)` evaluates the audience before sending the asset or Play message. The predicate runs on the platform thread. Losing visibility sends Stop with zero fade, and a predicate failure closes the playback. Other plugins on the same actor keep their own audience decisions. Existing callers can continue using `play`.

Core tests exercise stale acknowledgements, snapshot and proxy readiness, the local surface timeline, private playback, lease expiry and owner-only presentation. To verify a rendering regression, capture a frame from the actual client JAR and correlate the observer, asset and Play route.
