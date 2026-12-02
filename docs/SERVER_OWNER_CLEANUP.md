# Server owner cleanup under transport failure

`ServerAvatarFreeTouches`, `ServerAvatars`, and `ServerCameras` revoke local authority before
attempting an exact-token Stop. Cleanup has two separate outcomes:

1. The grant/binding/session is no longer authoritative locally.
2. Its Stop was accepted by the transport, or an exact cleanup reservation remains pending.

Transport acceptance is **not** proof that the client received or applied a message. A send
that throws can already have transmitted data. Accordingly, a failed initial Set/Bind and a
failed update/renewal revoke the token and arrange an exact Stop; they never restore mutable
state to a pre-send snapshot. An initial asset-transfer failure before Bind leaves the previous
binding intact, since no replacement authority was published. Failed Prepare removes only its
exact pending request, so an unsolicited late Ready cannot authorize it.

## Recovery and budgets

`ExactRetirements` stores viewer, epoch, token, owner, and the immutable encoded Stop separately
from live authority and owner asset registries. It does not retain an authoritative grant.

- At most 4,096 live plus retiring identities per service.
- New admission is blocked for a viewer with any uncertain Stop. Avatar Prepare/Bind are blocked
  **before** transferring assets; replacing/removing owner profiles cannot bypass this quarantine.
- At most 64 queued records scanned and at most 64 cleanup sends per service tick. Newly expired
  authority is revoked immediately, but its sends share this same budget with existing retries.
- Failed sends retry after 250 ms, then 500 ms, 1 s, 2 s, 4 s, 8 s, 16 s, and at most every 30 s
  thereafter. A round-robin queue prevents one failing viewer from starving others.
- Public repeated Stop/stopOwner calls do not bypass the retry schedule or generate repeated sends.
- There is no terminal dormant quarantine: recovery continues while the service is ticked.
- There is no fabricated safe expiry. The client's lease starts on receipt, not server send time.
  A pending reservation is released after transport acceptance or a real connection/new-epoch
  reset. Bounded metadata may remain reserved during an indefinitely failing connection.

Client Stop identities remain exact: old token cleanup cannot target a replacement session.
Neither fallback cleanup nor retries renew a lease, create a new token, rebind an actor, or
send a Set. A failed graceful Release falls back to exact hard Stop and remains observable as
an exception. A successful graceful Release does not immediately hard-stop its visual tail.
The separately implemented released-visual/ACK extension must use this same exact Stop path,
count its retained records in admission, and must not add a competing transport retry queue.

## Epoch and owner boundaries

Same-epoch capability changes, invalid feature negotiation, and consent revocation remove
negotiated support and active authority but **preserve** pending cleanup. Re-consent or changing
features back at the same epoch is not a reset. A genuinely new epoch or actual disconnect
removes old retry identities. Actual disconnect always clears support/version/revision state
in finalizers, even if a Stop or callback throws.

Owner cleanup attempts every live target. Avatar profile bytes and both preparation maps are
cleaned despite transport failure; uncertain client admission is still held independently by
retiring identities. The existing owner profile registry is not a client delivery ACK/cache
ledger and is not retained after its owner closes.

Errors are aggregated, with the original exception and at most 16 suppressed failures, only
after required cleanup has run. A throwing error reporter cannot prevent cleanup of another
target. `BridgeServer` also aggregates across services and session/hold listeners, so an earlier
camera error cannot strand avatars, free touch, or later viewers. `disconnectAll()` provides
this guarantee across connections. Paper and Velocity shutdown loops attempt every viewer and
service deregistration before reporting the aggregate failure.

## Withdrawal dispatch

Prospective free-touch v2 `STOP` input is accepted only for the exact actor or target participant,
current epoch/token, valid consent/bindings, value zero, and a new input sequence. Observers and
legacy v1 peers cannot send it. It bypasses ordinary motion rate saturation and is dispatched at
most once. Before owner callbacks, further input and lease renewal are frozen; the owner may
still call graceful Release or hard Stop. A callback failure therefore cannot indefinitely
renew withdrawn authority. Legacy Set bytes and advertised camera/free-touch versions remain
unchanged; prospective Set encoding is selected only for an explicitly negotiated v2 peer.

## Regression coverage and verification limits

Permanent pure-Java tests:

- `ServerOwnerCleanupFailureTest`: production services, possibly-delivered-then-throw transport,
  multi-target failures, failed start/update/replacement, graceful Release fallback, exact retries,
  4,096-identity bound, fresh-expiry + retry budget, recovery after long transport failure,
  same-epoch/new-epoch/disconnect, preparation ownership, predicate/reporter failures.
- `BridgeCleanupFailureTest`: actual BridgeServer routing and real services, camera-first failure,
  all-viewer shutdown cleanup, consent/re-consent quarantine, backend switch/reconnect, hold-end
  callback failure, and tick continuation after a throwing reporter.

These tests require Java 21 and the repository's JUnit dependencies. They use in-process faulting
transports, not sockets, a running game/server, graphics, or audio. Platform shutdown changes
require the normal Paper/Velocity compile and runtime acceptance separately; pure-Java unit
passes do not claim native-client, deployment, or message-receipt verification.
