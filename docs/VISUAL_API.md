# Declarative visual API v1–v9

Visuals v9 adds per-node RGBA tint, a body-facing feet anchor (`BODY_ROOT`) and
256 instances for negotiated v9 viewers. Earlier viewers retain their 64-instance
limit. See [WorldVisuals and v9 compatibility](WORLD_VISUALS_API.md) for exact native
primitive transport, bounded local programs, receipts and fallback policy.

## Optional v6 cue batches

Pending cues for a schema 6 viewer share one frame when two or more are ready
in the same server tick. A batch holds 2–16 distinct cue IDs in submission
order. Schema 5 viewers receive individual cue frames. Both paths share the
same delivery order, one-shot behavior and fallback admission rules.

## Optional v5 timed clips and cues

Check `version(viewer) >= 5` for `animateAt(viewer, clip, elapsedMillis)` and
`cue(viewer, cue)`. The first call puts the elapsed clip age on the Bridge's
monotonic server clock. Snapshots retain the resulting start time. Looping
clips can supply their elapsed time modulo the period. The legacy `animate`
operation keeps its arrival-based clock.

`Cue` carries a transient event ID, cast and caster IDs when known, dimension,
origin, start tick, seed, a fixed shape variant, color, radius, duration and an
optional vanilla sound ID. The client draws the bounded particle preset and
dispatches the sound locally. Custom sound namespaces, scripts and remote
resources are excluded by the schema. One viewer can queue up to 16 cues.
When `cue` returns false, send the native fallback for that viewer. A repeated
recent ID is idempotent and delivered cues stay out of state snapshots.

Velocity translates timed clip age to its own monotonic clock and scopes the
event ID to the authenticated backend. The v5 operation tags follow the
existing tags and are sent only to a negotiated v5 viewer.

## Optional v3 embedded meshes and held poses

`registerMesh(VisualMesh.Asset)` registers consumer-owned numeric XYZ/UV triangles and an
embedded PNG. `Model.item` refers to that mesh ID, `Model.group` selects its named part;
the containing asset and mesh share the consumer namespace. Rig pivots/hierarchy remain
ordinary `Visuals.Part` transforms, and local motion uses ordinary `Animation` keyframes.
There is no Blockbench, Java, Molang or URL interpreter in the client. A deterministic
consumer export may be authored in Blockbench and converted to these numeric DTOs.

Hard limits per mesh: 32 parts, 2,048 vertices, 4,096 triangles, 128 KiB PNG, 256 KiB encoded
resource, texture dimensions 1–512. PNG signature/chunks/CRC/declared dimensions and all
finite coordinates/indices/UVs are checked before native decoding. Resources use 16 KiB
chunks under the existing frame/epoch/sequence and authenticated backend transport;
assembled bytes must match their SHA-256 and registered ID. The server queues complete
resource streams before definitions/instances and does not restart an in-flight stream
when another instance appears. Each assembler expires unfinished streams after 10 seconds;
at most 16 streams/4 MiB are pending. A session holds at most 64 resources/4 MiB encoded.
Native texture residency is independently bounded to 16 textures/16 MiB decoded, released
on reset, withdrawal, timeout and when no live instance references them. Decode/resource
failure keeps the matching original held item visible.

Check `version(viewer) >= 3` before sending a mesh-backed instance. Version 1/2 viewers
reject that instance and retain native items. Their existing operation tags and bytes are
unchanged. Capability negotiation announces 3, 2, 1 for older servers without lowering an
already accepted version. `HeldMask` retains its v2 shape. The separate v3
`heldPose(viewer, new HeldPose(instance, Grip.TWO_HANDS, 180))` selects the standard native
map-style two-hand presentation; `FREE` releases it with a bounded local transition.
Only a matching actually rendered held replacement enables this cue. Native profile skin,
slim/classic arm geometry and sleeve visibility are used; actual player pose, stacks and
other-hand inventory are never modified. These are presentation cues, not gameplay locks.

Proxy relaying remaps instance IDs and resource/asset definition IDs by backend/content,
preserving the consumer namespace for PDC mask ownership. It forwards masks and held poses,
and clear/disconnect releases only that viewer's backend leases. The core tests cover
multi-packet digest/order, in-flight deduplication, two-backend isolation and cleanup.
Actual loader/proxy/gameplay acceptance must be recorded separately for exact JAR hashes.

## Base scene API

Minecraft 1.21.11, Java 21. Obtain `ExpertBridgeApi` from the platform service registry,
then call `api.visuals()`. All calls belong on the platform's owning thread. On Velocity,
use `VelocityBridge.execute(...)`. No rendering call owns collision, combat or entity AI.

