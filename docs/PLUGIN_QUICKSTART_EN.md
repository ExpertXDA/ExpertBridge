# Create a standalone UI plugin

Requirements: Python 3, JDK 21 and a built ExpertBridge checkout. From the Bridge root:

```powershell
python -X utf8 .\tools\new-ui-plugin.py --name MyBridgeAddon --out C:\Development\MyBridgeAddon
cd C:\Development\MyBridgeAddon
.\gradlew.bat build --offline
```

The default namespace is the lower-case project name; the command is namespace + ui (`/mybridgeaddonui`), permission `mybridgeaddon.ui`, default OP. Override them with --namespace, --package and --command. The destination must be absent or empty; existing projects are never overwritten. The addon cannot be named ExpertBridge, which would depend on itself. Use different namespaces/commands for different plugins.

The generator copies the local public SDK, Bukkit API and verified Gradle wrapper. Its Java dependencies are local compileOnly files, so the addon never shades Bridge/Bukkit classes or imports core, NMS or loader code. The wrapper itself needs its cached distribution or network on first use. sdk-dependencies.json records the exact versions and hashes.

The complete JavaPlugin includes RU/EN labels, a compact counter/form window, capabilities checks, server-side permission checks for each action, per-player state and cleanup on quit/disable. Form data remains in memory until quit; it is not persistent storage. Install the built addon JAR beside Paper ExpertBridge, install the client mod, allow the server and use your command.

Edit document() and action() in BridgeAddonPlugin. Keep stable ActionIds/keys, check capabilities before new components and recheck application permissions/state for each action. See [UI_API_EN.md](UI_API_EN.md) and [ITEM_STORAGE.md](ITEM_STORAGE.md) for contracts and current limitations.

In dev.6 two separately generated projects built offline and loaded together on real Paper, using one unchanged Fabric client JAR. Their counters/text remained independent across window changes. CRC, Java-21 bytecode and compileOnly isolation were checked. This evidence covers SDK consumption, not the complete UI 1.2 specification.

In dev.9 the generator created NewVersionSdk again and its separate offline Java 21 build passed. Its JAR runs alongside the older dev.6 SDK consumer on the same unchanged client mod. The frozen dev9-verified SDK case contains starter-project.zip and compile-proof. See UI_API_EN.md and the compiled UiPagedExample for bounded asynchronous providers.
