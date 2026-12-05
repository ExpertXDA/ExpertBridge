# ExpertBridge modules and entry points

`api` contains types used by consumer plugins. Bukkit plugins resolve `ExpertBridgeApi` through the services manager. Native server integrations use `BridgeServices`. Compile against `expertbridge-api` as `compileOnly` and resolve the implementation from the running platform.

| Area | Entry point |
| --- | --- |
| Actions, availability, contexts and input events | `bridge.input()` |
| Negotiated capabilities, version and session lifecycle | `bridge.clients()` |
| UI, visuals, animations and optional item stores | `bridge.uis()`, `bridge.visuals()`, `bridge.animations()`, `bridge.itemStores()` |
| Prepare resources before an effect can use them | `bridge.resourceProfiles()` |
| Authoritative simulation and prediction | `bridge.physics()` |
| Voice, video and programmatic sources | [Multimedia API](../MULTIMEDIA_API.md) |

```java
var bridge = Bukkit.getServicesManager().load(ExpertBridgeApi.class);
var grab = bridge.input().action(grabDefinition);
var sessions = bridge.clients().onSession(event -> updateFallback(event.player()));
```

The example assumes the Bridge plugin is available. If Bridge is optional, resolve the service before registering actions. Close subscriptions and handles on the owning platform thread.

| Directory | Responsibility |
| --- | --- |
| `api/` | Public integration contracts |
| `core/` | Sessions, manifests, protocol, registries and server services |
| `paper/`, `velocity/` | Platform events, transport and commands |
| `minecraft-common/` | Shared Minecraft client state, input, UI and rendering |
| `fabric/`, `forge/`, `neoforge/` | Loader entry points and adapters |
| `examples/` | Compilable examples and standalone demo plugins |
| `tools/` | Build and release packaging |

On the server, `BridgeServer` owns sessions. `BridgeActionCatalog` holds actions and contexts, and `BridgeManifest` organizes them into revisions. `ServerAnimations` manages actors, timelines and scenes. `AnimationDelivery` manages viewers and their caches. `UiOutboundQueue` queues UI output within the transport budget.

On the client, `ClientBridge` owns connection and consent state. `ClientInputRouter` routes gestures and bindings, `ClientProfileStore` persists local preferences, and `ClientRemoteUi` manages windows and HUD. Separate animation components own animation state and apply poses.

The Gradle path can differ from the source directory. For example, `:animation-example:build` reads `examples/animation-example` and writes the JAR under `animation-example/build/libs`. See [build and rollback](BUILD_UPDATE.md).
