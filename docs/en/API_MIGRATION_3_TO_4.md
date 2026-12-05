# SDK migration from 3.0.0 to 4.0

Use the SDK from the same build as the target server. Minecraft 1.21.11 and Java 21 are still required. Existing 3.0.0 Java SDK entry points remain available. `ExpertBridgeApi` adds `hasMultimedia()` and `multimedia()` as default methods, so an adapter may continue to serve the 3.0.0 features without supplying media. The version-independent feature gate belongs before any reference to the media service.

```java
var api = getServer().getServicesManager().load(dev.expertbridge.api.ExpertBridgeApi.class);
if (api != null && api.hasMultimedia()) {
    // The 4.0 integration can obtain a media owner here.
}
```

For a single plugin binary that also runs against the 3.0.0 API, isolate Multimedia references in an optional adapter and check that the runtime exposes `hasMultimedia()` before linking that adapter. Keep your existing fallback for absent providers. An active Bridge game session and a connected voice provider describe different things. Use `api.multimedia().capabilities(playerId)` for supported media and the active audio route.

An integration that already sends private SVC audio can keep its invitation and membership policy. With a 4.0 media service, open a channel for the call and update `channel.access(playerId, access)` on join or leave. Own the channel with your plugin name and close it on call teardown. ExpertChat uses this approach for group calls while retaining its standalone SVC provider. Similar changes are unnecessary for existing resource, animation and physics consumers that never use media.

The native lanes have their own TLS connections and versioned control messages. Older clients can keep ordinary Bridge features; they do not open the new Bridge audio or video connections. See [architecture](MULTIMEDIA_ARCHITECTURE.md) for lifecycle and [Multimedia API](MULTIMEDIA_API.md) for compiled examples, permissions and frame formats.
