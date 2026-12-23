# Communication UI

These contracts work with any Bridge owner. The owner selects recipients and owns conversations, permissions, storage, message acceptance and moderation. The client presents the view and reports player gestures.

## Chat and notices

Call `Uis.Owner.chatComposer` with a `CHAT_COMPOSER` document. Its root is a `CHAT_TOOLBAR` with a same-owner lifecycle action and up to five button children. The root receives `OPEN` and `CLOSE`. Set a `ChatSurface.windowButton` to authorize an explicit handoff from the standard editor to a window owned by the same namespace. Escape returns to the editor. An optional `entryMedia` map registers previews by delivery ID. The client attaches these previews to visible deliveries from the same namespace when there is room beside the standard history.

Use `ClientNotices.Owner.entry` when `ClientNotices.supportsChatEntries` is true. `SYSTEM` adds a single delivery, and publishing the same owner and ID updates its presentation. If `entry` returns false, send the ordinary system fallback. `SIGNED_DECORATION` expects the exact 256-byte vanilla signature in lowercase hexadecimal. It augments the displayed content and keeps the original signature, message and reporting state. `REMOVE` clears an owned presentation by ID. Store opaque IDs and treat an emitted frame as acceptance by the transport.

`ClientNotices.Owner.toast` presents a bounded title, body, signal and up to two owner actions with a TTL. The action callback receives the player, notice ID and action. Recheck domain state and permissions on every gesture. `dismissToast` removes a notice early. Actions are clickable with the standard chat open and hidden while a command is being entered.

## Editors and views

- `LOCAL_DRAFT` keeps text on the client until the player submits. Ctrl+Enter submits and a declaration can also allow Enter. `Uis.Owner.onDraftSubmit` or `onDraftSubmitAsync` receives the scoped request, opaque reply and staged attachment IDs. Return `DraftReply.accepted(messageId)` after acceptance or `rejected(reason)` to retain the editor's contents. Use `(player, session, requestId)` when implementing idempotent storage. `onDraftActivity` carries only `START` and `STOP` with the editor scope.
- `MEASURED_LIST` wraps text to the viewport, supports inline images and retains the first visible key and pixel offset while overlapping pages are replaced. Use `MeasuredList.Request.parse` for cursor and visibility events. Keep overlapping row keys when prepending or appending. Advance `generation` when the search or data scope changes. A row action is admitted only for the current row version and enabled action. Local copy writes the visible row text to the clipboard.
- Right-click a row to open its `ActionMenu`. The Menu key or Shift+F10 opens the first visible row's menu when the list is focused. Arrow keys skip disabled items. Enter confirms the choice, and Escape dismisses the menu. Nested scrolling keeps the menu inside the list's visible area.
- `MeasuredList.Visible` reports the rows inside the actual viewport, including clipping by parent containers. The offset is measured from the top of the first visible row. Inline media is prepared when its own bounds enter the viewport and released when they leave it.
- Use `replaceMeasuredRow` with a newer row version for an isolated change. `navigate` opens a child view and takes a server-thread parent provider. Return an empty `Optional` from that provider if access to the parent has expired. On return the client restores local layout state for the matching template and editor scope.
- `ITEM_GRID` displays immutable item snapshots with tooltips and stack counts. Generate a limited visual item representation on the server. An empty string represents an empty slot. The surface exposes no item storage operations.

## Images and attachments

`MEDIA_VIEW` accepts PNG, JPEG, WebP or GIF through a `MediaView.Ref`. Declare the exact HTTPS origin, resource path, lowercase SHA-256, byte length, dimensions and expiration. A short-lived bearer is sent as `Authorization: Bearer`. Do not reuse a token across users, sessions or permissions. Most references load after a local click. In UI schema 38, attachments with a pinned HTTPS origin can load inline when the origin is the resolved IP of the connected Minecraft server. The renderer verifies length, digest and dimensions before displaying the content and releases it at expiry or when discarded. Keep decoder inputs within the documented byte and frame budgets. Removing a reference from the current document withdraws it from the view. A player can save a verified copy to a newly selected file.

For a server using its own HTTPS certificate, append `#spki-<lowercase-sha256>` to the origin and use UI schema 38. The hash identifies the certificate’s encoded public key (SPKI). The client still checks the certificate hostname and never transmits the fragment. Use a URL without a fragment for ordinary publicly trusted HTTPS.

`ATTACHMENT_INPUT` previews a locally chosen, dropped or pasted image before upload. Ctrl+V requires widget focus. An explicit confirmation posts only the inspected image bytes and MIME to the declared endpoint. Return an ASCII opaque attachment ID as a plain-text 2xx body after validating and staging the bytes. Bind the lease and returned ID to the player, current connection, owner and scope. The server must validate the ID again at submit. Dismissal discards local data, and the endpoint remains responsible for expiring incomplete and unused staged uploads.

Schema 38 also accepts the button tooltip hints `bridge.icon/1:photo`, `bridge.icon/1:microphone` and `bridge.icon/1:expressions`. Use a localized button label for hover text and accessibility. An emoji button can use `bridge.draft.insert/1:<draft-key>` to append its text to the referenced local draft without sending an action. The usual draft limits still apply.

`UiPresentation` can add `GlassMaterial` and a local `UiTransition`. The glass presentation can use Minecraft's existing background blur. Client preferences control glass, reduced motion and automatic image animation. All these capabilities require UI schema 33. Check the negotiated document catalog and the notice service capability before surfacing controls.

The [Paper SDK example](../../../examples/ui-example/src/main/java/dev/expertbridge/uiexample/ChatUiExample.java) demonstrates `/bridgedraft` and `/bridgecomposer`.

## Borderless windows and conversation bubbles

A window can opt into a compact title bar and flat actions with `bridge.window/flat/1` in its root tooltip. Use `bridge.window/flat/compact/1` for a short dialog with a smaller bottom margin. A measured list can opt into message bubbles with `bridge.measured/bubbles/1:` followed by one digit per row in its tooltip. Use `0` for left-aligned incoming messages and `1` for right-aligned outgoing messages. The row text can contain a caption on the first line and the message below it. An incorrect row map uses the standard measured-list layout.

These are optional presentation hints on schema 33. The server continues to send the same measured list, media leases and actions. Earlier clients use their standard window and list layout. Set the digits from the viewer and message author recorded on the server.