`visuals.supported(viewer)` is true only after consent, input handshake ACK and an explicit
visual protocol v1 capability message. A 1.1.0 version string alone does not enable rendering.
Old input clients keep their existing controls. Recheck capability after reconnect/backend switch.

Register immutable `Visuals.Asset` definitions with namespaced IDs. Each `Part` has a unique
key, optional earlier parent, bone, transform, model variants and visibility policy. Models
reference resource-pack `minecraft:item_model` identifiers, never URLs or filesystem paths.
Models must belong to the asset's namespace or `minecraft`. The caller supplies pack consent
and successful loading; the engine does not silently install resources.

Create/update a `Visuals.Instance` with a stable UUID and positive generation. Use a higher
generation when replacing a removed instance. Repeated equal state produces no update.
`put` returns false for unsupported viewers or exhausted budgets. Invalid topology/model
indices throw before authoritative state is changed. Asset definitions are immutable until
unregister; `unregister` removes their live instances. `remove` also removes dependent children.

## Coordinate contract

Positions and nominal ribbon lengths use blocks. Quaternions must have unit length.
Positive X is the wearer's right, positive Y points up, model front is negative Z.
For an ItemDisplay-oriented Java model, explicitly configure its `fixed` display transform.
`Model.pivot` is a ribbon's beginning relative to the exported item's origin, in blocks:
a centred one-block segment extending down local Y uses `(0, .5, 0)`.

`Attachment.world` uses its vector as absolute coordinates in an explicit dimension.
`Attachment.entity` offsets in a selected bone's local space. `Attachment.node` follows
another instance's named node. Nested instance attachments are limited to eight ancestors;
missing parents and cycles are rejected. Model nodes have an ordered acyclic parent hierarchy.
Multiple independent instances can attach to the same entity.

`ROOT` follows entity feet and yaw. For vanilla humanoids, `TORSO`, `HEAD` and all four limb
bones use the actual animated `HumanoidModel` parts, including vanilla renderer offsets,
scale, crouch, swimming, flight, riding and death rotations. `TORSO` is the body's upper
joint, not a percentage of the collision box; `HEAD` is the head joint. Resource-pack authors
must place model geometry relative to that joint. Head yaw does not rotate the torso socket.
Unknown non-humanoid models use bounded height/body-yaw profiles; they do not claim an exact
custom skeleton. `CAMERA` uses the viewing client's camera coordinate space.

A ribbon node's `path` lists world/entity/node attachments after its beginning. The client
samples and interpolates the path, transports the normal and overlaps segments at turns.
The server does not stream segment positions. With no path, the end hangs locally with
bounded inertia. Teleports reset history. Explicit world endpoints remain fixed. Sag affects
interior points only. Decorative ribbon motion never produces server forces.

`View.ALWAYS` remains visible in first person and can deliberately block the view (closed
cocoon). `THIRD_PERSON` hides only from its owner in first person. `CAMERA_SAFE` hides a
model in first person; ribbons omit their first segment and segments near the camera.
`throughView` does not override this safety rule: use `ALWAYS` for intentional occlusion.
All nodes render fully for the owner in either third-person camera, just as for observers.
F1 hides the HUD without hiding world geometry. Camera changes require no server roundtrip.

## Lifecycle and limits

Client state uses session epoch, monotonic frame sequence, instance generation and removal
tombstones. Duplicate/stale frames do not resurrect removed instances. A sequence gap clears
visible state and requests an authoritative snapshot, rate limited to one request per second.
Disconnect, consent withdrawal and backend switch clear the corresponding state. Native
display objects are client-only, use negative IDs and disappear when out of view or their
attachment disappears. A five-second transport watchdog clears visible objects.

Default hard limits: 64 registered assets, 32 parts per asset, 32 model variants per part,
24 segments per ribbon, 64 instances and 2,048 native display objects per viewer. Local
offsets are bounded to 16 blocks, scales to `(0,16]`, paths to eight targets. Frames are
bounded below the 32,700-byte plugin payload ceiling, including the signed proxy envelope.
Per-viewer traffic is limited to 65,536 bytes/second. Writes coalesce until the platform tick;
asset definitions are sent once per snapshot rather than with each motion update.

Viewer-local distance LOD uses full ribbon count within 24 blocks, at most eight segments
within 48, at most three within 64; further instances do not create native displays.
`diagnostics()` reports registered/live/pending counts and network bytes/frames. Client
diagnostics expose native display counts, frame intervals and CPU p95/p99 samples.

`animate` applies bounded declarative transform keyframes (2–16 frames, at most 60 seconds)
to a named node, with optional loop. There is no script evaluator. Snapshot replays restart
these decorative animations; gameplay timing must remain authoritative on the server.

## Independent examples

Build `:visual-examples:build`. The separate `ExpertBridgeVisualExamples` plugin depends
only on ExpertBridge and vanilla client resources. It contains two independent public
consumers, `MobAttachmentExample` and `WorldAnchorExample`:

