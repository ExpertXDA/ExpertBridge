# UI SDK quick guide — 1.2.0-dev.12 / schemas 9–16

Minecraft 1.21.11, Java 21. This development branch does not implement the complete 1.2 specification. See [навигации по SDK](README.md) for scope and evidence.

## Live refresh (dev.11)

`Uis.Owner.updateLive` is an explicit opt-in for readonly value refreshes. Identical
interactive nodes, paths and effective enabled state keep their existing readiness
barrier, so a mana counter refresh does not expire an unchanged button. Any control
change establishes a new barrier; disabling and re-enabling cannot revive an old
intent. The callback reports the current server revision. Domain revision, rights,
resources and durable idempotency still belong to the plugin. Ordinary `update`
remains strict. The default provider implementation delegates to strict `update`;
detect method availability before using an older runtime API. Schema 15 and the
wire format are unchanged. This is a full snapshot, not a network diff.

`owner.updateLive(player, session, document, Set.of("mana"))` also allows the
caption and tooltip of a named standard or selectable button to refresh when they display a value
that leaves the action's meaning intact. Action, availability, bounds or tree
changes still require acknowledgement of the new revision. The overload uses
the existing wire format.

## Local canvas and presentation (schema16)

Schema16 adds bounded, noninteractive `UiCanvas.Scene` primitives and local
timelines, plus window-root `UiPresentation` palettes, reduced motion, button sound
preferences and property transitions. Canvas data has no commands or completion
callbacks. Equal scenes keep their local clock across readonly updates; closing
the screen releases all states. Consumers must check capabilities and provide a
static document when only decoration is unavailable. `/bridgecanvas` is an
independent server example. This does not implement hit testing, a full responsive
grid, item stores, network diffs or durable gameplay operations. See the Russian
SDK guide for exact limits and the development progress report for tested scope.

With schema33, set `UiPresentation.windowTransition` to `new UiTransition(UiTransition.Effect.FADE, millis)` for a fade on open and close. The duration is 1–400 ms. The server session closes and the window stops accepting input at the start of the exit fade. Reduced motion, session resets and replacement windows bypass the remaining animation.

## Players

Install the matching Fabric, Forge or NeoForge client JAR. Fabric additionally requires Fabric API. Accept the server capabilities prompt. F8 opens the compact ExpertBridge action/binding menu; detailed options are under Settings. Server plugins open their own windows through the shared mod.

Ctrl+Shift+F8 disables server UI immediately while keeping existing Input/Rendering available. Re-enable it under F8 → Settings → Enable server UI. This does not delete server-owned items. Language follows Minecraft (Russian/English, English fallback); each plugin supplies localized content.

## Plugin integration

Use the API JAR as `compileOnly` and `depend: [ExpertBridge]`; never shade Bridge classes. Load `ExpertBridgeApi` from Bukkit ServicesManager on the server thread, check `hasUis()`, then obtain `api.uis()` and register your namespace once. Close the Owner in onDisable. The optional Paper `UiOwners.register(plugin, namespace)` helper ties the lifetime to the plugin.

```java
var root = UiNodes.node("root", UiDocument.Kind.COLUMN)
    .size(240, 70).text("Settings")
    .add(UiNodes.node("enabled", UiDocument.Kind.CHECKBOX)
        .text("Enabled").checked(true)
        .action(new ActionId("myplugin:enabled")).build())
    .build();
var document = new UiDocument(new ActionId("myplugin:settings"),
    UiDocument.SCHEMA, root);
var caps = api.uis().capabilities(playerId);
if (caps.isPresent() && caps.get().supports(document)) {
    UUID session = owner.open(playerId, document);
}
```

`onReady` confirms full client installation of a revision. `onAction` carries player/session/template/key/action/value/revision/sequence; validate gameplay permissions and current data in the handler. `current` helps reject stale asynchronous work. `onClose` reports the final close reason once. `update` returns false for stale sessions or queue pressure. Opening a second standalone window reports a conflict.

DISPATCHED only confirms UI handler dispatch; it is not a durable inventory commit. Repeated sequences return the known result without repeating the listener. Buttons wait for confirmation; bounded retries reuse the same sequence. Text fields debounce changes by 150 ms. Moving the caret alone sends nothing. Scroll, drafts, focus and selection survive applicable updates.

## Window shortcuts

UI schema 42 supports up to 16 shortcuts in a regular `WINDOW`. Each shortcut targets an existing button with an `ActionId` and uses A–Z or 0–9 with Control or Alt and optional Shift. The first press activates the visible, enabled button through the same action and revision checks as a click. Focused text fields and open menus keep their input.

