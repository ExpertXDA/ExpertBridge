# Projects using ExpertBridge

[English](DEPENDENT_PROJECTS.md) | [Русский](../ru/DEPENDENT_PROJECTS.md)

Each plugin ships its own JAR. Use the Java SDK as a compile-only dependency. At runtime obtain the service from Paper or Leaf and check the negotiated client features before opening a window, granting a media channel or sending a visual effect.

| Project | Integration |
| --- | --- |
| ExpertChat | Messenger UI, notices, live calls, proximity voice, video and spatial music. Chat can run by itself and can use Simple Voice Chat for calls when Bridge is absent. |
| ExpertMagic | Prepared resources, animations, effects, physics and UI. Keep the existing fallback for players without Bridge. |
| ExpertEcho | Bridge server API and rendered effects. |
| ExpertCombat | Bridge animations and combat effects. |
| LovsPlayer | Camera and animation integration through the public Bridge API. |
| LastThread | Contextual key and wheel input, plus visuals for threads and the protective cocoon. |
| ExpertResourcePacks | Resource staging and loading. The embedded Fabric copy and standalone Fabric distribution use the same revision. |

A directory name alone does not establish a runtime dependency. Check dependency declarations, service lookups and reflection before upgrading a plugin. See the [migration guide](API_MIGRATION_3_TO_4.md) and [ecosystem verification](ECOSYSTEM_COMPATIBILITY.md).