```
bridgevisual mob PlayerName <existing-living-entity-UUID>
bridgevisual world PlayerName 3 67 5
bridgevisual clear PlayerName
```

Commands require `expertbridge.examples.visual` (OP by default). They create actual visual
instances; moving the viewer must not move the world marker, and the mob marker must follow
its entity. `clear` removes only objects created by this example plugin. These are examples
of API usage; their compilation is not a substitute for the separate native-client evidence.

## Velocity

The proxy owns the client epoch/sequence. A backend sends bounded declarative operations
through `expertbridge:internal` under the existing HMAC, player carrier, connection challenge
and replay sequence. The proxy checks current backend and visual capability before applying
operations. Backend instance UUIDs are namespaced deterministically by backend; backend
snapshot/clear removes only that backend's objects. Conflicting asset definitions are rejected.
No client-provided visual packet grants a backend capability or changes gameplay.

Acceptance status is recorded separately. Building these classes does not establish successful
runtime checks on all loaders, proxy deployments, custom mob renderers or production servers.

## Per-frame cloth animation

Local display transform and item render caches are refreshed before level entity extraction,
after the current camera is extracted. No additional entity ticks are run. Native humanoid
bone sampling restores the shared vanilla model pose, visibility and draw flags afterwards.
Ribbon frames inherit the socket rotation and transport their normal along the curve.

A free ribbon uses a bounded 17-point damped chain with a 120 Hz simulation step, at most
100 ms of catch-up, socket pinning, distance/bend constraints and decorative humanoid torso
and head collision. Chest equipment expands the torso surface. Collision keeps points on
the socket side of the surface and corrects their previous positions to avoid injecting
velocity. These approximate visual surfaces do not change gameplay hitboxes or protection.
Explicit multi-waypoint paths retain the server route. Simulation state is discarded on
teleport, removal, disconnection, generation reset and visibility loss.

Equipment-specific fitting of a model is declared by the consumer using node transforms;
LastThread supplies separate bare-body and chestplate collar fits. Custom armour models
with different dimensions require matching consumer geometry or a corresponding fit.


## v2: замещение удерживаемого предмета

`Visuals.version(viewer)` возвращает согласованную0/1/2. Новый клиент объявляет2 и1,
поэтому старый сервер продолжает v1. Новый сервер выбирает максимальную доступную
версию и не понижает2 после дополнительного объявления1. Обычные Define/Put/Animate/
Remove/Clear/Nodes/Heartbeat сохраняют прежний wire-v1. Только новый `Mask` использует
wire-v2 и отправляется после явной v2 capability. Клиент принимает1/2, неизвестный op
запрашивает authoritative resync. Proxy сохраняет прежний11-byte STATE; опциональная
версия visuals передаётся через VERSION/Wire.VisualFeatures. Старый backend игнорирует
этот пакет и остаётся на v1; новый проверяет epoch/ACTIVE/authenticated token.

`heldMask(viewer,new HeldMask(instance,item,tagKey,tagByte,firstPersonOffset))` привязывает
замещение к существующей instance, напрямую прикреплённой к ENTITY. `item` — точный
Minecraft item ID; `tagKey` — PDC BYTE в CustomData.PublicBukkitValues, namespace обязан
совпадать с владельцем asset. Это точное совпадение, не wildcard. Значения вне byte,
плохие resource ID и камера выше допустимого нижнего сектора отвергаются.
Первое лицо использует переданный camera-local offset с ориентацией по yaw; третье
лицо — обычный Attachment/NativeBones. Геометрия/модели остаются обычными Part/Model.
Потребитель сам задаёт размер, наклон, material IDs и локальную Animation.

Native held item скрывается только если замещающая модель реально отрисована в этом
кадре, исходная сущность загружена и реальный стек совпадает с selector. При смене
слота/материала/PDC, отсутствующей модели/цели/instance, resync gap, TTL5s, disconnect,
отзыве согласия или снятии instance маска освобождается. Generation/asset/attachment
замены также освобождают прежнюю маску; новая маска задаётся явно. Нативные ItemStack,
инвентарь, количество, PDC, pose сущности, физика и пакеты игрового действия не меняются.
Клиентские ItemDisplay — только визуал; серверных Entity/блоков этот backend не создаёт.
На v1 и vanilla потребитель оставляет обычный предмет, не скрывает его заранее.

Пример потребителя в Magic — закрытый составной том. Это обычные SDK Part/Model,
не hardcode клиента, не Enchanting Book GUI и не мировые TemporaryBlockService blocks.
Функциональные/визуальные результаты и их реальные ограничения — per-hash evidence;
полный исходный Bridge item/container/resources/HUD acceptance этим не закрывается.