```java
var windowWithKeys = document.withShortcuts(List.of(
    new UiShortcut("open_details", 'D', UiShortcut.Modifier.CONTROL)));
```

Use a distinct chord per binding and show it in the button tooltip or next to the label. A changed binding requires acknowledgement of the new revision. `UiTrees.replace` preserves bindings whose buttons survive. Clients on schema 41 and below retain the original clickable buttons and actions.

## Components

WINDOW: PANEL, ROW, COLUMN, TEXT, BUTTON, TEXT_FIELD, SEARCH, NUMBER_FIELD, SLIDER, CHECKBOX, TOGGLE, SCROLL, LIST, PROGRESS, ICON. HUD: containers, text, progress and icons, without input capture. PLAYER_INVENTORY: containers, ITEM_SLOT and READ_ONLY_SLOT.

Use `.number(value, min, max, step)` for numeric inputs/sliders, `.checked(value)` for toggles and `.tooltip(text)` for widget hints. Numeric bounds and step are validated on both peers before handlers run. The slider sends after pointer release and supports native keyboard control. Plugin updates provide canonical server values. ICON uses bounded full ItemStack JSON, decoded before tree installation.

If a new standard window snapshot changes a slider's range, step or action during a drag, the client cancels the gesture and restores the confirmed value. The user can then start a new drag.

For SEARCH, `.text(value)` sets the current query and `.tooltip(hint)` also labels the empty field. The hint is clipped to the available width.

Bounds are Minecraft logical pixels. ROW/COLUMN flow has a 4-pixel gap. SCROLL/LIST clips rendering and input and creates visible widgets. Full anchors/flex/grid/themes, every vanilla adapter and the entire required component catalog are still unfinished.

## Surfaces and storage

`owner.hud`/`removeHud` manage independent HUD groups. The HUD hides with F1, other screens, death, spectator, Tab and F3. Vanilla HUD replacement/editor is unfinished.

`owner.inventory` accepts a presentation grant, not item ownership. The grant survives screen close; readiness is asynchronous. Each ordinary inventory opening has a fresh context, and stale snapshots are rejected. Current presentation uses a scrollable two-column sidebar. Creative and other container adapters are not implemented. ITEM_SLOT sends only L/R intents; READ_ONLY_SLOT never moves an item. There is one actual vanilla cursor.

The test-only `/bridgeslot` implementation stores its one slot in RAM and must not hold production items. `hasItemStores()` is currently false on shipped adapters. Full persistence coordination with native playerdata remains unfinished. `PaperItems` preserves full native components; `ItemTransfers` produces a pure transfer plan; neither alone guarantees durable cross-participant commit. See [ITEM_STORAGE.md](../../ru/reference/ITEM_STORAGE.md).

## Independent examples and limits

`ui-example`: /bridgeui, /bridgecontrols, /bridgehud; permission expertbridge.ui-example. `status-example`: /bridgestatus, permission expertbridge.status-example; independent HUD plus read-only hotbar preview. No consumer-specific branches are present in the client.

Limits: 1024 document nodes, depth 24, 512 KiB snapshot; 256 HUD nodes, 256 inventory slots; up to 2 queued snapshots, 24 KiB fragments, 10-second assembly timeout; 64 KiB/s sustained bulk with 256 KiB burst and 60 actions/s per session. Transport currently sends complete snapshots. Proxy UI uses RemoteApi and the authenticated Velocity relay. Input/Rendering negotiation remains independent.

Actual game scripts use isolated loopback servers and explicitly owned test JVMs, with screenshots/logs/video. No Computer Use is used. Build success and server unit cycle tests do not establish full visual, accessibility, crash or performance acceptance.

## Paged lists

A LIST with `VirtualPage(total, start, pageSize, rowHeight, generation, failed)` sends one bounded page of a larger data set. Limits: 1,000,000 records; 128 rows/page; row height 10–64. Each row has y=0 and the declared height. Use `UiNodes.page(...)` and an action on the LIST. Increase generation whenever sorting/filtering changes the data set.

`UiPages.bind(owner, key, access, provider, platformExecutor, errors)` manages asynchronous page loading. The provider must quickly return a CompletionStage. Use a bounded executor and source timeouts for external I/O, and keep Bukkit access on the owning server thread. The platform executor returns completions to that thread. Access is checked before fetching and publishing. Each session runs one request for its current generation and coalesces scroll changes to the latest requested page. A new generation can load as soon as the binding has spare capacity. Closed windows and obsolete generations discard stale results. Errors retain previous rows and require user interaction to retry. Close the binding before the Owner on plugin disable.

`owner.document(player, session)` returns the current ready window/inventory tree owned by that registration. `UiTrees.replace(document, key, node)` performs a validated immutable subtree replacement. Only list navigation may use an older UI revision when the current data generation still matches; gameplay actions keep strict revision checks.

