package dev.expertbridge.client;

import com.mojang.logging.LogUtils;

import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.core.Profiles;

import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Keeps optimistic binding changes on the render thread and serializes profile disk I/O. */
final class ClientProfileStore {
    private final ExecutorService io =
            Executors.newSingleThreadExecutor(
                    task -> {
                        Thread thread = new Thread(task, "ExpertBridge profiles");
                        thread.setDaemon(true);
                        return thread;
                    });
    private final Map<ActionId, List<Integer>> localBindings = new HashMap<>();
    private final Map<ActionId, Boolean> localHidden = new HashMap<>();
    private Profiles profiles;

    void load(Minecraft minecraft, Consumer<Profiles> onLoad) {
        io.execute(
                () -> {
                    try {
                        var loaded =
                                new Profiles(
                                        minecraft
                                                .gameDirectory
                                                .toPath()
                                                .resolve(
                                                        "config/expertbridge/profiles.properties"));
                        minecraft.execute(
                                () -> {
                                    profiles = loaded;
                                    onLoad.accept(loaded);
                                });
                    } catch (Exception ex) {
                        minecraft.execute(
                                () -> ClientBridge.recordError("Profile load: " + ex.getMessage()));
                    }
                });
    }

    boolean ready() {
        return profiles != null;
    }

    boolean trusted() {
        return profiles.trusted(ClientBridge.origin, ClientBridge.network);
    }

    void saveTrust(boolean value) {
        var current = profiles;
        String origin = ClientBridge.origin;
        String network = ClientBridge.network;
        save(() -> current.trust(origin, network, value));
    }

    List<Integer> binding(ActionDefinition action) {
        return localBindings.getOrDefault(
                action.id(),
                profiles == null
                        ? action.recommendedKeys()
                        : profiles.binding(
                                ClientBridge.origin,
                                ClientBridge.network,
                                ClientBridge.server,
                                action));
    }

    boolean hidden(ActionDefinition action) {
        return localHidden.getOrDefault(
                action.id(),
                profiles != null
                        && profiles.hidden(
                                ClientBridge.origin,
                                ClientBridge.network,
                                ClientBridge.server,
                                action));
    }

    void bind(ActionDefinition action, List<Integer> keys) {
        if (!ready()) return;
        var current = profiles;
        String origin = ClientBridge.origin;
        String network = ClientBridge.network;
        String server = ClientBridge.server;
        localBindings.put(action.id(), List.copyOf(keys));
        ClientBridge.rebind();
        save(() -> current.bind(origin, network, server, action, keys));
    }

    void hide(ActionDefinition action) {
        if (!ready()) return;
        var current = profiles;
        String origin = ClientBridge.origin;
        String network = ClientBridge.network;
        String server = ClientBridge.server;
        boolean hidden = !hidden(action);
        localHidden.put(action.id(), hidden);
        ClientBridge.rebind();
        save(() -> current.hide(origin, network, server, action, hidden));
    }

    void reset(ActionDefinition action) {
        if (!ready()) return;
        var current = profiles;
        String origin = ClientBridge.origin;
        String network = ClientBridge.network;
        String server = ClientBridge.server;
        localBindings.put(action.id(), action.recommendedKeys());
        ClientBridge.rebind();
        save(() -> current.reset(origin, network, server, action));
    }

    void clearOverrides() {
        localBindings.clear();
        localHidden.clear();
    }

    void unload() {
        profiles = null;
    }

    void shutdown() {
        io.shutdown();
        try {
            if (!io.awaitTermination(2, TimeUnit.SECONDS)) {
                LogUtils.getLogger()
                        .warn("ExpertBridge profile writes did not finish before shutdown");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @FunctionalInterface
    private interface Change {
        void run() throws Exception;
    }

    private void save(Change change) {
        io.execute(
                () -> {
                    try {
                        change.run();
                        Minecraft.getInstance().execute(ClientBridge::rebind);
                    } catch (Exception ex) {
                        Minecraft.getInstance()
                                .execute(
                                        () ->
                                                ClientBridge.recordError(
                                                        "Save failed: " + ex.getMessage()));
                    }
                });
    }
}
