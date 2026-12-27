# Server-driven JEI catalogs

ExpertBridge Fabric 5.0.2 on Minecraft 1.21.11 supports JEI 27.55.0.122. Servers can publish per-player recipe cards using standard play plugin messages. This requires neither a client extension nor a dependency on the Paper side of ExpertBridge. Servers choose the provider ID, categories, localized text, item data and visibility. Bridge registers no chat command for this feature.

## Lifecycle

1. Register the incoming channel `expertbridge:jei_request` and outgoing channel `expertbridge:jei_snapshot`. Register the incoming channel before players join so the client sees the channel announcement.
2. With compatible JEI installed, the client requests a catalog only when the server advertises the request channel. A request is exactly 9 bytes, a version byte `4` followed by a signed 64-bit scope. The client polls every 100 ticks. Treat the scope as an opaque token for the current client level. Echo it unchanged. The client clears catalogs when it changes levels, disconnects or detects channel removal.
3. For each player and provider, send a complete authorized view on a new scope and when the view changes. Recheck permissions and world membership after asynchronous lookups. Keep crafting authorization server-side. Never send hidden recipes, private item data or unlock conditions. To remove an existing view, publish empty arrays for all four lists.
4. To open the provider's categories from your own server command, send a separate control message `{"provider":"bakery","open":true}` after a successful publication. It leaves the view unchanged. Use a fresh revision.

## Framing

All integers use big-endian network order. Encode one complete JSON object as UTF-8 before splitting, without compression. Each snapshot frame carries these fields in order.

| Offset | Type | Field |
| --- | --- | --- |
| 0 | byte | Protocol 4 |
| 1 | int64 | Scope copied from the request |
| 9 | int64 | Revision, strictly increasing per player, provider and scope |
| 17 | int32 | Byte offset in the encoded JSON |
| 21 | int32 | Total JSON byte length, 2 to 2,000,000 |
| 25 | bytes | 1 to 16,000 consecutive bytes |

Send all frames of one message consecutively on the server thread. The receiver assembles one message at a time. Offset zero starts a new message. A changed scope, wrong revision, gap or invalid length cannot complete the pending message. A complete view replaces only that provider's previous view. Multiple plugins can listen on the same request channel, each with a distinct provider ID. Across providers, the client accepts up to 16 catalogs, 64 categories, 2,048 recipes and 4,000,000 encoded bytes per level.

## Minimal catalog

```json
{
  "provider": "bakery",
  "categories": [
    {"id":"oven","title":"Oven","icon":"{\"id\":\"minecraft:furnace\"}"}
  ],
  "recipes": [
    {
      "id": "bread/rye",
      "category": "oven",
      "stationIcon": "{\"id\":\"minecraft:furnace\"}",
      "inputs": [{"icon":"{\"id\":\"minecraft:wheat\"}","count":3}],
      "outputs": [{
        "icon":"{\"id\":\"minecraft:bread\",\"components\":{\"minecraft:item_model\":\"bakery:rye\"}}",
        "variant":"bakery:rye",
        "count":1
      }],
      "heading":"Rye bread",
      "footer":"Bake for 10 s"
    }
  ],
  "removedVanilla": [],
  "replacedItems": []
}
```

All four arrays are required. The provider is a resource namespace matching `[a-z0-9_.-]{1,48}`. Category IDs and recipe IDs are distinct resource paths of length 1–192, unique within each list. Use stable IDs and category order. Titles are nonblank and at most 128 characters. JEI pre-registers 64 neutral category slots at startup. Only categories with visible recipes are shown. The server supplies the title and icon for each slot.

* Each icon, including `stationIcon`, is a **string** containing a Minecraft item stack encoded with the current game's item stack codec. Send a valid, nonempty item with count 1. In input/output arrays a separate integer `count` of 1–1,000,000 controls the displayed amount. A card has 0–16 inputs and 1–12 outputs.
* Omit `variant` for standard JEI item stacks. For a custom variant use a namespaced model ID matching the stack's `minecraft:item_model` or an entry in `minecraft:custom_model_data.strings`. Variants are distinguished by provider, carrier item and model. Keep each variant's appearance consistent. Bridge indexes them as a dedicated JEI ingredient type and supports R/U on matching inventory items without registering global item subtype handlers.
* Optional `grid` is a row-major array of exactly nine integers. Each entry is a zero-based input index or -1 for an empty cell. Repeat the index to show repeated items, one per occupied slot. Omit for an automatic layout.
* Optional `heading` defaults to the first result's display name. Optional `hints` replaces the heading with exactly four short strings for an instruction card. Optional `footer` is one short line. An optional `source` object with `translationKey`, `label` and `description` switches to a source card with no inputs and one output. The label is the fallback translation.
* `removedVanilla` contains fully qualified vanilla recipe IDs. `replacedItems` contains fully qualified item IDs to remove from the standard sidebar and applicable equipment operations. An optional recipe `shortcut` matching a replaced item ID exposes the replacement recipe when looking up that base item. These filters last only while an active provider requests them.

## Paper example

Use a separate instance per plugin. Call `enable()` from the plugin's `onEnable()`. The example publishes a cached JSON string for all players allowed by the supplied predicate. For changing views, compare the player's last scope and authorized JSON before sending. Drop cached state on quit. Use Paper's normal plugin channel cleanup on disable.

```java
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class RecipePublisher {
    private static final String REQUEST = "expertbridge:jei_request";
    private static final String SNAPSHOT = "expertbridge:jei_snapshot";
    private static final String EMPTY = """
        {"provider":"bakery","categories":[],"recipes":[],"removedVanilla":[],"replacedItems":[]}
        """;
    private final Plugin plugin;
    private final Predicate<Player> allowed;
    private final String catalog;
    private long revision;

    public RecipePublisher(Plugin plugin, Predicate<Player> allowed, String catalog) {
        this.plugin = plugin;
        this.allowed = allowed;
        this.catalog = catalog;
    }

    public void enable() {
        var channels = plugin.getServer().getMessenger();
        channels.registerOutgoingPluginChannel(plugin, SNAPSHOT);
        channels.registerIncomingPluginChannel(plugin, REQUEST, (channel, player, request) -> {
            if (request.length != 9 || request[0] != 4) return;
            long scope = ByteBuffer.wrap(request, 1, 8).getLong();
            send(player, scope, allowed.test(player) ? catalog : EMPTY);
        });
    }

    public void send(Player player, long scope, String json) {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        if (data.length < 2 || data.length > 2_000_000) throw new IllegalArgumentException("Invalid snapshot length");
        long id = ++revision;
        for (int offset = 0; offset < data.length; offset += 16_000) {
            int length = Math.min(16_000, data.length - offset);
            var frame = ByteBuffer.allocate(25 + length).put((byte) 4).putLong(scope).putLong(id)
                    .putInt(offset).putInt(data.length).put(data, offset, length);
            player.sendPluginMessage(plugin, SNAPSHOT, frame.array());
        }
    }
}
```

The example sends on every valid poll for clarity. Apply a per-player request rate limit and suppress unchanged snapshots before using large catalogs in production.
