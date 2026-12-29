package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import org.bukkit.plugin.Plugin;

/** A bootstrap file for clients. The server still sends vanilla carrier stacks. */
final class PaperNativeCatalog {
    private PaperNativeCatalog() {}

    static void export(Plugin host, PaperCustomItems items, PaperCustomBlocks blocks, PaperCustomMobs mobs) {
        var placement = new HashMap<ActionId, dev.expertbridge.api.CustomBlocks.Definition>();
        for (var block : blocks.definitions()) {
            block.placementItem().ifPresent(item -> placement.put(item, block));
        }
        var rows = new ArrayList<String>();
        for (var item : items.definitions()) {
            var block = placement.get(item.id());
            var model = item.model().orElseGet(() -> {
                if (block == null) return null;
                var appearance = block.models().get(block.defaultState());
                return appearance == null ? null : appearance.itemModel();
            });
            rows.add(item.id().value() + "\t" + item.carrier().value() + "\t"
                    + (block == null ? "-" : block.id().value()) + "\t"
                    + (model == null ? "-" : model.value()));
        }
        for (var mob : mobs.definitions()) {
            for (var variant : mob.variants().values())
                rows.add("@mob\t" + mob.id().value() + "\t" + mob.entityType() + "\t" + variant.asset().value());
        }
        rows.sort(Comparator.naturalOrder());
        try {
            var target = host.getDataFolder().toPath().resolve("native-catalog.tsv");
            if (!Files.isRegularFile(target) || !Files.readAllLines(target).equals(rows))
                Files.write(target, rows);
        } catch (IOException error) {
            host.getLogger().warning("Could not export client catalog: " + error.getMessage());
        }
    }
}
