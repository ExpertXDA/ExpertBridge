# Installation

1. Use Minecraft 1.21.11 and Java 21. Put the Paper build of Bridge in the Paper or Leaf server's `plugins` directory.
2. On the client, install Fabric Loader 0.19.2 and Fabric API 0.141.6+1.21.11. Put the matching Fabric Bridge JAR in `mods`.
3. Connect and grant consent to the server's Bridge features. Run `/expertbridge` to see your negotiated state. Admins can use `/expertbridge status <player>`.
4. If the deployment uses Velocity, install the Velocity JAR on the proxy and follow [the relay configuration](CONFIGURATION.md#velocity).

Fabric Bridge includes ERP 1.2.1. Install the separate ERP JAR when you want ordinary pack handling without installing Bridge. The bundled ERP handles ordinary resource packs if the connected server has no Bridge. Bridge-specific features are negotiated with the server.

For standalone testing, the Paper plugin and client suffice. The example plugin is optional. [Build and rollback](BUILD.md) covers a change to an existing installation.

## Controls

Open **Options → Controls → Key Binds → ExpertBridge Controls** to edit Bridge actions and inspect the keyboard map. You can assign a shortcut in the ExpertBridge section of Key Binds. The map lists each key's configured game and Bridge actions, including the mod or plugin ID when available.
