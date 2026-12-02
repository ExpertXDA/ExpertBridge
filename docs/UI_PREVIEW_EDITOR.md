# Native preview editor (UI schema 26)

PREVIEW_EDITOR is a WINDOW-only leaf with a UiPreviewEditor control and one registered
Uis ActionId. It is a local avatar-recipe preview plus normalized attachment handles,
not a slider substitute and not a second rig renderer. The same profileHash identifies
an existing registered shared-avatar recipe. Actor Optional.empty selects the local actor.

The immutable control contains up to 32 finite named parameters and 8 handles. Each handle
specifies a normalized node rectangle, X or Y axis, min/max, optional quantization step,
and mouse button 0–2. Handle parameter names must exist in the initial map. Up to 4 preview
editors fit a document. Rectangles/UVs are finite and bounded to [0,1]; parameter magnitude
is capped at 1e 6. The preview viewport is also normalized. The optional skin canvas specifies
UV region and grid divisions 1–32. Native skin texture comes from the shared preview frame.

For original hair settings, use parameter `hair.axis_y` range 0–8, a Y handle spanning the
skin canvas, and skin UV (40,8,8,8)/64 for the initial side. Other sides U=32,56,48.
The source gains are yaw += float(dx)*0.85f, pitch clamp(pitch+float(dy)*0.7f,-45,45).
Initial view 22°/-10°; smoother uses float(1-pow(.68,dt)) with dt in game ticks and ignores
negative or >5 tick discontinuities. These float operations are tested against source.
Changing viewRevision and facingYaw selects a shortest-path face rotation. Original
face order is 0,-90,180,90. Ordinary buttons elsewhere in the document can request that
view change. The shared recipe provider owns gravity/head-tilt/hair-inertia evaluation.

Handle click/drag updates the local parameter map immediately. Release of its exact mouse
button submits `parameter=value` through the existing Uis ready/revision/action/pending
protocol. Rotation is local only and never submits a gameplay action. No per-motion network
packets. Server action validation checks the named handle, finite number, range and step;
the consumer must still validate permissions, target, session and application policy.
Slider changes can arrive as ordinary snapshot parameter updates and immediately replace
the local draft. A returned DISPATCHED result is transport acknowledgement, not proof that
consumer settings were saved. Rejected results restore server snapshot values.

Escape/close/removal, focus loss, overlay, UI disable, resize, replaced profile/actor,
changed handle specification, action identity or disabled node cancels active gestures.
Only the matching button can end a gesture. A removed screen cannot later commit. Local
preview state is isolated by(session,node) and closed through the provider. While pending,
new editing is blocked; the previous UI input-isolation fix prevents context-gameplay leaks.

## Shared avatar provider boundary

ClientAvatarPreview.Request is immutable and contains session/node/actor/profileHash,
parameter map, smoothed View and time. Provider.evaluate returns an immutable Frame or
unavailable; Provider.render consumes that frame using the shared native avatar renderer.
The UI never creates an approximate vanilla model or recomputes a parallel rig. If the
provider is absent, client UI negotiation is capped at 25. If a requested profile cannot
render, the viewport explicitly says unavailable and handles do not accept input. Native
provider registration must happen before UI feature negotiation.

UI source owns only normalized skin canvas/handle drawing and gesture state. The native provider is registered by ClientRemoteUi before negotiation. It uses the
shared imported profile evaluator, immutable frame submission, and request-supplied
world time. Recipe and resource readiness are checked before drawing. Runtime Mixin
application and GPU output still require an in-game check. Exact hair
inertia, head-only framing, face selection controls and consumer Save/Cancel policy are
not proven by the gesture primitive alone. Actual in-game visual/input acceptance remains
required even after mapped compile and headless tests pass.

## Tests

UiPreviewEditorTest includes 10,000 bitwise source-differential rotation/smoothing steps,
10,000 exact float axis mappings, wrong-button/one-shot commits, cancel/dispose/time jumps,
normalized bounds, quantization, immutable maps, action validation, wire and schema guards.
