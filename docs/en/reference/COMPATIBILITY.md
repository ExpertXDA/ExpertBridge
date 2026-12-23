# Compatibility

| Target | Version | Artifact |
| --- | --- | --- |
| Fabric | Minecraft 1.21.11, Loader 0.19.2, Fabric API 0.141.6+1.21.11 | Fabric Bridge with bundled ERP |
| Paper | Minecraft 1.21.11, Java 21 | Paper Bridge |
| Leaf | Minecraft 1.21.11, Java 21 | Paper Bridge |
| Velocity | 3.4.0 line, Java 21 | Velocity Bridge on the proxy and Paper Bridge on each backend |
| Forge | Minecraft 1.21.11, Forge 61.1.0 | Forge Bridge |
| NeoForge | Minecraft 1.21.11, NeoForge 21.11.48 | NeoForge Bridge |

Authoritative physics requires a Paper or Leaf adapter and a negotiated client capability. Older clients use the subset of capabilities they share with the server. ERP handles ordinary Minecraft resource packs on servers without Bridge.

Physical custom blocks retain their native carrier and collision for clients without block presentation. A mob keeps its native body when full replacement is unavailable. Use `CustomItems.Owner.presentation` to prepare a display stack for each viewer. Until the relevant native pack is ready, the display stack uses the carrier's item and armor assets. A cinematic's server events still run for the original audience when client presentation is unavailable.

Verification records identify the exact loader, server and JARs used in each scenario. Check the [changelog](../../../CHANGELOG.md) for version-specific release notes.
