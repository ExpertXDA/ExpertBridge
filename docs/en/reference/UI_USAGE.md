# Use ExpertBridge interfaces

Install the client JAR for your Minecraft 1.21.11 loader. The Fabric build also requires Fabric API. On a server with ExpertBridge, accept the features you want to use at the trust prompt. Server plugins open their own interfaces from commands and gameplay interactions.

## Controls

In Minecraft, open **Options → Controls → Key Binds** and click **ExpertBridge Controls**. To get there from the game, assign **Open ExpertBridge controls** in the **ExpertBridge** category. The category also contains the native Bridge **Push to Talk** binding.

The **Key Map** identifies free and assigned keys, mouse buttons and shared bindings. Select a key to see the action, its owner when available, and the interactions registered by Bridge. A blank owner shows as **Source not specified**. The map uses assignments exposed through Minecraft's key bindings and the Bridge action registry.

Use Escape or the window's close control to return. Tab moves focus, the wheel scrolls, and longer lists also support Home, End and Page Up/Down where provided. Text entry holds keyboard focus. A numeric field validates the input locally and a slider sends its value on release. The server confirms actions and values. The client interface uses the Minecraft language, with English as fallback. Plugins supply translations for their own content.

**Ctrl+Shift+F8** closes server-driven interfaces and disables reopening. Use **ExpertBridge controls → Settings → Enable server UI** to enable them again.

## Examples on Paper or Leaf

Install the corresponding Bridge server and client artifacts and the example plugin JAR separately. The [build guide](../BUILD.md) lists the Gradle outputs. Example permissions default to operators.

| Command | Interface | Permission |
| --- | --- | --- |
| `/bridgeui` | Counter, input and scrollable list | `expertbridge.ui-example` |
| `/bridgecontrols` | Checkbox, slider, validated number and search | `expertbridge.ui-example` |
| `/bridgecatalog` | Paged catalog with 10,000 rows | `expertbridge.ui-example` |
| `/bridgetable` | Table with sorting and row selection | `expertbridge.ui-example` |
| `/bridgegraph` | Graph with selection, zoom and pan | `expertbridge.ui-example` |
| `/bridgeradio` | Single selection with keyboard navigation | `expertbridge.ui-example` |
| `/bridgeselect` | Dropdowns with keyboard navigation | `expertbridge.ui-example` |
| `/bridgenotes` | Multiline editor with server confirmation | `expertbridge.ui-example` |
| `/bridgehud` | Read-only status text and bar | `expertbridge.ui-example` |
| `/bridgestatus` | Toggle the example health HUD and read-only inventory preview | `expertbridge.status-example` |

`/expertbridge status` shows connection features and versions. `/expertbridge download` shows compatible download choices. For repository releases, loader links and update prompts, see [configuration](../CONFIGURATION.md). For plugin integration, see the [UI SDK](UI_API.md) and [example plugin quickstart](PLUGIN_QUICKSTART.md).