## Version compatibility and proxy

Basic documents support schema 9; paged lists require schema 10. Check `capabilities(player).supports(document)` before opening. A new server serializes basic trees for an older mod and sends a schema acknowledgement. A new mod falls back after 400 ms for older servers without acknowledgements. Unsupported components must receive your normal fallback or an update prompt. No feature is silently replaced with different gameplay semantics.

Paper RemoteApi supports UI behind Velocity. Register owners on the backend; the proxy authenticates current-backend envelopes and tears down views on switch. Input/Rendering remain independent. DISPATCHED is a listener acknowledgement, not a durable item commit.

## Sortable tables

`UiTables.Definition` declares up to 12 unique columns, a viewport height and compact row height (14–24). `Column(key,title,width,sortAction)` creates a native header button when sortAction is present; null makes a read-only header. Total width is at most 620 logical pixels. `UiTables.row` creates a native selectable row with clipped read-only text cells and selected-state narration. Selection requires schema 11.

`UiTables.table(key, definition, page, rows, pageAction, sortedColumn, ascending)` composes the header and virtual LIST `<key>.rows`. Bind UiPages to that key. Header actions use `<key>.sort.<column>` and an empty value; row actions use the stable row key and empty value. The server plugin authorizes selection/sort and publishes confirmed state. Changing sort/filter must increment page.generation and reset to the first page. Existing gameplay data is not reordered automatically. The client does not contain demo-specific routing. See the compilable `examples/docs-example/src/main/java/example/UiTableExample.java` and the working `/bridgetable` consumer in ui-example.

## Node graphs

GRAPH requires schema 12. Its typed Graph control declares up to 128 unique links and 64 direct native BUTTON children; each link references existing direct child keys. The whole document is limited to 256 graph links. Node coordinates are within ±4096; node size is 16–512 by 14–24 logical pixels. See the compilable UiGraphExample in docs-example and the `/bridgegraph` consumer.

Wheel zooms locally from 0.5 to 2 around the pointer; middle drag pans. With graph/node focus, arrows pan, +/- zoom and Home resets the view. Tab visits the background and visible nodes. Enter on the background resets the view; Enter/Space on a node invokes its registered action. Clicking activates only after release without dragging. A movable graph requires its own registered action; releasing a node drag sends `UiGraphs.Move(key,x,y)`. The owner validates application permissions/position constraints and publishes confirmed bounds. Pan/zoom never performs gameplay actions. This is non-item dragging and cannot implement inventory transfer.

The node follows the pointer during the gesture. After release, the client shows the last confirmed bounds until the owner publishes new ones.

Native rebuilds preserve focus/caret/selection before Minecraft clears them; an off-screen graph node falls back to viewport focus. Disabled ancestors block descendant actions on both peers. A pending move disables graph actions until confirmation. Demo positions are in-memory presentation state, not durable storage.

## Multiline editing

MULTILINE requires schema 13 and uses Minecraft's native MultiLineEditBox, with Enter/newlines, selection, clipboard, scrolling and narration. Node.text is the value (maximum 4096 characters). Reserve about 10 logical pixels below the field for the native character-count decoration. See the compilable UiMultilineExample in docs-example and `/bridgenotes` in ui-example.

The 150 ms debounce and pending-value coalescing keep new typing available while the previous value awaits acknowledgement. Cursor, selection anchor and native scroll survive rebuilding/resizing by stable key. Home/End/Page keys belong to a focused text editor. A server-disabled field loses focus. The server owner validates and stores text; the example keeps form data only until player quit.

Gameplay actions require UiReady for the current revision after each update. Read-only paged navigation keeps its documented same-generation exception. A repeated sequence returns its original outcome, including NOT_READY, rather than becoming an executable deferred command.

Generate a complete standalone project with [PLUGIN_QUICKSTART_EN.md](PLUGIN_QUICKSTART.md).

## Dropdowns

DROPDOWN requires schema 14. Build it with `UiNodes.node("mode", Kind.DROPDOWN).size(240,18).text("Mode").choices(options,"normal").action(actionId)`. Each `UiDocument.Option(value,label,enabled)` has a unique ASCII key (1–96 characters) and a label up to 256 characters; at most 128 options. Selected is empty or references an existing option. A selected disabled option remains readable, but cannot be activated. This is a leaf control. See the compiled UiDropdownExample in docs-example.

The popup opens above/below according to available room, shows up to eight scrollable rows and remains inside the viewport. It handles clicks before covered sibling controls. Escape closes the popup first; outside clicks close it and follow normal routing. Native Tab, arrows, Home/End and Enter/Space work. Long labels use a wrapped tooltip. Repeated stationary mouseMoved callbacks do not undo keyboard navigation; actual pointer movement changes the highlighted option.

