# ExpertBridge Java API reference

[Русский](../../ru/reference/API.md) · [SDK overview](../SDK.md)

Use the `expertbridge-api` JAR from the installed distribution as `compileOnly`. Paper and Leaf integrations declare `depend: [ExpertBridge]` in `plugin.yml` and load `ExpertBridgeApi` from the Bukkit services manager. A mod integration declares `expertbridge` as a dependency. Velocity integrations use the plugin ID `expertbridge`. The Bridge runtime supplies its API classes.

## Input action lifetime

```java
var bridge = Objects.requireNonNull(
    getServer().getServicesManager().load(ExpertBridgeApi.class));
var action = bridge.input().action(new ActionDefinition(
    new ActionId("myplugin:scarf/grab"),
    "Scarf", "Grab", "Activate grab",
    Set.of(EventType.PRESS), List.of(71), Scope.BACKEND
).localized("ru_ru", "Шарф", "Схватить", "Активировать захват"));

action.onInput(event -> {
    var player = getServer().getPlayer(event.player());
    if (player != null && player.hasPermission("myplugin.grab")) {
        player.sendMessage("Grab received");
    }
});
```

In this example, 71 is GLFW's code for G. Call `action.grant(playerId)` when the action becomes available to a player and `revoke` when eligibility changes. Keep the handle and close it in `onDisable()`. Close returned subscriptions when you stop using them.

| Use | Method |
| --- | --- |
| Create, update and remove a managed registration | `api.action(definition)`, `handle.update(definition)`, `handle.close()` |
| Deliver or withdraw a registered action | `handle.grant(uuid)`, `handle.revoke(uuid)` |
| Subscribe to one action or all actions | `handle.onInput(handler)`, `api.onInput(handler)` |
| Observe session or disconnect | `api.onSession(handler)`, `api.onDisconnect(handler)` |
| Inspect input status and negotiated types | `api.state(uuid)`, `api.capabilities(uuid)` |
| Choose vanilla input fallback | `api.fallbackRequired(uuid)` |

Use the same ActionId when renaming an action. Labels are presentation only. Registration and availability are separate. A duplicate registration or update to an unknown ID fails rather than implicitly taking ownership. Revoke terminates the current hold without deleting the user's saved binding. The manifest can include bounded `en_us` and `ru_ru` labels. It falls back to English and then to the definition's basic strings.

## Platform threads

On Paper and Leaf use the Bukkit server thread, including events and calls from a completion handler. Schedule results of asynchronous work back onto that thread. On a standalone mod server, obtain `BridgeServices.require()` after the service starts and call it on the Minecraft server thread. Keep client classes out of a server entry point. On Velocity retrieve the `VelocityBridge` instance and call `execute(api -> { ... })`. The proxy serializes callbacks on its executor.

Wrong-thread calls can throw `IllegalStateException`. Listener exceptions are logged without preventing other listeners from running. Keep blocking I/O off the platform thread.

## Event semantics

- PRESS ignores operating-system repeat. DOUBLE_PRESS uses two physical transitions within the configured interval, including the boundary. The default is 250 ms via `input.double-press-ms`.
- HOLD_START fires at the inclusive hold threshold, normally 300 ms. HOLD_END can come from release, revoke, reset, disconnect or the watchdog. Declare both for a hold action and handle `InputEvent.synthetic()`.
- A completed chord takes precedence over its constituent single actions. Potential single actions wait for release or the hold threshold. A chord completed after a single hold has started waits for another press cycle.
- A binding with multiple keys produces CHORD if the action declares it, or PRESS otherwise. RELEASE and hold are available when declared. Pause from another screen, chat or loss of focus ends active input.
- Bindings use physical GLFW codes, with mouse buttons from −1 through −8. A chord holds up to four keys. Unavailable or hidden actions send no input.

## Authorization, fallback and proxy

Treat client input as a request. Check the real item, ownership, permissions, distance, cooldown and world before applying gameplay. UI availability only controls presentation. Bridge validates the connection, consent, ACTIVE state, acknowledged manifest, action and event type, epoch, sequence, backend and rate limit.

`BACKEND` binds a shortcut to a specific ServerId. `NETWORK` shares a shortcut within NetworkId at the same actual endpoint. Configure the backend with the same server ID and relay secret policy as Velocity. Regenerate per-player availability from the plugin's own state when the player joins a backend. Keep the internal authenticated relay under Bridge ownership.

## Version information

`api.clientVersion(uuid)` returns the client's reported version after HELLO. It is empty before the handshake and after disconnect. Velocity forwards the report to its authenticated backend. The report is useful for diagnostics and compatibility decisions.

Use `/expertbridge status <player>` from the console or with `expertbridge.admin.status`. See [client downloads and stable update configuration](../CONFIGURATION.md) for the minimum version, recommendations, loader-specific URLs and the server updater.
