# Wasm32 physics SDK

The [physics ABI v1 reference](../PHYSICS_ABI_V1.md) defines the binary input and output layouts, memory limits, queries and checkpoint exchange. The [physics guide](../PHYSICS.md) covers authority, simulation and presentation.

Register kernels with `ExpertBridgeApi.physics().owner(namespace)`. With `Owner.start`, Bridge schedules the step. With `Owner.evaluate`, the consumer schedules it, validates movement against the authoritative scene and publishes the accepted state with `Owner.publish`. Call these methods on the owning platform thread. `Owner.close()` stops the objects and releases their registrations.

The SDK's [Spring-chain example](../../../examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java) uses 48 bytes of explicit state for three elements. The [resource guide](../RESOURCES.md) explains how to announce an ordinary resource pack before its offer and track native apply separately from Bridge-managed resource readiness.
