# Architecture

| Module | Responsibility |
| --- | --- |
| `api` | Public Java types, service contracts and extensions |
| `core` | Shared session, action, resource and replication rules |
| `paper` | Bukkit service, authoritative world access and diagnostics |
| `velocity` | Authenticated relay, backend lifecycle and proxy action ownership |
| `minecraft-common` | Client negotiation, resource staging, input, rendering and prediction |
| Loader modules | Fabric, NeoForge and Forge entry points and platform bindings |
| `examples` and `labs` | Integration examples and isolated game tests |

The platform adapter invokes server APIs on the owning thread. Worker results are scoped to their generation and session before publication. ERP owns the coordinated native pack apply on Fabric. Resource confirmation and GPU, audio or module preparation return separate results to a common profile.

The server validates each resource profile graph at registration. The validated plan holds the required dependency order and its budget. The session coordinator tracks viewer ownership, leases, and readiness. Client GUI assets go through format checks before they enter the native reload queue.

Velocity separates availability for backend-owned actions from authority over proxy-local actions. A backend switch changes the session epoch. The client discards owner-scoped state as the old session closes.

See [protocol and lifecycle](PROTOCOL.md), [resources](RESOURCES.md) and [physics](PHYSICS.md).
