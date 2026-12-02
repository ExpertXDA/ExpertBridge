# WorldVisuals v1 / Visuals v9 — ExpertBridge 1.3.0-dev.14

Generic cosmetic transport for Minecraft 1.21.11. Gameplay, hitboxes, actual entities,
damage, spell decisions and visibility authority remain on the server. The API JAR
has no Bukkit or Minecraft dependency. Paper/Velocity and Fabric/Forge/NeoForge share
the same bounded codec and lifecycle.

## Optional capability and exact frames

Check `api.hasWorldVisuals()` and catch `LinkageError` when running against an older
installed SDK. `api.worldVisuals().ready(viewer)` requires an ACTIVE consenting client
that advertised WorldVisuals v1 and `minecraft:1.21.11`. A plugin must retain its
vanilla path for absent mods, old SDKs, denied consent, unsupported data and refusal.

`submit(viewer, Frame)` reserves and queues the **entire** logical frame, returning
false without partially accepting it. A true return means queued delivery, not a GPU
acknowledgement. Subscribe to `onFailure` before suppressing the vanilla route.

`Particle.payload` is the exact native `ClientboundLevelParticlesPacket.STREAM_CODEC`
body, without the vanilla packet-ID VarInt. This preserves particle type, all native
options, position, count, offsets, speed, override-limiter and always-show. In
particular, count zero retains the directed velocity convention. Native packet
handling uses the ordinary client particle factories, quality settings and lifetime.

`DisplayTemplate.metadata` is a complete native `ClientboundSetEntityDataPacket`
body for BLOCK, ITEM or TEXT. The original packet entity ID is ignored. Include
default values as well as changed values: resetting item, text, brightness, transform
or a flag must be representable. `Display` supplies an independent logical UUID,
world position, yaw, pitch and position interpolation choice. Its native client
entity uses a separate UUID and an unused negative entity ID. Actual server entities
and packet NPCs are never replaced by this service.

The appended `DisplayKind.WIND_CHARGE` is a frame-only cosmetic projection using
the vanilla WindCharge renderer and default native metadata. It has no server
entity, is nonpickable/noncollidable/nonpushable, and never executes client
projectile collision/hit code. ClientLevel advances its render age normally.
The four native BUBBLE emissions per water tick are retained locally, with vanilla
water-state detection and fluid pushing disabled. Local transform Programs reject
this projection kind. Native/Bridge handoff recreates the renderer instance, so its
texture-animation phase may restart; gameplay time and confirmed position do not.

Metadata retains transformation, both quaternions, scale, billboard, item components,
block state, text, brightness, shadows, dimensions, view range and interpolation
settings. Native preflight validates the whole frame before mutations/emissions,
including metadata types, duplicate indices and finite vectors/quaternions. Equal
transforms are coalesced, but a changed transform still pulses vanilla's
interpolation-start control even when its delay value remains zero.

`Frame.replace=true` is an authoritative display snapshot for that scope; particles
remain one-shot events. Removals and replacement affect only that scope. A scope
UUID cannot simultaneously identify an exact-frame scope and a program instance.
Frames and states are dimension-, generation-, epoch- and sequence-checked.

## Receipts, fallback and cleanup

Fragmentation uses 30,000-byte chunks with SHA-256, at most 16 chunks and 256 KiB
per logical message. No incomplete frame reaches the renderer. Eight simultaneous
assemblies are retained for at most two seconds. Frame/state receipts expire after
2.5 seconds; program preparation expires after five seconds and can be retried.

A native preflight NACK confirms the frame was unapplied, so its retained vanilla
fallback may be emitted once. A missing ACK cannot prove whether a particle burst
already ran. On that timeout clear local models, open the caller's fallback circuit,
and route **future** emissions through vanilla; do not replay the old burst. A rare
exception after native commit has begun is reported as a scoped runtime fault with
the same uncertain-delivery treatment, rather than falsely claiming an atomic NACK.

