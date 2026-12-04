# ExpertBridge protocol v1

This page covers base frame types 0–20 and the original UI schema negotiation. See the [Multimedia API](../MULTIMEDIA_API.md) for the 4.0 media contract and the [reference index](README.md) for other negotiated services.

All frame data is big-endian. Channel: `expertbridge:main`. A packet carries one frame, with no extra byte-array length wrapper. UTF-8 strings use an unsigned 16-bit byte count, strict decoding and bounded character counts. Custom payload and Bukkit plugin-message framing are byte-compatible.

| Type byte | Frame |
|---|---|
| 0 | HELLO: int protocol, bounded client version |
| 1 | WELCOME: long epoch, NetworkId, ServerId |
| 2 | CONSENT: long epoch, canonical boolean |
| 3 | MANIFEST: epoch, revision, snapshot flag, bounded upserts/removals |
| 4 | ACK: epoch, revision |
| 5 | INPUT: epoch, sequence, ActionId, event enum |
| 6 | RESET: epoch |
| 7 | HELD: epoch, bounded distinct list of currently held ActionIds |
| 8 | PROBE: request a fresh HELLO after backend readiness |
| 9 | CONTEXTS: epoch and bounded input contexts |
| 10 | VISUAL_FEATURES: epoch, version |
| 11 | VISUAL_DATA: bounded Rendering payload |
| 12 | VISUAL_RESYNC: epoch |
| 13 | UI_FEATURES: epoch, schema (client offer/server acknowledgement; 0 disables UI) |
| 14 | UI_CHUNK: epoch, session UUID, revision, byte index/total, unsigned-short payload length, bytes |
| 15 | UI_CLOSE: epoch, session UUID |
| 16 | UI_ACTION: epoch, session UUID, revision, sequence, bounded key/value |
| 17 | UI_READY: epoch, session UUID, revision |
| 18 | UI_RESULT: epoch, session UUID, revision, sequence, outcome |
| 19 | UI_INVENTORY_OPEN: epoch, screen-context UUID |
| 20 | UI_INVENTORY_CLOSE: epoch, screen-context UUID |

An action contains stable ActionId, category/name/description, event mask, up to four recommended physical key codes, scope, and up to two RU/EN translations of category/name/description. Future protocol versions require explicit negotiation; unknown packet/event/scope values are rejected.

Hard frame ceiling: 32700 bytes, chosen below Bukkit's plugin-message limit. Manifests are partitioned into ordered revisions. A manifest's per-player byte budget defaults to 65536 and action count to 128. The limit values are design defaults, not performance measurements. INPUT uses a rolling 1000-ms rate window (default 40). An additional frame limiter bounds malformed/administrative frame processing.

WELCOME is followed by an initial manifest preview. ACK alone cannot activate a session: explicit allowed CONSENT must precede it. Server publishes a new snapshot on allowed consent; only ACK of the latest revision enters ACTIVE. Each dynamic change requires an ACK before subsequent inputs are accepted. Denial/revocation terminates holds and enters DENIED. A stale epoch, reused seq, unavailable action, wrong event type or old backend event is discarded.

HOLD_START/HOLD_END are input events. HELD refreshes only existing, still permitted holds; it cannot start one or invoke gameplay. Clients send it once per second while needed. Server watchdog ends a hold after 3000 ms without refresh; disconnect/revoke/backend switch end holds immediately. Forced end carries `synthetic=true` to Java listeners.

Backend readiness probes begin after 500 ms while UNKNOWN and repeat at most once per second until the handshake timeout. A late HELLO may recover NOT_DETECTED. A network warning is emitted once per core connection session; `/expertbridge download` is an explicit repetition.

Local profiles are keyed by actual configured connection endpoint, NetworkId, scope-specific ServerId and ActionId. The network ID is a namespace, not proof of ownership or cryptographic endpoint identity. The bridge uses Minecraft's authenticated connection UUID; it does not accept player identity or arbitrary keys from INPUT.

## Proxy/backend envelope

Internal channel: `expertbridge:internal`. Format: envelope version byte, kind byte, UUID player, UUID token, long seq, body, 32-byte HMAC-SHA256. Backend name and a delimiter are included in the MAC domain. Kind 4 CHALLENGE carries a fresh backend nonce; proxy kind 0 SYNC returns that nonce and a new independent proxy token. Kind 1 carries bounded action manifests, kind 2 authenticated accepted inputs with a synthetic flag, kind 3 client session state.

Both endpoints validate UUID and the active connection challenge/token. Subsequent messages require increasing seq. A stale SYNC cannot initialize a new backend connection because its nonce differs. Proxy checks that ServerConnection is the player's currently selected backend; client-origin internal messages are consumed without forwarding. Secret is at least 32 random bytes encoded as Base64. No secret is sent to the Minecraft client.

The proxy owns the public client session epoch. Backend adapters continue to expose the platform-thread API through RemoteApi and perform their own action/availability checks. Each backend must grant actual availability after player state loads. Definition conflicts across active backends are rejected explicitly.

## UI schemas 9–15 (1.2.0-dev.10)

This section describes the 1.2.0-dev.10 behavior. In 4.0, use the negotiated schema and the corresponding SDK contract.

