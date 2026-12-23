# Protocol and lifecycle

A connection negotiates the common protocol and advertises capabilities. User consent and active session state govern Bridge features. A viewer can receive a resource or object only when the server includes that viewer in its audience.

The epoch is part of protected resource, world and physics traffic. Reconnects, consent changes and Velocity backend switches retire the previous state. Late work is checked against the session that created it. The client retains trust and encrypted cache approvals by scope across ordinary reconnects. A server receives only hashes approved for its own origin and network ID.

WorldVisuals can use server ticks or elapsed real time. Server-clock visuals advance from synchronized ticks within a bounded prediction window. A paused or stalled clock limits further presentation. A late viewer starts from current state. Confirmed one-shot events use deduplication.

A client advertising `expertbridge:world/fragment-clock-v1` can receive a confirmed server tick in a WorldVisuals fragment. The server sends a separate clock message when a suitable fragment is unavailable. Clients without the capability always receive a separate clock message.

A receiver advertising `expertbridge:world/block-frame-palette-v1` can receive custom block frames with a frame-local model palette. Identical model descriptions appear once per frame. Each position references a palette entry. Integrity checks, acknowledgements and the expanded frame limit apply to both formats. Velocity selects the format independently on the backend and client connections.

On standalone Paper, a Fabric client with ERP coordination can opt in to native pack batch notices. After flushing the model pack queue, Bridge sends the UUIDs of offers announced through the model pack and resource profile APIs in that session. ERP closes its current collection window only when the announced offers are present and cover the collected packs. Native consent, download and staged GUI resource checks still govern application. Other native packs use the normal collection window.

The client negotiates the features both peers support. Older clients can continue with a compatible renderer or a plugin-provided fallback. The server remains the source of authority for physics, damage and permissions.

See [resource profile readiness](RESOURCES.md) and the [protocol reference](reference/PROTOCOL.md).
