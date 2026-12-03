# Physics ABI v1 reference

Register a Wasm32 module with `ExpertBridgeApi.physics().owner(namespace)`. All calls use the owning platform thread. Use `Owner.start` when Bridge should schedule steps, or `Owner.evaluate` and `Owner.publish` when your plugin owns the gameplay tick. Validate motion against the authoritative scene before publishing. `Owner.close()` releases registrations and stops objects.

The `bridgephysics <viewer>` command in `examples/visual-examples` runs the Spring-chain kernel. The three linked elements store positions and velocities in 48 bytes of explicit state. Compile the example from WAT with WABT 1.0.39.

```powershell
wat2wasm examples/visual-examples/src/main/resources/physics/spring-chain.wat -o examples/visual-examples/src/main/resources/physics/spring-chain.wasm
.\gradlew.bat :visual-examples:jar
```

## Module and memory

Chicory 1.7.5 interprets the module. The artifact has one fixed linear memory of up to 64 pages. Admission rejects an automatic `start` section, `memory.grow`, WASI, SIMD, JVM references and memory imports. Before each call the runtime restores initial memory and globals. The host passes the previous step's state as explicit bytes.

`bridge_abi_version`, `bridge_input_ptr`, `bridge_input_capacity`, `bridge_output_ptr` and `bridge_output_capacity` take no arguments and return `i32`. `bridge_init` and `bridge_step` have the signature `(i32, i32, i32, i32) -> i32`. Their arguments give the input pointer and actual length, then the output pointer and capacity. The return value gives the bytes used in output. A negative return signals failure. Input and output regions must be disjoint. Multibyte fields use little-endian order.

### Input

| Byte offset | Format | Field |
| ---: | --- | --- |
| 0 | `i32` | ABI version |
| 4 | `i32` | State schema |
| 8 | `i64 × 2` | Object UUID |
| 24 | `i64 × 2` | Generation and logical tick |
| 40 | `i32` | Step duration in microseconds |
| 44 | `i32 × 3` | State, parameter and event lengths |
| 56 | `i64 × 3` | Seed, scene revision and gameplay time in microseconds |
| 80 | `f64` | Time scale |
| 88 | `f64 × 3` | Position in blocks |
| 112 | `f64 × 3` | Velocity in the consumer's units |
| 136 | `f32 × 4` | Quaternion in XYZW order |
| 152 | `i64` | Reserved, zero |
| 160 | Bytes | State, parameters and events in that order |

### Output

| Byte offset | Format | Field |
| ---: | --- | --- |
| 0 | `i32 × 4` | ABI version, state schema, state length and proposal count |
| 16 | `i64` | Next seed |
| 24 | `f64 × 3` | Position |
| 48 | `f64 × 3` | Velocity |
| 72 | `f32 × 4` | Quaternion in XYZW order |
| 88 | `i64` | Reserved, zero |
| 96 | Bytes | State followed by proposals of `(i32 type, i32 ordinal, i64 value)` |

State is limited to 4096 bytes, parameters to 2048 bytes and input events to 4096 bytes. Output can carry up to 64 ordered proposals. Vector components must be finite. Quaternion length is checked against unit length.

## Scene queries and budgets

`bridge.query(kind, startPtr, endPtr, resultPtr)` reads two triples of `f64`. Kind 1 queries blocks. Kind 2 is reserved for entity adapters. The call returns `0` for `MISS`, `1` for `HIT` and `2` for `UNKNOWN`. The result buffer contains the distance fraction, the three normal components and two `i64` target identifiers. The adapter defines access to the world. Fabric returns `UNKNOWN` for an unavailable chunk or an unsupported entity query and holds prediction until the next authoritative snapshot.

A guest call has 200,000 work units. Each instruction consumes one unit. `memory.copy` and `memory.fill` additionally consume one unit for each 16 bytes, rounded up. Each host query consumes 128 units, with up to 64 queries per call. Call depth is limited to 64 and the operand stack to 1024. The aggregate step budget is 2,000,000 work units, including memory restoration. The server checks its 2 ms slice before starting the next object. Measure p95 in game with the actual workload.

## Snapshots and authority

The client acknowledges the module hash and can request a full snapshot. The authoritative gameplay consumer applies damage, awards items and emits hit sounds after accepting a result. In snapshot-only mode the client receives display state. Kernel parameters and saved guest state stay on the server.

Clients declare compact checkpoint support separately. Clients without that capability receive full snapshots. The first snapshot includes object identity and module parameters. Subsequent deltas can reference the exact tick of the last sent snapshot. A client with a missing base requests a full snapshot and retains the last confirmed state. The server checks that the request matches the active object generation and permitted audience. Periodic full snapshots also restore the base.

For resource dependencies, declare a known ordinary pack with `Visuals.expectVanillaPack(viewer, packId)` before sending the Minecraft offer. ERP waits for the offer during collection. Vanilla success reflects the native apply result. Bridge-managed resources carry separate commit-readiness and application signals. See [resources and readiness](RESOURCES.md).
