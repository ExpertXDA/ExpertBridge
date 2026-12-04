# Camera sessions

Standalone Paper and native-server adapters expose `api.hasCameras()` and `api.cameras()`.
Explicit proxy `RemoteApi` does not expose this extension and returns `hasCameras() == false`.
Check both API presence and `cameras.supported(player)` before starting. Old clients never receive
new camera frames: the extension is negotiated after client consent. Existing v1 packet IDs are unchanged;
36 is a new bounded extension envelope, not a change to previous payload layouts.

## Contract

`start(player, new ActionId("myplugin:camera"), pose, capturePointer, leaseMillis)` returns a random
session token. `update(player, token, pose, capturePointer, leaseMillis)` renews it. `stop(player, token)`
is idempotent. One camera can be active per player. Another owner cannot replace a live camera;
replacement by the same owner stops the old token. Keep the token private within the owning plugin.
All service calls and listener callbacks run on the owning server thread. Close listener subscriptions
on plugin disable and stop owned sessions. Leases are 50 to 30000 milliseconds; renew explicitly.

`Cameras.Pose(actor, bone, x, y, z, yaw, pitch, roll)` uses degrees. With a null actor,
coordinates are absolute world coordinates. With an actor UUID and no bone, offsets are relative to
interpolated entity position and rotated by entity yaw. With an actor UUID and bone, offsets use the
animated native humanoid bone frame, including scale, and orientation composes with that frame.
Offsets are in blocks (maximum 64 locally); world components are bounded to 30 million.
Bones use the existing native humanoid `Visuals.Bone` support. Unsupported/missing entities or bones
skip the camera override rather than inventing a substitute attachment. No arbitrary/custom model bone names.
No teleport, entity turn, game mode, saved perspective option, or selected camera entity is modified.
The actual Camera position, quaternion and basis vectors are set after vanilla setup every frame.
Vanilla setup restores them on the next frame after clearing the session.

`onPointer` reports raw accumulated mouse dx/dy before sensitivity, smoothing and inversion, aggregated
once per game tick. Capture suppresses vanilla player look only while a session requests it and the game
has focus, no screen/overlay, and a grabbed mouse. Opening chat/settings/inventory or losing focus stops
capture and discards queued deltas; the session camera itself can remain until stopped/expired.
No keys, text, mouse-button stream, or background pointer events are collected. Deltas are finite,
clamped to +/-32768. Server checks consent, epoch, token, strictly increasing sequence, lease and
40-event/second rate limit. Treat these as untrusted input; game mechanics must validate their own limits.

Disconnect, backend/epoch change, consent revocation, shutdown and lease expiry clear camera/capture state.
Failure to renew cannot trap the view indefinitely. Server and client enforce leases independently.

## Verification

`CameraTest` checks codec bounds, consent and negotiation, stale epoch/token/replay rejection,
lease expiry, rate cap, stop/replacement, namespaced ownership and thread confinement.
Live framebuffer, third-party camera compatibility and all loader runtime smoke tests remain separate
acceptance work; compilation/unit tests do not demonstrate in-game visual correctness.

Use `stopOwner(owner)` on plugin disable to clear all sessions for that identifier.
Camera overrides use detached rendering so the local body can be visible. They do not change the
saved first/third-person option or implement Lovs-specific first-person arm/body hiding. This generic
camera alone is not proof of Lovs-equivalent first-person visuals.
A one-time feature advertisement sent to old servers is harmless: the old BridgeServer catches
unknown Wire packet types as IllegalArgumentException and returns without disconnecting.
The local player resolver accepts its existing online/offline/profile alias using PlayerVisualIdentity;
remote actors remain strict UUID matches.

### Deterministic transform checks

