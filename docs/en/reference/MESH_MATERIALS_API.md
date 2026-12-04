# Mesh lighting (Visuals v8)

This reference describes the material operation introduced in ExpertBridge 1.3.0-dev.13 for Minecraft 1.21.11 and Java 21.

## Choose a lighting mode

```java
boolean accepted = visuals.material(viewer, new Visuals.Material(
    instanceId, "seal_outer", Visuals.Lighting.EMISSIVE, 1.0f));
```

- `WORLD` uses `entityCutoutNoCull` with world light and directional shading.
- `EMISSIVE` uses the texture RGB with the material multiplier. It bypasses the world lightmap and directional shading.
- `brightness` is a finite linear RGB multiplier from 0 to 1. The default is `WORLD` at 1.
- The operation targets a registered bounded mesh MODEL node. Native item models, missing instances or nodes, and viewers below Visuals v8 receive `false`.

Materials are scoped to the instance and node. Updates coalesce and snapshots restore the current value. A new generation, attachment or asset, removal, lease expiry, clear and disconnect retire the material. Velocity maps the instance ID into its scoped identity. The v8 wire adds control tag 17 and older peers receive their negotiated frame set. Backend negotiation keeps the highest supported offered version.

`Surface` shading and material brightness multiply. Use `EMISSIVE` at 1 and omit `Surface` or set its `minBrightness` to 1 for constant brightness. Keep `Surface` below 1 when the effect should pulse.

## Rendering

In Minecraft 1.21.11, `entityCutoutNoCull` applies `PER_FACE_LIGHTING` and the lightmap. A directional multiplier of 0.4 changes RGB (255, 128, 64) to approximately (102, 51, 26) before the lightmap. `FULL_BRIGHT` only changes the lightmap component. The vanilla `entityTranslucentEmissive` pipeline still enables `PER_FACE_LIGHTING` in this version.

Bridge's emissive pipeline uses the built-in `core/entity` shader with `EMISSIVE`, `NO_CARDINAL_LIGHTING` and `NO_OVERLAY`. It keeps alpha cutout at 0.1, two-sided geometry, LEQUAL depth testing, depth writes and fog. A wall therefore occludes the model as usual. The operation changes rendering for the targeted mesh and carries only bounded material data. Pipeline cache entries retire with their dynamic texture.

Core tests cover numbers and budgets, negotiation, codec, coalescing, snapshots, surface clocks, generation, expiry and Velocity. The Fabric pipeline test checks the lighting defines and depth state. Framebuffer evidence is recorded separately for native rendering on the target loader.
