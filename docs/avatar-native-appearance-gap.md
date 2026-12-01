# Native appearance and preview: implemented source audit

## Evidence

- Original `AppearanceScreen.render`, lines 85–102, temporarily assigns the local AppearanceClient breast/arms/hair draft, calls `InventoryScreen.drawEntity` on the real local player, and restores draft globals in finally.
- `AvatarRenderer.usesRig`, lines 55–66, is controlled by downed/session/together/touch recipient/reaction/fading state. An appearance draft alone does not activate replacement.
- `AvatarRenderer.register`, lines 403–408, appends BreastLayer and PlayerHair.Layer to the native player renderer.
- BreastLayer lines 434–451 runs only outside usesRig, when visible/non-spectator and breast appearance enabled. It prepares the original rig with an empty pose, copies native torso via setPlayerTorso, renders only breasts using entityTranslucent and draws armor in COVER mode.
- `PlayerHair.Layer.render` runs only outside usesRig and attaches exact hair geometry to native head transform. It does not cancel other native features.
- `PlayerAnimation.touch` creates initiator reach only for zone11/mode1. The action4 picker excludes zone11. Therefore normal action4 initiator stays on the native player renderer; recipient uses replacement.

## Implemented Bridge path

The historical schema6 addition introduced explicit NATIVE_APPEARANCE mode and capability; the current Avatars API declares the negotiated version. ClientNativeAppearance keeps the native base and all feature layers, appending only frozen original translucent breast mesh, COVER armor, and hair. It selects classic/slim via copied skin metadata and hides the hat for enabled custom hair. Physics history is shared across native and replacement modes, with isolated GUI identities.

Native full-body preview uses an actual extracted AvatarRenderState and the standard GUI entity renderer. Inventory cursor display/camera quaternions were checked against original1.20.1 and mapped1.21.11 classes. Active replacement-scene preview re-evaluates draft breast/arms/hair against the canonical frame's captured pose, contact and physics, not an independent scene sampler. Source first-person head suppression remains in that scene preview.

Server and client resolve a parked native background lane underneath an exclusive foreground lane. Same-lane ownership stays exclusive. Native does not admit custom rigs; parked bindings cannot authorize contact or peer control. PaperNativeAppearance and PaperAppearanceController now wire saved global appearance, join/observer preparation and transactional Save. Appearance Save/Cancel/Esc closes the wheel route to gameplay; Hair Done/Cancel/Esc returns to the parent draft. These implemented routes are not native visual acceptance.

## Verification and remaining acceptance

The historical implementation checks are recorded in /workspace/scratch/a32507485d11/native-appearance-check/README.md and targeted-results.txt. Whole mapped source compilation and numerical/native geometry tests passed at that checkpoint. NativeAppearanceGeometryTest checks transformed breast vertices and UVs, exact shared HairMesh output and COVER-only equipment. NativeAppearanceBindingTest checks priority and authority. Actual GPU/Mixin visual parity is still required; the existing native transport permission blocker remains, without attempted network/security workarounds.

No dormant torso dents, facial mesh passes or zone11-only initiator reach were enabled.