`Failure.ticket` identifies the original `Frame.tick` for exact frames. A program
failure uses its instance UUID/generation and ticket zero. Runtime failures remain
reportable after the initial State ACK; they are not silently lost with that ticket.
The server sends ordered CLEAR/STOP and removes queued operations for a rejected
scope. Velocity maps the receipt or runtime fault back to the authenticated source
backend and original identifiers.

CLEAR/STOP do not erase independent receipts for already sent neighboring frames.
Each pipelined frame keeps its own ACK/NACK/timeout and one-shot fallback identity;
a late ACK settles that receipt without recreating a cleared model. Unsent canceled
frames report known-unapplied failure on the next service tick, avoiding reentrant
callbacks during public clear/stop calls.

Lease TTL is 1–30 seconds. `lease` renews existing scopes atomically and returns false
for an unknown scope. It does not restart a local clock. Clients remove expired
models; unknown heartbeat scopes request an authoritative recovery. Recovery sends
the current display snapshot or current program time, never old particle bursts.
It preserves the original source frame tick. Both directions' wire sequence and
ticket counters remain monotonic on a same-epoch world reset.

STOP ends future program emissions and removes its native displays. Already emitted
vanilla particles retain their normal factory lifetime. Consent revoke, epoch change,
disconnect and world lifecycle clear owned local entities and pending assemblies.
Definitions are cached by immutable action ID/content hash within a client session;
use a content/version-specific ID when changing a program definition.

## Cached local programs

Register a `Program` once, call `prepare(viewer, id)`, and wait for
`ready(viewer, id)`. Readiness is acknowledged only after native particle/metadata
palettes decode and bounded recipe compilation succeeds. `state(viewer, State)`
then starts/updates one cosmetic instance. Preparation alone never spawns visuals.

Programs contain only particle/display palettes and these emitter types:

- `ParticleEmitter`: native particle packet template, deterministic point expression,
  optional count/offset/speed overrides and a cadence in source ticks.
- `DisplayEmitter`: palette, world-relative point and full TRS pose with left/right
  quaternion. Optional `Pose.centered` subtracts the transformed unit-cube center.
- `LineEmitter`: endpoints, width and overlap; a native display aligns between those
  points using the same quaternion and centering convention.

Expressions use a validated postfix stack: constants, bounded parameters, TIME,
INDEX, seeded RANDOM and arithmetic/trigonometric/select/clamp operations. There are
no jumps, loops in bytecode, reflection, external resources or executable scripts.
RANDOM is stable for seed, point index and instruction salt; vanilla particle-factory
randomness remains vanilla. Expression evaluation reuses a thread-local stack.

TIME is the authoritative source age in seconds. `State.elapsedMillis`, rate, clock,
seed and parameters are confirmed server state. SERVER_TICKS advances only on the
host server's confirmed tick clock; a Velocity proxy forwards the backend clock
instead of substituting its own healthy 20 Hz during backend lag. REALTIME uses
elapsed wall duration. State deduplication and aggregated leases avoid resending
unchanged scene geometry. Cadence is separate from rate-scaled TIME, matching legacy
loops that continue emitting stationary particles while their animation rate is zero.
Display/line cadence defaults to two ticks and preserves native interpolation;
program updates run before vanilla entity ticks, not as fresh transforms every GPU frame.

`State.attachment=null` uses its world anchor and quaternion. An optional ENTITY
attachment resolves a currently present client entity and final native bone.
BODY_ROOT means interpolated feet plus body yaw only. It does not follow head pitch,
limb animation or swim tilt. Missing/untracked entity means no drawing or emission;
the cached world anchor is never used as a privacy-breaking fallback. The anchor
quaternion rotates point positions, pose translation and left rotation consistently;
entity scale also applies to the pose.

Server plugins must make the audience decision before submitting state, renew leases
while valid and send STOP as soon as that authority is revoked. A custom payload must
not bypass the server's existing temporal/privacy packet policy. An adapter should
pause/stop existing programs immediately when that policy changes, even if source
state is otherwise coalesced for two seconds.

## Independent bounded budgets

- 256 scopes/program instances per viewer; 4,096 total native displays across exact
  frames and local programs; 4,096 operations per logical frame.
