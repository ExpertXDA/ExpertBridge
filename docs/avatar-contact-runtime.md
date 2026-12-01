# Frame-local contact runtime

The original SceneTouchArm, SceneArmPair, AdornmentReach, SceneSqueezeTargets, SceneViewRotation, SceneStrokeResponse and SceneContactReaction equations now run locally with no server roundtrip or independent AvatarRig evaluation. SceneTouchRuntime/SceneSqueezeRuntime preserve original one/two-hand fit, swivel, collision clearance, pressure, release and temporal response.

## Integration contract

1. Evaluate one canonical body frame. Snapshot every bone matrix and both neutral shoulders (configured chest chain and arm pivot/scale, only arm rotation neutralized). Pass matrices to ContactActor with copied authored pose, actor position/yaw/slim. No dummy identities and no separate rig.
2. Construct SceneTouchSurface from frozen exact emitted mesh, its world transform excluding world origin, bone matrices, and optional exact two breast-half meshes/frames. Active original contact uses alpha=true: use SurfaceSnapshot.OPAQUE. Freeze rejects arbitrary callbacks, which could mutate after submission. General unsealed alpha queries still work.
3. Construct validated immutable ContactState/Point. Ranges match normalized original area/radius/depth/reach and bounded cursor/weight/pressure. Supply actual local tick time, origin and scene scale. Missing actor/surface clears all state. Reset explicitly on world/session/actor changes or teleport; clock rollback resets automatically.
4. ContactGuards constructs exact original four upper/lower joint rings from same-frame bones. Apply before solver update, or let canonical next-frame assembly regenerate protectStrokeJoints before deformation. Reset clears rings.
5. Runtime.update returns defensive pose copies. Capture ContactOutput(frameGeneration,pose,runtime,headStrength,seed) immediately, then apply its detached pose/dent/reaction only to NEXT frame. Every pose()/dent() returns a new copy; scalar reaction records are immutable. Rebuild guard rings using next pose before tessellation. Never pass mutable runtime.stroke into a retained submitted frame.
6. Runtime status values are stable source translation keys; client localizes them. Runtime has no MC client, renderer, world or Paper API dependency.

SceneTouchSurface is solver-owned query scratch, not a shared renderer object. Constructor and runtime update copy geometry and matrices. Its bind() reproduces the original nearest-bone anchor scoring; ties use the exact original supported bone order. Bodies without half meshes use original torso fallback rays, but exact two-half targeting requires the optional captured half meshes.

## Validation

Run bash build.sh, python verify-source.py. Java source/target21 and actual JOML1.10.8, no Minecraft stubs or original binary execution.
- 60,043 contact ray/UV/filter/dented-mesh/freeze checks.
- 10,225 runtime/lifecycle/IK checks including 10,000 bit-exact recovered-source reach comparisons.
- 320,023 bit-exact response/soft-contact source comparisons.
- 18 reaction equations/lifecycle/immutable-result checks.
- 26 unchanged solver method bodies verified against original recovered source after whitespace normalization.

No live GPU/gameplay or complete visual equivalence claimed. Integration with admission, local intent ownership, renderer scheduling and exact half-volume capture must be validated by main Bridge integration. Original source hashes and adaptations: RUNTIME-PROVENANCE.json and RESPONSE-PROVENANCE.json.

## Completed local control and renderer handoff

ClientAvatarContactControl owns at most16 non-overlapping actor/target pairs; server policy currently grants only one to each viewer. Explicit server AvatarContactWire.Set is the only activation source. The grant carries opaque token, owner, real scene, source/target owned binding token/hash/minimum revision, lease, range and normalized point. The client verifies actual current bindings and local-player identity. Camera motion cannot create grants. ClientAvatarContactInput stores revocations, rejects renewal identity substitution, and clears on epoch/disconnect/focus/UI loss, invalid bindings, stop or lease expiration. Revocation-budget exhaustion fails closed until reconnect/epoch change.

MouseMixin consumes pointer motion only after this gate; the grant-configured mouse button supplies local pressure (Lovs source policy: LEFT/button0) and does not place/use world items during an active contact. Per-frame solving does not wait for network. Bounded20Hz intent telemetry is non-authoritative. The server's live consent/session/world/reach authorization remains required for every grant use.

Runtime publishes canonical binding.actor() identities with authored pose and exact same-generation frozen frame. Both source and target must exist at the same generation before solving. The original world transform is rotateY(180-yaw), scale(-sceneScale,-sceneScale,sceneScale), translate(0,-1.501,0); world origin is separate and model root is not applied twice. Actor IK output and target dent/head/part response are separate. ContactOutput additionally retains immutable original facial expression equations; the actual original FacialMesh is dormant, so runtime does not invent a facial render pass or conflate these values with authored head channels. Runtime consumes only a subsequent generation, regenerates guard rings and never modifies a submitted frame. Stale output older than two generations is rejected.

