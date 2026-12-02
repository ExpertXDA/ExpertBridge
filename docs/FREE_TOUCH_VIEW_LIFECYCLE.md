# Free-touch view, participant withdrawal and released visuals

## Preview2 contract and compatibility

Camera legacy4 and free-touch legacy1 remain accepted. `LEGACY_VERSION` is permanent;
`ADVERTISED_VERSION` selects `CONTROL_VERSION`5 and `RELEASE_VERSION`2 for the matching
preview2 build. Source-level review and tests are not native visual acceptance. Do not change
`LEGACY_VERSION` or remove explicit legacy negotiation. Uncontrolled camera Set tag1 and
legacy free-touch Set tag1/input ordinals0–3 retain their exact original bytes.

Camera5 adds controlled camera Set tag4. Free-touch2 uses:

| Tag | Message |
| --- | --- |
| 4 | Release(epoch, token) |
| 5 | Set with byte-identical legacy body, explicitly marking negotiated2 |
| 6 | TailAppearance(epoch, token, scene, exact owner, original target BindingRef, revision>=1, eight-field snapshot) |
| 7 | VisualAck(epoch, token, phase, revision) |

VisualAck phases RELEASED/RETIRED require revision0; APPLIED requires revision>=1.
Input STOP is appended ordinal4, meaningful only for v2 grants. Old peers never receive
new messages; old ordinary functionality remains available. Paper action4 requires
recipient camera5 and both participants free-touch2 before grants/camera. Optional observers
require2 too. Production v2 admission checks the exact target's entire mutable appearance
capability subset, including hair, before transmitting a grant.

## Recipient authority and shared frame

Only the recipient receives a camera lease with HEAD offset(0,.25,0), referencing its exact
free-touch token and target actor. Both binding tokens, raw profile hashes, minimum revisions,
dimension, epoch, lease and local identity must match. Higher authoritative grant revision
refreshes receive world tick even if state sequence/values are unchanged; duplicate revision
does not. Held freshness is inclusive12 integer ticks. Camera placement is first-person-only;
look suppression applies in both F5 modes only with focused/grabbed gameplay and no screen or
overlay. Initiator/observers keep ordinary look. There is no pointer transmission or movement lock.

HEAD uses the existing evaluated frame and BONE_CAMERA transform, not another rig or clock.
Ordinary crouch eye offset is-0.1171875, without WORLD's additional-0.125 dispatcher offset.
Source branch identity remains ordinary for retained reaction frames.

## Pause is withdrawal, not a held-input release

Only actual native PauseScreen opening requests STOP. Both exact participants can withdraw
while held, released or stale; observers cannot. Press/held/mode remain initiator-only.
Chat/inventory/focus changes are not session termination. Local input/camera authority is
revoked before sending STOP and cannot return when the menu closes or a late Set arrives.

A withdrawal request is not confirmation. One immutable request/sequence is retried every500ms
at most20 times over10s. Release/Stop confirms it; timeout records an error without restoring
control. The server freezes further input and renewals before owner dispatch, so a throwing
owner cannot renew the old grant forever. Ordinary heartbeat transport errors cannot block
Pause, inbound Release or hard Stop. Disconnect/world/epoch transitions clear pending requests.

## Client lifetime, server storage and exact cleanup

Normal stop removes authoritative input/camera and releases the existing springs once. Client
release time is the first accepted local release's integer world tick (including local Pause
withdrawal before confirmation). Duplicate Release and all ACK/appearance/lease events leave it
unchanged. Source sample expiry is strictly>90, including fractional samples; age90 survives.
This is source lifetime, not a claim that every spring numerically settled. Terminal sampling
or offscreen tick expiry retires the exact target and sends RETIRED.

RELEASED is sent only after the existing slot is released, APPLIED only after frame commit,
and RETIRED for true terminal/absent state, never a temporary inactive spring interval.
Outgoing ACK failure cannot undo local state or escape frame/cleanup paths. One server Release
retry and one current-appearance retry can recover ACK loss; lost terminal ACK falls back to
the fixed server storage ceiling, never a longer client visual lifetime.

The separate released ledger retains existing target storage per viewer, without input/camera
renewal. Its original monotonic send-time deadlines are10s unacknowledged and30s absolute.
Storage leases are<=10s, renewed at<=4s intervals with each lease capped by remaining deadline;
remaining<50ms closes. Receipt ACK changes phase, not deadlines. Server send+90 and ACK+90 are
NOT used: delayed receipt and different world tick rates must not truncate a normal client tail.
An indefinitely stalled client can exceed the finite30s ceiling; this is documented fail-closed
behavior, not exact source duration under arbitrary stalls.

Normal cleanup removes initiator bindings on the existing ordered per-viewer transport after
Release, and restores ordinary appearance. Only viewers with actual released ledger entries
retain recipient storage; preparing/no-grant viewers are unbound. Each terminal viewer closes
independently. Shared owner assets are removed only after its last retained viewer closes.
Forced owner/world/disconnect/epoch/new-session cleanup closes all affected metadata immediately.
Exact avatar Stop delivery uses the existing retirement queue, not a second queue: mass expiry
removes bindings immediately while sends obey the existing64-per-service-tick quota. Same-epoch
pending cleanup quarantines admission; connection/new-epoch teardown follows existing rules.

Input tokens and reserved target tokens have bounded epoch-long fences (1024); same-epoch reset
preserves them, new epoch clears them. Prospective admission fails closed at capacity rather
than evicting a fence. Late Bind, Set or appearance packets cannot revive a terminal target.

## Saved appearance during a detached tail

Only eight source-editable fields can change: breast enabled; arm style; hair enabled, axis,
angle, motion, bone count and damping. The immutable raw asset/hash, root/volume/geometry,
role/first-person/native-feature flags, passes and glyphs stay unchanged. There is no asset
allocation or rebind per edit and no same-namespace/cross-owner parked-profile exception.

Successful persisted saves publish exact revision/settings. Failed CAS/IO, canceled edits and
unsaved preview do not publish. A newer save immediately invalidates older queued/retry work;
sent/applied history remains honest and already in-flight packets cannot be recalled. Only the
latest full snapshot becomes eligible after RELEASED and exact current saved native-binding
readiness. A delayed native ACK for an older save cannot publish it. State is constant-size and
A/B/A revisions coalesce. Same revision's first native-ready fill is allowed; conflicting full
duplicates reject. External callbacks are rechecked before committing/sending revision state.

Client snapshots stage without changing active geometry and commit at the existing frame
boundary only after release. All visual profile accessors, body/hand style, cached evaluation
and preview use that same effective profile; raw hash lookup remains immutable. Neither spring
history nor shared once-per-tick body/hair dynamics is reset or advanced again by an edit.
While source active() is false, native appearance/features are selected. A rebound uses the
same springs and latest committed foreground recipe. Inactive is not terminal.

This narrow ordering is not an atomic native/foreground transaction. The existing native
remove-before-prepare gap remains, followed by possible native-new/foreground-old delivery lag.
Unsaved editor preview propagation is not added. No instantaneous or native gameplay parity
claim follows from these pure tests.

## Verification and release limits

Permanent tests cover legacy byte goldens, prospective negotiation, exact roles/identities,
Pause and ACK send failures, strict90/91, inactive/rebound selection, frame/profile routes,
full saved-edit/native readiness paths, stale/duplicate/reentrant revisions, bounded diagnostics,
mass expiry/quarantine, unchanged source springs and no residual authority. Compilation uses
mapped classes and cached official dependencies. No game/GPU/audio/network/native build,
advertisement change, upload or deployment is part of this repair.
