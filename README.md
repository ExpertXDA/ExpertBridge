# ExpertBridge

[English documentation](docs/en/README.md) | [Русский](README.ru.md)

ExpertBridge connects Paper and Leaf plugins to the Minecraft client. Plugins can register actions, interfaces, animations, local effects, camera controls, resources and portable movement programs. The server remains authoritative for gameplay and damage.

## Install

1. Run Minecraft 1.21.11 and Java 21. Put the Paper build of Bridge in the Paper or Leaf server's `plugins` directory. [Download the current release](https://github.com/ExpertXDA/ExpertBridge/releases/latest).
2. Put the client JAR for Fabric, Forge or NeoForge in `mods`. For Fabric, install Fabric Loader 0.19.2 and Fabric API 0.141.6+1.21.11.
3. Connect and grant consent to the server's Bridge features. `/expertbridge` shows your session. Admins can use `/expertbridge status <player>`, `/expertbridge resources <player>` and `/expertbridge physics`.

Fabric Bridge includes ERP 1.2.1. The same ERP artifact is available separately. The bundled ERP handles ordinary packs on a server that has no Bridge. When Bridge transfers resources, the ERP interface shows download, verification, apply and preparation progress.

On Fabric 1.21.11, optional [server catalogs for JEI](docs/JEI-CATALOG.md) require JEI 27.55.0.122 or newer. Servers publish the recipes, categories and item variants visible to each player.

[Server extensions](docs/SERVER-EXTENSIONS.md) can add actions to the crafting table and supply wardrobe resources, animation data and previews. No additional client add-on is required. The base client can join servers without these providers.

## Develop

Add the matching `expertbridge-api` JAR as `compileOnly`. On Paper, get `ExpertBridgeApi` from Bukkit's `ServicesManager`. Install the [Spring-chain example](examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java) and run `bridgephysics <viewer>` to use an independent Wasm kernel.

- [Java SDK](docs/en/SDK.md)
- [Installation and configuration](docs/en/INSTALL.md)
- [Build, verification and rollback](docs/en/BUILD.md)
- [Compatibility](docs/en/COMPATIBILITY.md)
- [Security](docs/en/SECURITY.md)
- [License](LICENSE.md)

See the [Multimedia API](docs/en/MULTIMEDIA_API.md), [voice setup](docs/en/VOICE_COMPATIBILITY.md) and [SDK migration guide](docs/en/API_MIGRATION_3_TO_4.md) for ExpertBridge 4.

See the [changelog](CHANGELOG.md) for changes and [notices](docs/en/NOTICES.md) for distribution information.
