package dev.expertbridge.paper;

import dev.expertbridge.api.*;

import org.bukkit.*;
import org.bukkit.event.*;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;

import java.util.*;
import java.util.function.Consumer;

/** Optional Paper SDK helper tying namespace lifetime to a Bukkit plugin. Do not shade this class. */
public final class UiOwners {
    private UiOwners() {}

    public static Uis.Owner register(Plugin plugin, String namespace) {
        if (!Bukkit.isPrimaryThread())
            throw new IllegalStateException("UI registration requires server thread");
        if (!plugin.isEnabled()) throw new IllegalStateException("Plugin owner is disabled");
        var api =
                Objects.requireNonNull(
                        plugin.getServer().getServicesManager().load(ExpertBridgeApi.class),
                        "ExpertBridge service unavailable");
        if (!api.hasUis())
            throw new UnsupportedOperationException(
                    "This server adapter does not provide UI services");
        var owner = new Managed(plugin, api.uis().register(namespace));
        plugin.getServer().getPluginManager().registerEvents(owner, plugin);
        return owner;
    }

    private static final class Managed implements Uis.Owner, Listener {
        private final Plugin plugin;
        private final Uis.Owner delegate;
        private final Thread ownerThread = Thread.currentThread();
        private boolean closed;

        Managed(Plugin plugin, Uis.Owner delegate) {
            this.plugin = plugin;
            this.delegate = delegate;
        }

        public Optional<UiDocument> document(UUID player, UUID session) {
            return delegate.document(player, session);
        }

        @EventHandler
        public void disabled(PluginDisableEvent event) {
            if (event.getPlugin() == plugin && Thread.currentThread() == ownerThread) close();
        }

        public boolean current(UUID player, UUID session, long revision) {
            return delegate.current(player, session, revision);
        }

        public UUID open(UUID player, UiDocument document) {
            return delegate.open(player, document);
        }

        public boolean inventory(UUID player, UiDocument document) {
            return delegate.inventory(player, document);
        }

        public void removeInventory(UUID player, ActionId template) {
            delegate.removeInventory(player, template);
        }

        public boolean hud(UUID player, UiDocument document) {
            return delegate.hud(player, document);
        }

        public void removeHud(UUID player, ActionId template) {
            delegate.removeHud(player, template);
        }

        public boolean update(UUID player, UUID session, UiDocument document) {
            return delegate.update(player, session, document);
        }

        public boolean updateLive(UUID player, UUID session, UiDocument document) {
            return delegate.updateLive(player, session, document);
        }

        @Override
        public boolean updateLive(UUID player, UUID session, UiDocument document, Set<String> liveLabelKeys) {
            return delegate.updateLive(player, session, document, liveLabelKeys);
        }

        public void close(UUID player, UUID session) {
            delegate.close(player, session);
        }

        public Subscription onAction(Consumer<Uis.Action> listener) {
            return delegate.onAction(listener);
        }

        public Subscription onClose(Consumer<Uis.Closed> listener) {
            return delegate.onClose(listener);
        }

        public Subscription onReady(Consumer<Uis.Ready> listener) {
            return delegate.onReady(listener);
        }

        public void close() {
            if (closed) return;
            if (Thread.currentThread() != ownerThread)
                throw new IllegalStateException("UI owner cleanup requires server thread");
            closed = true;
            try { delegate.close(); }
            finally { HandlerList.unregisterAll(this); }
        }
    }
}