Additional tests in avatar-contact-check:
- ContactControlChecks:34 explicit authority, owner, lease, epoch, focus, missing-frame intent and cleanup checks.
- ContactFrameChecks:50 real bootstrapped Minecraft frame checks across one/two-hand sessions; same-generation pairing, next-generation-only delivery, actor/target isolation, retained mesh/dent immutability and range cleanup.

Current API/core and changed contact/runtime/input classes compile against actual mapped Minecraft1.21.11 classes. Live GPU/input/gameplay parity still requires a running client. Feature advertisement remains gated by installed runtime FULL_REPLACEMENT, CONTACT_DEFORMATION and LOCAL_SURFACE_PICKING capabilities; the avatar runtime owner enables these only after all hooks are present.


## Contact protocol v2 source input policy

AvatarContacts.VERSION is2. A v1 peer does not receive v2 grants: server negotiation rejects it; new clients reject truncated old Set/Intent payloads. Grant.input is a bounded InputPolicy(pressureButton0..7, guiScaleAware, pointerGain .00001..0.1). SOURCE is (0,true,0.012), matching original LEFT pressure. Cursor motion is delta/window GUI scale*0.012 in double, then cast to float BEFORE float cursor addition/clamp, preserving original rounding. No fixed /320 remains. Active configured pressure is sampled independently of cursor movement, including a button held before grant activation. Modal/focus/epoch/ownership gates still run first.

SceneTouchMotion is recovered source unchanged except namespace: cursor/pressure smoothing, six-tick blend-in and six-tick release use existing source FrameInput.tick, never another animation clock. Normal unpause calls AvatarContacts.release; server revalidates authority, grants1000ms maximum fade opportunity and emits Release. The controller fades with original equations and removes after zero weight. Death/consent loss/disconnect continue to use immediate stop. Fresh repeated passes use new grant tokens.

Intent.heldFlags bit2 is raw configured pressure, distinct from smoothed pressureAmount. OPEN/V is NOT collected from raw keyboard by contacts. The Lovs plugin uses registered Bridge action PRESS/RELEASE/HOLD events and merges its held bit1 with each fresh intent for original100tick progress. Source packets stale beyond their original freshness window cannot manufacture progress.

Validation additions:160,010 pointer/motion bit-exact source differential and policy/wire checks;10 server tests including v1 rejection, raw pressure distinct from smoothed values, graceful release and consent revocation;50 actual bootstrapped-Minecraft frame/lifecycle checks. Live gameplay parity still awaits native validation.

## Contact protocol v3 observers

Version3 grants explicitly distinguish inputEnabled from read-only presentation and include Snapshot(sequence,x,y,pressureHeld). AvatarContacts.observe uses the observer's separately owned/acknowledged actor/target bindings and live authorization. AvatarContacts.state publishes only bounded monotonic raw source targets; it never transmits geometry or replaces the per-frame solver. Late observers receive current raw targets in the initial grant. Local fast pointer input is unchanged. Observer clients cannot send accepted Intent, collect pressure/pointer input, or acquire local authority.

Remote source behavior follows ScenePetClient.state: session.dragX/Y and session.pressure feed the same unchanged SceneTouchMotion on the receiver's existing canonical frame clock. Observer presentation remains under chat/modal/focus loss because it collects no input. Input-enabled grants still stop on focus loss. Epoch, binding/hash, owner, lease, range and hard stop remain enforced. Normal Release uses the same six-tick curve. Renewal replays only newer snapshot targets.

Registries support16 disjoint actor-pair grants per viewer, at most one input-enabled grant, and4096 server grants globally. Unrelated observed scenes no longer overwrite each other. Tokens, viewers and owners are isolated; overlapping actor ownership fails closed. F5 orbit routing retains priority in MouseMixin and was not changed.

Current proof:85 client authority/budget checks,78 real bootstrapped-Minecraft frame checks including readonly observer outputs,160010 original numerical/wire checks,12 server tests including multiple observers/state ordering/input denial. Actual live networking/GPU parity remains unverified. Action4 free-touch is a distinct source lane, not silently mapped onto this pet solver.

## Ordinary authored pet-pause integration

PaperScenePetBinding selects the exact original NPC pauseTick point, copies and normalizes it, and maps it to the existing same-frame contact solver. Admission requires both participants' negotiated v3 support. Only fresh local telemetry contributes progress, combining raw pressure bit2 with registered OPEN action bit1. SceneDirector retains original100tick progress and6tick input freshness. Client input telemetry uses original2world-tick cadence; readonly recipient/observer snapshots use4server-tick cadence. Observers never collect local pressure or send intents. A new loop pass receives a new token seeded from the stored raw cursor; normal unpause sends graceful release, not an immediate hard stop. Scene, binding, authority, transition and observer cleanup revoke tokens. Source audit corrected the earlier admission restriction: ScenePetPoint.target is inert normalized/copied metadata. Nonempty names are accepted and preserve original bone/body/breast selection; no named-adornment rendering lane is invented. See pet-target-source-audit.json and named-pet-check for 30,000 normalization/target-invariance comparisons against recovered source. Native multiplayer/visual acceptance remains outstanding.
