# Client chat notices v1

`api.hasClientNotices()` / `api.clientNotices()` exposes a generic, presentation-only
normal-chat service. The current implementation supports standalone BridgeServer
adapters. The proxy RemoteApi reports unsupported, rather than forwarding an
unowned notice. Check `supported(player)` before relying on client key labels.

```java
ClientNotices notices = api.clientNotices();
ClientNotices.Owner owner = notices.register("example");
owner.chat(player, new ClientNotices.Notice(
    "Invitation received · {open} to open",
    Map.of("open", new ActionId("example:open"))));
// On plugin disable:
owner.close();
```

The server supplies already-localized plain text. The client substitutes the
current locally remapped and localized keyboard, mouse or chord label for each
named `{placeholder}` at receipt. Hidden, unavailable and unbound actions use the
native unbound label. Unlisted placeholders remain literal. Substitutions are not
recursive. The result goes to ordinary chat (`displayClientMessage(..., false)`),
not the action bar. There are no clickable components, commands, scripts, callbacks
or action messages in this protocol.

Registration exclusively owns a namespace (maximum 128 registrations); referenced
ActionIds must belong to that namespace. It is independent of UI registrations.
Text is limited to 2048 Java characters, with 8 key placeholders (names up to 32
ASCII characters). Outer wire slot 43 carries at most 8192 bytes. Four notices and
16384 encoded bytes are permitted in each sliding second per viewer across all
owners, checked independently on server and client. A false `chat` result means
unsupported or rate limited; true means emitted, not delivery acknowledged.

Notices require active Bridge consent and a version-1 capability announcement for
the current session epoch. Global per-viewer increasing sequences reject duplicates
and replays. Repeated capability announcements, capability toggles, or closing and
reopening an owner cannot reset the server's session budget. Disconnect, consent
revocation and backend switch clear negotiation. The client also clears its guard
on reset. Old clients are never sent unsupported notice packets.

The LovsPlayer relationship invitation fallback uses this service with the existing
`lovsplayer:open` action. Other server relationship error messages retain their
original actionbar destination. Without notice support, the invitation is delivered
as normal chat with `/lovsplayer relations`, not a guessed default key.

Validation: `ClientNoticesTest` covers codec bounds, immutable payloads, malformed
frames, ownership, thread confinement, capability/consent/epoch checks, lifecycle,
client-only direction rejection, replay and sliding rate limits. `RelationshipNoticeTests`
covers original RU/EN invite strings and placeholder binding. Native client compilation
checks the Minecraft chat call. A live graphical remapping/chat comparison remains
separate acceptance work; these tests do not claim framebuffer parity.
