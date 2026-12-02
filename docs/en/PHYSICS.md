# Physics and Wasm ABI

Use `bridge.physics().owner(namespace)` to register a kernel and manage its lifetime. `Owner.start` schedules steps in Bridge. Consumers with their own gameplay tick can use `Owner.evaluate`, validate movement against the server's world, and publish the accepted state with `Owner.publish`. Close the owner on disable.

The authoritative game adapter releases damage, contact, sound and inventory events. Client-side prediction runs the same supported interpreter module. If a necessary query returns `UNKNOWN`, prediction waits for authoritative state. Full snapshots and base-referenced deltas support reconciliation. A missing base requests a full snapshot.

Wasm32 modules use one fixed memory of up to 64 pages. The ABI uses little-endian fields and explicit state bytes. `bridge_abi_version`, input/output pointer and capacity functions return `i32`. `bridge_init` and `bridge_step` use `(i32, i32, i32, i32) -> i32` and return the used output bytes. The fixed memory and global values are restored before each call. Module instructions, memory operations and host queries charge a common limit.

| Limit | Value |
| --- | ---: |
| Explicit state | 4096 bytes |
| Parameters | 2048 bytes |
| Input events | 4096 bytes |
| Host queries per call | 64 |
| Ordered output proposals | 64 |

WASI, a Wasm start section, memory growth and system I/O are unavailable. The [ABI offset and function reference](../PHYSICS_ABI_V1.md) specifies input, output and query layouts. The [example kernel](../../examples/visual-examples/src/main/resources/physics/spring-chain.wat) has 48 bytes of state.