`fabric/src/test/java/dev/expertbridge/client/CameraTransformsTest.java` tests the production pure
JOML helper for Minecraft cardinal yaw (0=+Z, 90=-X, 180=-Z, -90=+X), positive pitch down, roll
basis rotation, angle round-trip, orthonormal basis, actor yaw composition, and scale-before-rotation
bone offsets. These six tests and the three existing PlayerVisualIdentity tests passed under Java 21.
The actual mapped 1.21.11 jar was inspected with javap: Camera.setup has descriptor
`(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;ZZF)V`;
MouseHandler.turnPlayer is private with descriptor `(D)V`. Source confirms
handleAccumulatedMovement clears both accumulated deltas after turnPlayer; the mixin also clears
them immediately when cancelling to avoid leaving a pending delta. Runtime Mixin application and
first-person visual parity still require an isolated client smoke test.

## Perspective policy (camera feature schema 6)

`Cameras.Perspective.ALL` preserves existing behavior: authored fixed/cinematic poses can apply in every perspective. All five previously published `Pose` constructor descriptors remain available and default to `ALL`, including the twelve-argument constructor with `Control`. Existing compiled consumers do not need recompilation merely to retain their old behavior.

Use an explicit scoped copy when only first-person should be authored:

```java
if (!api.hasCameras() || !api.cameras().perspectiveSupported(viewer)) {
    // Do not start this feature on an older peer; explain the required client update.
    return;
}
var pose = new Cameras.Pose(actor, Visuals.Bone.HEAD, 0, .25, 0, 0, 0, 0)
        .withPerspective(Cameras.Perspective.FIRST_PERSON_ONLY);
var token = api.cameras().start(viewer, owner, pose, false, 10000);
// Renew using the same scoped pose, not a new unscoped legacy constructor.
api.cameras().update(viewer, token, pose, false, 10000);
```

`FIRST_PERSON_ONLY` leaves **both** native third-person modes' camera position and angles untouched. Pointer handling is native by default, unless a separate `LocalLook` explicitly opts into third-person input as documented below. Returning to first-person resumes the valid authored session immediately. It grants neither pointer capture nor mouse suppression, movement control or held-input authority. The example explicitly uses `capturePointer=false`. If capture is independently requested, it is inactive in third-person and queued deltas are discarded there.

This is distinct from `Orbit`, which intentionally manages third-person look. A scoped pose combined with `Orbit` is rejected; existing unscoped orbit behavior is unchanged. Do not use `Control(FREE_TOUCH_HELD, ...)` to obtain ordinary perspective scoping: that authority has separate held-grant requirements.

### Compatibility / change log

- Schema 6 introduced the perspective feature. Current clients advertise schema 7.
- `VERSION` and `LEGACY_VERSION` remain 4; `CONTROL_VERSION` remains 5. Current servers accept feature versions 4–7.
- `perspectiveSupported(viewer)` is false for versions 4/5 and for API implementations that do not implement the extension. `supported(viewer)` alone is insufficient for a scoped feature.
- Legacy wire set tags 1 and 4 retain their exact payload bytes for `ALL`. New scoped poses use tag 5 with a bounded perspective enum, optional existing control payload, and an optional local-look policy. The unpublished schema 6 includes this full layout; there is no compatibility promise for intermediate development-only tag 5 layouts. Unknown/truncated scopes or look policies fail closed.
- Scoped start on an older peer rejects without sending a scoped frame. Scoped update of an incompatible session stops it and returns false. Downgrades, unknown feature versions and epoch changes retire previous state.
- For scoped poses, deploy matching updated Bridge server and client artifacts. A server that rejects the client's feature advertisement leaves this camera extension unavailable.
- The accompanying Together walk/carry consumer now requires schema 6 for **both** participants and opts in on initial and renewal poses. Older clients must update; do not offer an unscoped substitute or an Orbit substitute.

Focused tests cover legacy constructor binary linkage, exact old wire golden bytes, scoped wire rejection, negotiated server admission, actual mapped client scope/advertisement bytecode, and existing reset/orbit behavior. Full fresh aggregate builds and native first-/rear-/front-person acceptance remain separate requirements. The local-look extension below supplies recipient look bounds; neither unit tests nor this API establish full original visual parity.

## Local bounded view offset (schema 6)