UI negotiation is separate from protocol-v1 Input and Rendering consent. Basic trees require schema 9; VirtualPage requires 10, selectable table rows require 11, GRAPH requires 12, MULTILINE requires 13, DROPDOWN requires 14 and RADIO requires 15. The current server selects min(offered, 15), never downgrades an accepted schema within the epoch, and acknowledges it using UI_FEATURES. The current client first offers 15, then tries 14, 13, 12, 11, 10 and 9 at 400 ms intervals without an acknowledgement or valid snapshot. Old schema-9 servers need no new acknowledgement support. Closing/revoking/disconnecting resets this state; backend changes use a new epoch.

Logical UI payload: format byte 1, session UUID, epoch, revision, template, int schema, surface ordinal, context-present boolean and optional UUID, recursive root. The inventory context must exactly match the current screen opening. Node fields are key, kind, four finite doubles bounds, text, optional ActionId, enabled, tooltip, control tag/properties, unsigned-short child count, recursive children. Control tags: 0 Plain; 1 Toggle(boolean); 2 Numeric(value/min/max/step doubles); 3 VirtualPage(total/start/pageSize/rowHeight ints, generation long, failed boolean). Tag 3 requires schema 10; tag 4 is Selection(selected boolean), requiring 11; tag 5 is Graph(movable boolean, unsigned-short link count, bounded from/to strings), requiring 12. Graph allows at most 64 direct action nodes and 128 links, total 256 graph links per document. Kind ordinals and binary definitions are in UiDocument/UiWire; unknown values reject the complete snapshot.

Logical snapshots are bounded to 512 KiB, 1,024 nodes and depth 24. Fragments are at most 24 KiB, at most 22 per snapshot; assembly is ordered with a 10-second deadline and one active assembly. Bulk sending uses 64 KiB/s per player with a 256 KiB burst, at most two queued snapshots, and coalescing of not-yet-started revisions. Control replies/close are not held behind bulk. Limits are implementation bounds, not measured capacity.

The server requires UI_READY before actions. Action sequence deduplication caches the last 64 results; a repeated sequence cannot rerun its listener. DISPATCHED means listener dispatch completed, never durable storage commit. Normal actions require the current revision. Read-only page navigation may retain an older revision only when the current generation and requested range validate. Page requests encode generation:start as bounded decimal values. A changed generation invalidates old provider completions. A closed-session tombstone prevents delayed packets reopening dismissed windows.

Internal envelope kinds additionally include 5 CONTEXTS, 6 VISUAL, 7 VERSION (actual client HELLO version), and 8 UI (one ordinary UI frame). Every UI envelope retains HMAC, UUID, current backend token/sequence and epoch checks. Proxy accepts only client requests towards the current backend and backend snapshots/results/close/schema acknowledgements towards the client. The proxy routes schema-9 base UI too. Switching backend clears views and rejects old sources; a new backend receives session/version/features after initial synchronization. No internal secret reaches the client.

Graph moves use the registered GRAPH action with value key:x:y, where key is an enabled direct child and x/y are bounded decimal integers within ±4096. They retain strict revision semantics. Disabled ancestors reject descendant actions. Graph viewport pan/zoom are local and generate no UI action. Pending move acknowledgement remains UI listener dispatch, not a persistent world/storage commit.

MULTILINE appends a new kind ordinal without changing earlier ordinals; it uses Plain control tag 0 and the same bounded text/action string encoding. Native line breaks remain text data. A document containing MULTILINE cannot be down-encoded below schema 13. Business actions require lastReady == current revision, while the existing read-only same-generation list-navigation exception remains available after initial ready.

DROPDOWN appends a kind ordinal and uses control tag 6: selected bounded value, unsigned-short option count, then bounded value/label and canonical enabled boolean per option. At most 128 options, unique values (ASCII key syntax, 1–96 characters), labels up to 256 characters; selected must be empty or name an existing option. Only a currently enabled declared option is a valid action value. Unknown, removed or disabled values do not reach the owner. Dropdown documents require schema 14 and cannot be down-encoded. The per-surface advertised component catalog is filtered by negotiated schema; document-level supports also checks newer properties such as VirtualPage/Selection. Popup visibility, highlighted option and scrolling are local state; only a confirmed choice sends an action.

RADIO appends a kind ordinal, requires schema 15 and reuses typed Choice control tag 6 with the same option/selection limits and server whitelist. It is a leaf on WINDOW only. Its viewport is at least 64 logical pixels wide and 20 high without a caption, or 34 high with a caption. Arrow/Home/End navigation requests a confirmed option; wheel scrolling is local and never selects. Older peers are not offered RADIO in their effective component catalog. No new Input/Rendering or internal-envelope version is introduced.

### Historical preview2 free-touch2 release contract

Free-touch tags0–3 and old Set tag1 bytes remain unchanged. Version2 Set uses tag5 with the
same body; Release is tag4; released-only TailAppearance is tag6; typed VisualAck is tag7.
STOP is appended input ordinal4 and accepted only from either exact participant of a v2 grant,
not observers. RELEASED/RETIRED ACK revisions are0; APPLIED revisions are>=1. Appearance carries
only the eight MutableHumanoidAppearance scalar fields and immutable original target identity.
See `FREE_TOUCH_VIEW_LIFECYCLE.md` for frame commit, exact tombstones, save/readiness ordering,
fixed10s/30s storage deadlines and recovery limits. Matching preview2 clients advertise camera5 and free-touch2; literal legacy4/1 remains supported.
