# Build, verify and roll back ExpertBridge

Use the [build guide](../BUILD.md) for Java, the checked-in Gradle wrappers, pinned compile-only dependencies and ERP inputs. The [release guide](../RELEASE.md) lists the distributable JARs, source ZIP and checksum inventory.

All compiled artifacts live under the Gradle project output directories, including `api/build/libs`, `paper/build/libs`, `velocity/build/libs`, `fabric/build/libs` and `visual-examples/build/libs`. NeoForge uses its own project output. Forge uses the wrapper under `forge`. Match binaries by version and SHA-256. A native test uses the production JARs with dedicated server and client profiles. Unit results and ZIP checks cover their own layers. Native timings, frames and audio belong to the exact runtime that recorded them.

Before an update, save the active server and proxy configuration and their JARs, along with the installed client set. Stop the affected processes, replace the matching set and check both the connection and the rebuilt resource state. The Fabric Bridge package includes its ERP revision.

Starting with 4.1.1, the client checks GitHub in the background at game startup. The main menu offers to update when a newer stable release lists the same Minecraft version and loader in `INVENTORY.json`. After confirmation, Bridge verifies the download, replaces its JAR after Minecraft exits and starts the same client again. The previous JAR is saved under `expertbridge-updates` in the game profile. If the install cannot be updated automatically, the client offers a direct download. Set `-Dexpertbridge.updateCheck=false` in the launcher JVM arguments to disable the check.

For rollback, stop the affected processes and restore the old set, including any consumer plugins that require the old API. Restore standalone ERP if that client setup used it. An empty local cache is repopulated on the next connection.
