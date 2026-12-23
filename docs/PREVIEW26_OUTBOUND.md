# Full26 test candidate: explicit opt-in, not release

## FIRST: enable only when you intend to test the experimental pipeline

The two flags below must BOTH be true in the existing ExpertBridge backend config:

```yaml
transport:
  async-preparation: true
  async-protected-dispatch: true
```

Defaults are BOTH false. Installing the new JAR alone does not enable asynchronous outbound work. Merge these keys into the existing configuration; do not replace your configuration or secrets. Restart is required to recreate the runtime, performed by the server owner or in an explicitly isolated test server. No live server was restarted by this candidate preparation.

Both flags remain off by default because actual three-loader client recovery and native gameplay gates are incomplete. Preparation=true alone does not enable worker encryption. Protected dispatch=true with preparation=false is an invalid combination, not a supported mode. After restart, confirm the actual runtime startup line exactly: `Outbound transport mode: ASYNC_PREPARATION_AND_PROTECTED_DISPATCH (Paper standalone)`. This is computed from the constructed runtime, not merely echoed configuration. Legacy and preparation-only modes have distinct startup messages.

## Included and deliberately unchanged

Bridge 1.3.0-dev.40-lovs-preview.17: bounded preparation and ordered encryption for resource/UI/world/animation producers, exact completion callbacks, safe retry of worker rejection before execution, resource one-chunk lookahead, immutable typed final VisualBatch assembly on the existing worker, bounded UI validation metadata cache. No arbitrary caller callbacks or mutable array aliases are passed to the worker.

Independent default behavior improvement: ServerAvatars skips a redundant cached transfer only after the exact valid prepared acknowledgement. This is separate from the opt-in flags. Cold transfer and registration still run on the owner thread.

LovsPlayer 0.1.30-lovs-preview.25 source and JAR are reused exactly. Appearance asynchronous persistence from full25 stays included. No coherent animation clock, additional visual/carry fixes or relationship-persistence asynchronous migration is included here.

## Measured tradeoffs, not server TPS promises

Headless transport-sink fixtures use real AES-GCM, strict resource hash and ordered chunks, actual UI assembly, and no fabricated client acknowledgement. In the last same-volume 128-peer resource benchmark, owner cumulative allocation fell about77% and owner CPU984-1000ms to516-641ms; worker CPU increased, so total CPU improvement is not established. Resource completion in the synthetic50ms schedule was about30seconds versus19.3seconds legacy. This is a bounded-throughput tradeoff, not a faster-download claim or measured live latency. Normal128 small UI documents all admitted, completed in300ms synthetic time. Large-document overload admitted33 initially, required780 rejected retry attempts, and completed all128 after16.9seconds; each individual assembly took at most3.7seconds. Overload capacity is different and must not be described as an equal-capacity latency win.

## Remaining gates

This is a test-only opt-in candidate, not a final release. Fresh aggregate tests, exact packaged artifact verification, isolated Paper lifecycle with flags OFF and ON, and actual Fabric/Forge/NeoForge recovery/gameplay/visual tests are still required. The earlier completed tests are scoped evidence, not full visual parity. No production deployment, source APPLY or live restart occurs during staging.

Queue byte/job limits apply to their respective preparation and protected-dispatch budgets. They are not a cap on the whole plugin, the world or the JVM heap; cached assets, active transfers and other subsystems have separate lifetimes and limits.
