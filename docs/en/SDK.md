# Java SDK

Depend on the matching `expertbridge-api` JAR as `compileOnly`. For Paper declare `depend: [ExpertBridge]` and load the Bukkit service during plugin enable.

```java
var bridge = getServer().getServicesManager().load(ExpertBridgeApi.class);
if (bridge != null && bridge.hasPhysics()) {
    getLogger().info("Bridge Physics is available");
}
```

| API | Use |
| --- | --- |
| `input()`, `clients()` | Action registration, player input, negotiated capability and session events |
| `uis()`, `itemStores()` | GUI documents, slots and item persistence |
| `visuals()`, `worldVisuals()` | Local visual assets and world programs |
| `animations()`, `cameras()`, `actorControl()` | Player pose, camera and actor controls |
| `resourceProfiles()` | Versioned dependencies and readiness per viewer |
| `physics()` | Shared motion kernels and authoritative state updates |
| `sceneMedia()`, `clientNotices()` | Scene playback and client notices |
| `multimedia()` | [Live voice, video and programmatic sources](MULTIMEDIA_API.md) |

Check the service and viewer capability before using an optional feature. Register on the owning platform thread. Recheck ownership and permissions before acting on an input event. Close owners and subscriptions on plugin disable.

See [communication UI](reference/COMMUNICATION_UI.md) for standard chat controls, local drafts, measured lists, attachments and interactive notices.

On Paper, obtain `CustomBlocks`, `CustomItems`, `CustomMobs`, `Blueprints` and `NetworkVisuals` through the Bukkit Services Manager. For native `ItemStack` conversion and world display templates, add the Paper JAR as a `compileOnly` dependency and use the public `PaperContent` adapter. See the [content API](reference/FOUNDATION_CONTENT_API.md), [custom items and equipment](reference/CUSTOM_ITEMS.md) and [ExpertBridgeContentDemo](../../examples/content-demo/README.md).

Install the [Spring-chain example](../../examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java) and run `bridgephysics <viewer>`. The example registers its own Wasm module. Its [WAT source](../../examples/visual-examples/src/main/resources/physics/spring-chain.wat) is included in the repository. See the [Java API reference](reference/API.md) and the [UI quickstart](reference/PLUGIN_QUICKSTART.md) for other integrations.
