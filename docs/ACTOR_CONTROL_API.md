# Leased local actor control

`ActorControl.VERSION = 1`, bounded negotiated envelope 39. This is a generic local-player control service, not a LovsPlayer mechanic. It never grants a client authority over server gameplay.

## Admission and lifecycle

The viewer must have a current active Bridge session, have negotiated this capability in its current epoch, and own the exact delivered PLAYER animation target, generation and animation session. One owner may control the local player at a time. The plugin must independently retain current gameplay consent and a server movement guard.

`start(viewer, owner, scene, trajectory, leaseMillis)` returns a control token. `ready(viewer, token)` stays false until the client installs that exact revision and acknowledges its epoch, sequence, token and scene. Updating the trajectory or lease requires a new acknowledgment. Leases are 50–30000 ms. Expiry, animation ownership loss, consent/session loss, disconnect and owner stop revoke control.

The client resolves only its own current LocalPlayer. It takes its sample from the existing ClientAnimations playback clock. There is no second animation clock and no movement data is accepted from client acknowledgments. OFFSET applies authored root motion to the supplied origin/yaw. PROFILE_ROOT resolves absolute transition outputs through the registered avatar profile grounding helper.

Input suppression runs only for the current local player's KeyboardInput instance. Physics and gravity flags are saved, velocity and fall distance are reset during control, and restoration is conditional on actor identity and whether the observable flag still has the override value. External changes to a different value terminate ownership and are not overwritten. An external write of the identical value cannot be distinguished from no write.

## Integration requirements

Do not start server movement while resources, profile bindings, animation preparation or control installation are pending. Preload immutable assets; prepare dynamic transition clips while actors remain unlocked; revalidate actors, consent, range, dimension and captured entry geometry before beginning the scene. A ready lease is not proof that a different animation revision or profile is ready. Later transition replacement must use a coherent owned animation session/reference, not a stale clip session.

Every observer requires its own verified avatar binding and animation delivery. Only the actor's own viewer receives ActorControl. Scene exit, death, dimension changes and plugin disable must stop both server movement ownership and client leases. Client visual/input control alone is not a server movement lock.

## Verification and limits

`actor-control-check/tests/ActorControlChecks.java` passes 300 assertions covering negotiation, ownership, epoch/revision acknowledgments, expiry, disconnect, wire truncation/bounds and conditional local physics restoration. All API/core and minecraft-common sources compile against mapped Minecraft 1.21.11. These checks do not establish in-game input, visual or movement parity; native runtime testing remains required.
