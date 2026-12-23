package dev.expertbridge.examples;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomMobs;
import dev.expertbridge.api.PreparedResourceBundle;
import dev.expertbridge.api.Visuals;
import org.bukkit.Bukkit;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class AuthoredMobExample implements AutoCloseable {
    private static final String NAMESPACE = "bridgeexamples";
    private static final ActionId TYPE = new ActionId(NAMESPACE + ":authored_husk");
    private final Visuals visuals;
    private final JavaPlugin plugin;
    private final Map<UUID, CustomMobs.Mob> bindings = new HashMap<>();
    private CustomMobs.Owner owner;
    private Visuals.PreparedMeshAsset registered;

    AuthoredMobExample(JavaPlugin plugin, Visuals visuals) {
        this.plugin = plugin;
        this.visuals = visuals;
        Path archive = plugin.getDataFolder().toPath().resolve("mob-catalog.zip");
        if (Files.isRegularFile(archive))
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> load(archive));
    }

    private void load(Path path) {
        try (var input = Files.newInputStream(path)) {
            var bundle = visuals.prepareResourceBundle(input.readNBytes(PreparedResourceBundle.MAX_BYTES + 1));
            var entries = visuals.prepareMeshCatalog(NAMESPACE, bundle);
            if (entries.size() != 1) throw new IllegalArgumentException("Expected one authored mob asset");
            Path clipFile = path.resolveSibling("mob-clips.tsv");
            var clips = Files.isRegularFile(clipFile) ? AuthoredMobClips.read(clipFile, bundle.hash()) : Map.<String, CustomMobs.Clip>of();
            Bukkit.getScheduler().runTask(plugin, () -> register(entries.getFirst(), clips));
        } catch (IllegalPluginAccessException stopped) {
            // The example plugin was disabled before registration.
        } catch (IOException | RuntimeException error) {
            plugin.getLogger().warning("Could not import mob-catalog.zip: " + error.getMessage());
        }
    }

    private void register(Visuals.PreparedMeshAsset prepared, Map<String, CustomMobs.Clip> importedClips) {
        var mobs = Bukkit.getServicesManager().load(CustomMobs.class);
        if (mobs == null) {
            plugin.getLogger().warning("CustomMobs is unavailable");
            return;
        }
        boolean meshAdded = false;
        boolean visualAdded = false;
        try {
            var clips = importedClips.isEmpty() ? Map.of("idle", exampleIdle(prepared.definition())) : importedClips;
            var motions = clips.containsKey("idle") ? Map.of(CustomMobs.Motion.IDLE, "idle") : Map.<CustomMobs.Motion, String>of();
            var variant = new CustomMobs.Variant(prepared.definition().id(), 1, Visuals.Transform.IDENTITY, List.of(),
                    CustomMobs.Body.REPLACE, clips, motions);
            meshAdded = visuals.registerMesh(prepared.mesh());
            if (!meshAdded) throw new IllegalStateException("Mesh registration unavailable");
            visuals.register(prepared.definition());
            visualAdded = true;
            owner = mobs.owner(plugin.getName());
            owner.register(new CustomMobs.Definition(TYPE, 1, "minecraft:husk", Map.of("default", variant)));
            registered = prepared;
            plugin.getLogger().info("Imported " + prepared.definition().id() + " (" + prepared.definitionHash()
                    + "), authored clips: " + importedClips.size());
        } catch (RuntimeException error) {
            if (owner != null) owner.close();
            owner = null;
            if (visualAdded) visuals.unregister(prepared.definition().id());
            if (meshAdded) visuals.unregisterMesh(prepared.mesh().id());
            plugin.getLogger().warning("Could not register the authored mob: " + error.getMessage());
        }
    }

    private static CustomMobs.Clip exampleIdle(Visuals.Asset asset) {
        var node = asset.parts().stream()
                .filter(part -> part.kind() == Visuals.Kind.MODEL && part.view() != Visuals.View.FIRST_PERSON)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Expected a visible model node"));
        var raised = new Visuals.Transform(new Visuals.Vec(0, .25, 0), Visuals.Rotation.IDENTITY, Visuals.Vec.ONE);
        return new CustomMobs.Clip(Map.of(node.key(), List.of(
                new Visuals.Keyframe(0, Visuals.Transform.IDENTITY),
                new Visuals.Keyframe(550, raised),
                new Visuals.Keyframe(1100, Visuals.Transform.IDENTITY))), true, 0);
    }

    void bind(Player viewer, UUID entityId) {
        if (registered == null) throw new IllegalStateException("Place a valid bridgeexamples mob-catalog.zip in the example plugin folder");
        if (visuals.version(viewer.getUniqueId()) < Visuals.MOB_BODY_VERSION)
            throw new IllegalStateException("Viewer needs a client with mob body replacement");
        if (!(Bukkit.getEntity(entityId) instanceof Husk actor) || actor.getWorld() != viewer.getWorld())
            throw new IllegalArgumentException("The authored example requires a Husk in the viewer's dimension");
        if (bindings.containsKey(viewer.getUniqueId())) throw new IllegalStateException("Clear the previous authored mob first");
        var model = owner.bind(entityId, TYPE, "default")
                .orElseThrow(() -> new IllegalStateException("Could not bind the authored mob to that Husk"));
        bindings.put(viewer.getUniqueId(), model);
    }

    void clear(UUID viewer) {
        var model = bindings.remove(viewer);
        if (model != null) model.close();
    }

    void play(UUID viewer, String name) {
        var model = bindings.get(viewer);
        if (model == null || !model.play(name, 1)) throw new IllegalStateException("No authored mob or unknown clip: " + name);
    }

    @Override public void close() {
        if (owner == null) return;
        owner.close();
        bindings.clear();
        visuals.unregister(registered.definition().id());
        visuals.unregisterMesh(registered.mesh().id());
    }
}
