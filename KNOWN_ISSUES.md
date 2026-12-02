# Known verification limits

The 3.0.0 development candidate targets Minecraft 1.21.11. Fabric with Paper or Leaf is the main game test profile. The current platform matrix is in [English](docs/en/COMPATIBILITY.md) and [Russian](docs/ru/COMPATIBILITY.md).

Full acceptance includes clean loader combinations, repeated cold and warm starts, timing under network delay, runtime and queue budgets, and lifecycle transitions. A checked build or isolated native scenario covers the versions and conditions listed for that run.

The packaged Spring-chain demonstrates integration with an independent Wasm module. Its test results cover the Java SDK and the recorded runtime scenario.