The owner receives the selected key as action.value(), rechecks application permissions and publishes the confirmed Choice via owner.update. The bridge rejects unavailable/unknown options and enforces current ready/revision/sequence checks. An empty list displays a localized empty state and sends no choice. Component catalogs are filtered by negotiated schema; always also check supports(document), since existing kinds may have newer properties.

## Bounded asynchronous sources (dev.9)

`UiPages.bind(owner,key,new UiPages.Limits(64,5000),access,provider,platformExecutor,errors)` sets the number of unresolved provider stages per binding (1–256) and the presentation deadline in milliseconds (100–60,000). The existing overload uses these defaults. An obsolete request occupies its slot until it settles. When the binding is at capacity, a session with an in-flight request keeps only its latest requested viewport.

Timeout displays an error but retains admission until the original stage settles. Closing a window also retains that slot, so repeated open/close cannot bypass the bound. Expired results are never published. After settlement only the latest desired request of a still-valid window starts. When capacity is full, new work gets failed-state and RejectedExecutionException through errors; other owners remain active. Previously loaded rows stay intact.

This bounds unresolved stages; it cannot interrupt arbitrary external IO. Return CompletionStage promptly, use your own bounded executor/source timeouts and settle futures correctly. Closing a binding removes handlers/deadlines without pretending to stop a foreign worker. Effective enabled ancestors and access are checked before fetch/publish; the document is reread after access callbacks that may change or close it.

The compiled UiPagedExample in docs-example includes a two-thread source executor with a queue of 16. Close its binding before Owner on disable. Its finite row tasks drain without waiting on the platform thread. Filter generic business listeners by business keys before applying strict owner.current/revision checks: UiPages separately handles read-only LIST ranges, whose valid same-generation request may carry an older revision. UI Showcase follows this rule.

## Radio groups (schema 15)

RADIO reuses Choice/Option: `.choices(options,selected).action(actionId)`, up to 128 unique options with per-option enabled state. It is a WINDOW leaf. Minimum width is 64 logical pixels; minimum height is 20 without a caption or 34 with one. Rows are 18 pixels high and overflow scrolls locally. A three-row captioned example uses 240×70. See the compiled UiRadioExample in docs-example.

One native focus target represents the group. Tab moves between controls. Vertical/horizontal arrows select an enabled option, Home/End select the enabled edges. Enter/Space selects the first enabled option if there is no selection. Repeating an already selected value sends no new action. Wheel scrolling never changes selection. Long labels have bounded tooltips and complete RU/EN narration.

The owner receives the option key, rechecks application permissions and publishes confirmed Choice. While waiting, the old selection remains and the group waits for acknowledgement. Foreign/removed/disabled values and sequence replays are rejected. An already selected disabled option remains readable. Effective ancestor enabled state is enforced on both peers.

Scroll survives applicable updates/resizing; a newly confirmed choice is brought into view. Reopening uses the server's value. Check supports(document) and provide an explicit fallback or update notice for an older mod.


## Schema17: adaptive panes and connection-local navigation (dev.13)

`Kind.ADAPTIVE` and `UiNodes.Builder.adaptive(primaryKey,secondaryKey,twoColumnsAt,threeColumnsAt)` author a WINDOW-only container with two or three direct SCROLL children. Primary and secondary must be different direct child keys. The two-column threshold is >=256 logical pixels; the three-column threshold is greater and <=4096. Check the peer's `supports(document)` and provide a separate static document for older catalogs.

The independent `/bridgepanes <player>` SDK example uses 420/680: primary below420, primary+secondary below680, all panes in source order above. The server selects semantic panes; the client reflows only presentation, preserving action IDs/keys and independent scrolls. The window width is limited by viewport−16/root maximum; text is measured with the actual font without scaling glyphs. Documents without ADAPTIVE keep their existing layout. This does not claim the whole anchor/grid/min-max requirement.

A bounded client cache retains visual offsets and focus/caret/selection for10 minutes within the connection (32 templates ×128 offsets). Restoration intersects current stable keys. Pending operations, optimistic field values and items are never cached. Focus text must match (SEARCH allows case normalization), with positions clamped by current text. Reset/consent revoke/disconnect clear it after closing the screen. Use distinct semantic keys for different targets/pages.

Development evidence is scoped in ExpertMagic/docs/bridgegui/dev4-work.md and the subsequent validation report. Full Bridge acceptance, persistent ItemStores and all loader/OS/input/audio/load cases remain open; hasItemStores is still false.
