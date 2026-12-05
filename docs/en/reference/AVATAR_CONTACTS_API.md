# Avatar contact authority and local response

`ExpertBridgeApi.avatarContacts()` is a backend-owned service. Proxy adapters do not
advertise it. This is a presentation authority channel, not a client-owned hitbox,
damage, consent or gameplay mechanism.

## Admission

The client negotiates contact version 4 through wire envelope 38 only when the
installed avatar runtime supports full replacement, local surface picking and
contact deformation. The server does not infer support from the mod version.

The plugin calls `start(viewer, owner, scene, actorBinding, targetBinding, point,
range, leaseMillis, authorized)`. The viewer must be the controlled actor, both
actors must differ, and both profile bindings must belong to the supplied owner
and already be acknowledged. Binding references include token, canonical actor
UUID, SHA-256 profile hash and minimum acknowledged revision. Same-token/hash
lease renewals do not invalidate an already acknowledged minimum revision.

The mandatory live `authorized` callback checks the plugin's current scene and
consent, actor/target life state, dimension and range. It runs on the owning server
thread on admission, updates, ticks and incoming intents. False or an exception
revokes the grant. This callback is local server code, never executable content
received from a remote client.

A grant has an opaque token distinct from its scene UUID, a monotonically increasing
revision and a 50–10,000 ms lease. Range is bounded to 0.01–6 blocks. A viewer has at
most one active grant; another owner cannot replace it. Same-owner replacement
stops the previous token first. Expired or stopped tokens cannot be renewed.

Use `observe` to present the same interaction to a recipient or spectator with
valid bindings. An observation does not authorize client input. The optional
`Snapshot` seeds pointer and pressure state. Apply server-owned targets with
`state` to observers and use `release` for the six-tick exit while consent remains
valid. Stop immediately when authorization is withdrawn.

## Contact shape and input

Point data contains a registered anatomical surface, one/two-hand mode, face,
optional pixel anchor, normalized surface UV, area, radius, depth and reach limits.
Every numeric value is finite and bounded at the API and decoder boundaries.

The authenticated server grant is the only activation source. Mouse movement or
camera capture alone never creates a contact session. Local pointer feedback uses
the current frozen actor/target frame and source-derived contact solver without
waiting for a server round trip. The source frame remains immutable; detached
outputs are consumed by the correct actor or target on a later shared frame.

Client intent telemetry includes only grant token, monotone sequence/frame and
bounded normalized pointer/pressure state. The server rechecks current authority,
epoch, token, sequence and frame and caps accepted telemetry at 40 messages/second.
Callbacks are routed to the grant's owner. The client currently emits at most 20 Hz;
this does not limit its frame-local solver rate. Plugins must not treat telemetry
as authoritative collision, health or consent evidence.

## Cleanup

Call `stop` for an individual operation and `stopOwner` on plugin disable. Close
`onIntent` subscriptions when the consumer is disabled. Backend switch, disconnect,
consent loss, invalid profile binding, expiry and failed authorization revoke grants.
The client additionally clears local interaction on focus loss, modal UI, invalid
local identity, stale pair frames and out-of-range targets. Focus loss does not
silently reactivate an old grant; a newly authorized token is required.

## Verification scope

`AvatarContactTest` covers binary round trips, envelope copies, malformed numbers,
participant restrictions, profile ownership/readiness, consent, epoch/token/sequence/
frame guards, rate limiting, expiry, callback failure, owner isolation and thread
confinement. These tests do not prove original-versus-port rendered equivalence.
Native controller tests and full visual acceptance are separate evidence.