`localLookSupported(viewer)` independently advertises this extension. It is false by default and on schema 4/5. A pose may opt into `LocalLook(sensitivity, minimumYaw, maximumYaw, minimumPitch, maximumPitch, inputPerspective)` only with an explicit local actor and `FIRST_PERSON_ONLY` camera output. It cannot combine with `Orbit`, held `Control`, or pointer capture. The server rejects a different actor; the client independently requires its existing online/offline/profile identity resolver and rejects forged capture. No Lovs-specific branch is present in Bridge.

```java
var pose = new Cameras.Pose(viewer, Visuals.Bone.HEAD, 0, .25, 0, 0, 0, 0)
    .withPerspective(Cameras.Perspective.FIRST_PERSON_ONLY)
    .withLocalLook(new Cameras.LocalLook(.13f, -60, 60, -45, 45,
                                         Cameras.Perspective.ALL));
// Require localLookSupported(viewer), then start/renew with capturePointer=false.
```

Camera output and local input are **independent scopes**. With input `ALL`, raw local look is consumed in first-person, rear and front views, but both third-person camera outputs remain native. This intentionally overrides the default native-input promise of a scoped pose. With input `FIRST_PERSON_ONLY`, third-person mouse input remains native. Neither policy changes entity yaw/pitch, body/root pose, player motion, saved perspective, or network pointer state. Input remains subject to foreground/focus, grabbed mouse and no screen/overlay gates.

The client casts each raw delta to float, multiplies by the specified gain, adds it to the accumulated offset and clamps. The camera rotates the already-posed head basis by local negative yaw and then negative pitch (quaternion postcomposition), without moving the separately computed eye origin. This is not Euler-angle addition. Finite positive gain is at most 1; finite yaw bounds lie in [-180,180], pitch bounds in [-90,90], both ordered and including zero. Malformed policies/packets are rejected; the complete extension remains bounded to 768 bytes.

Offsets belong to a random camera token. Same-policy lease renewal and perspective changes preserve them. Replacement, stop, expiry, disconnect, world/epoch change and invalid local identity reset them. On an existing token, changing LocalLook policy, actor or output scope fails closed: server validation retires the old token and throws; client retires that token on a forged mutation. Invalid prospective `start` is validated before replacement and preserves the existing session. Unsupported updates retire the session and return false. Legacy basic null-pose/lease argument validation remains before token lookup: these caller errors throw without retiring an existing token, including for unknown or absent tokens. The retiring validation boundary applies only to the new LocalLook policy/actor/capture checks and delivery/capability failures.

On a perspective transition or teardown, only input already owned/consumed by LocalLook can flush the game's raw turn accumulators. Initial start never discards unrelated pending normal input; legacy fixed/Orbit cameras retain their previous behavior. No OS input setting or global mouse state is modified. The two game accumulator fields are cleared by the ordinary MouseHandler mixin; Options.setCameraType only notifies an already-owned camera transition.

All six earlier Pose constructors (8 through 13 arguments, including the earlier scoped constructor) remain available, and default LocalLook to null. Legacy tag 1/4 byte layouts remain unchanged; tag 5 appends a boolean and, when present, five floats plus input-scope byte. The Together consumer opts into `.13f / ±60 / ±45 / ALL-input` only for the carried recipient, both initially and on renewal. Walk participants and the carrier do not acquire LocalLook, so their native steering remains available.

Verification includes malformed wire/bounds, source float ordering, rolled quaternion and token reset tests; actual mapped Mouse/Options targets on all three loaders; and independent actual pointer/full-frame adapter execution with fake native endpoints. Live Mixin application, rendering and gameplay acceptance remain separate and required before claiming visual equivalence.

## Nameplate alignment (schema 7)

Check `nameplateAlignmentSupported(viewer)` before using `Pose.withNameplateAlignment(Cameras.NameplateAlignment.VIEW_ROLL_ALIGNED)`. The client removes view roll from the billboard facing when the current first-person camera frame came from the exact active token and revision. The camera itself keeps its roll. Other frames and default `SCREEN_ALIGNED` poses keep native nameplate facing. Tag 6 carries the new alignment. Earlier constructors default to `SCREEN_ALIGNED`, and tags 1, 4 and 5 preserve their layouts.