- 64 emitters, 2,048 points per emitter, at most 4,096 points per program.
- 64 parameters and 64 entries per particle/display palette; at most 96 terms per
  expression with a 32-value stack.
- 2,000,000 expression terms × points per program sample; 8,000,000 aggregate work
  units admitted per viewer. At most 65,536 requested physical particles in one
  exact frame or one program expansion; count-zero events count as one request.
- A scope's accumulated particle-free display snapshot must also fit 256 KiB;
  incremental updates cannot create a scene that later cannot recover atomically.
- 256 cached definitions / 32 MiB; 2 MiB per viewer per second on the server,
  128 queued batches and 256 pending receipts.
- Native particle body ≤8 KiB, display metadata ≤64 KiB, local evaluated coordinates
  ≤4,096 blocks and scale components ≤1,024. Invalid data is refused to fallback.

These bounds are admission limits, not permission to drop part of an accepted family.
A caller needing a uniform chorus must choose the same supported representation for
all eligible projections, or retain its uniform vanilla LOD. Exact batching optimizes
transport; it does not eliminate the server cost of computing every primitive.
Only recipes migrated to local Programs remove that repeated coordinate work.

Individual program states are admitted atomically. The API does not provide an atomic
multi-actor transaction: if an aggregate viewer budget is exhausted between several
actor submissions, whole rejected actors retain vanilla fallback and their quality
can differ from accepted native actors. Callers requiring uniform quality under that
overload must perform a family admission/rollback policy above this API.

## Tint, BODY_ROOT and compatibility

Visuals v9 adds `tint(viewer, new Tint(instance, node, argb))`. It multiplies native
mesh vertex RGBA after texture sampling and works with WORLD/EMISSIVE materials while
retaining depth testing. Absent tint is full white. Tint is coalesced, snapshotted,
scoped through Velocity and removed with instance/generation/lease cleanup. New SDK
default methods return unsupported for older service implementations.

BODY_ROOT is appended to the Bone enum; old ROOT semantics remain unchanged. New
BODY_ROOT assets/attachments and Tint are never sent to pre-v9 viewers. Visuals v9
admits 256 instances, while v1–v8 retain their old 64-instance cap. The existing
drawable-part budget is 8,192 for v9 and remains 2,048 for v1–v8. Server admission,
replica validation and the native renderer use the same bounded v9 value. These
reserved peak parts include invisible nodes and ribbon segments, so local visibility
clips cannot exceed the admitted bound. WorldVisuals retains its independent budget.

## Opt-in native witness

`-Dexpertbridge.world.trace=C:/absolute/file.jsonl` enables a lab-only witness after
native decode/expansion. `expertbridge.world.trace.maxRows` defaults to 200,000; set
an explicit higher cap for a larger replay. This detailed trace is not a benchmark.

Rows include epoch milliseconds, monotonic sequence, client game tick, scope,
source tick, point/packet index and FRAME/PROGRAM source. Particle bodies are
re-encoded from the decoded native packet, with complete native options and scalar
fields. Display rows have `kind=display`, `display_kind=BLOCK|ITEM|TEXT`, logical UUID,
actual local entity ID/UUID and current native metadata re-encoded after application.
REMOVE is recorded separately. `ClientWorldVisuals.diagnostics()` and `snapshots()`
expose read-only live scope clocks, generations, requested emission counts and native
display mappings for an instrumented client harness. A byte round-trip does not by
itself establish GPU parity; actual framebuffer evidence has a separate result.

#### Optional player imprint material

A resource pack can register a translucent 64×64 overlay in native player skin UVs at
`assets/expertbridge/textures/entity/imprint/tint_<rrggbb>.png`. The lower-case hexadecimal colour
matches the value in the imprint template. The overlay follows the same weighted joints as the
skin on wide and slim models. An optional `section.png` in the same folder colours a thin cross
section on the torso. Its vertical UV runs across the width of the mark. The recording and
activation phases travel in opposite directions. Holding freezes the mark. Both overlays are
sampled on the client from the existing phase track. They use ordinary translucent entity
rendering and need no additional network feature, per-frame updates or shader-pack installation.
