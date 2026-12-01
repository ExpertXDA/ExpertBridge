# LovsPlayer integration checkpoint (not visual acceptance)

This source extends the generic Bridge runtime for an authorized Paper port of LovsPlayer1.5.0. Consumer gameplay remains in the LovsPlayer plugin. Port clients run only the matching Bridge loader JAR, not a second competing LovsPlayer animation engine.

## Ownership and timing

- One canonical sampled actor pose supplies rendering, contact geometry, camera anchors and attached effects.
- Explicit native appearance grants preserve vanilla features outside scenes. An exclusive foreground scene replacement parks the background grant; teardown restores it. Parked grants cannot authorize contact or custom rigs.
- Scene clocks, staged readiness, revision ACKs, exact namespace ownership, consent and finite leases gate gameplay. Assets retain pins for live/parked avatars, editors, animation layers and media timelines.
- Collision filtering and mouse capture are separate leased capabilities. They do not derive game authority from the mere existence of a renderer, and do not change block collision or capture input outside an owned scene.

## Added generic capabilities

- Scalar programs, exact source-float and wrapped-angle interpolation, compact dense keyframes and bounded sampling/cache budgets.
- Segmented avatar recipes, native additive appearance, source contact deformation and local surface picking, equipment/first-person policy and native preview support.
- Paired constraints, authoritative actor roots, camera orbit/FOV and shared pose references.
- Declarative styled UI, native focus/pointer controls, bounded HUD drawing programs, resource/font/audio banks, lossless PCM streams and full chunked cue timelines.
- Current registered key labels and plain client notices, without executable commands or raw keyboard telemetry.

Current APIs negotiate their own versions. Earlier UI wire formats remain in use when optional extensions are absent. Unsupported peers fail admission instead of receiving a partially rendered scene. New specialized services are not automatically forwarded by the Velocity RemoteApi; standalone Paper is the current integration target.

## Verification and remaining limits

Source differential checks, actual mapped compilation, aggregate builds and independent lifecycle review are recorded separately from native acceptance. Current Bridge version is dev30-preview.7; the next LovsPlayer consumer is0.1.13-preview.8 and remains preacceptance. Exact source/build provenance and artifact hashes belong in the external release manifest. Unchanged Bridge artifacts may be retained after a consumer-only or documentation-only successor only when production-byte/artifact identity is verified explicitly. Earlier reports keep their own checkpoint scope.

Native acceptance is partial. Matching dev30/preview.7 artifacts completed scoped diagnostic command sweeps on all three loaders; ordinary UI/mouse, audio and the full multiplayer/visual matrix are separate gates. The preview.7 daytime paired-sleep offer failed admission; the preview.8 Paper eligibility repair still needs native daytime offer, REST and EXIT checks. The historical Java NIO denial is not a blanket description of later runtime status, and no security/network workaround is part of this update. Do not describe this preacceptance bundle as a verified full visual replacement.
