package dev.expertbridge.client;

import com.mojang.logging.LogUtils;

import dev.expertbridge.api.ClientState;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.core.UiAssembly;
import dev.expertbridge.core.UiNegotiation;
import dev.expertbridge.core.UiSessionGuard;
import dev.expertbridge.core.UiSupport;
import dev.expertbridge.core.UiWire;
import dev.expertbridge.core.Wire;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;

import java.util.UUID;

/** Owns negotiation, snapshot assembly and presentation of remote UI surfaces. */
final class ClientRemoteUi {
    ClientRemoteUi() { ClientAvatarPreview.installNative(); }
    private final UiSessionGuard sessions = new UiSessionGuard();
    private final UiAssembly assembly = new UiAssembly();
    private final UiNegotiation negotiation = new UiNegotiation();
    private boolean blocked;
    private boolean announced;
    private Object inventoryScreen;
    private UiWire.Snapshot windowAfterLevelLoad;

    boolean enabled() {
        return !blocked;
    }

    void enabled(boolean enabled) {
        blocked = !enabled;
        if (blocked) {
            if (ClientBridge.state == ClientState.ACTIVE) {
                ClientBridge.send(new Wire.UiFeatures(ClientBridge.epoch(), 0));
            }
            reset();
        } else if (ClientBridge.active()) {
            announce();
        }
    }

    void announceIfNeeded() {
        if (!announced && !blocked) announce();
    }

    private void announce() {
        announced = true;
        ClientBridge.send(
                new Wire.UiFeatures(ClientBridge.epoch(), negotiation.begin(ClientBridge.now(), ClientAvatarPreview.installed() ? UiDocument.SCHEMA : 25)));
    }

    void tick(long now) {
        InventoryUiOverlay.tick(now);
        if (windowAfterLevelLoad != null && !(Minecraft.getInstance().screen instanceof LevelLoadingScreen)) {
            var snapshot = windowAfterLevelLoad;
            windowAfterLevelLoad = null;
            if (active()) {
                try {
                    present(snapshot);
                } catch (RuntimeException invalid) {
                    rejectSnapshot(snapshot.session(), invalid);
                }
            }
        }
        if (active() && announced) {
            int fallback = negotiation.fallback(now);
            if (fallback != 0)
                ClientBridge.send(new Wire.UiFeatures(ClientBridge.epoch(), fallback));
        }
    }

    void inventoryOpened(Object screen) {
        if (active() && inventoryScreen != screen) {
            inventoryScreen = screen;
            UUID context = UUID.randomUUID();
            InventoryUiOverlay.begin(context);
            ClientBridge.send(new Wire.UiInventoryOpen(ClientBridge.epoch(), context));
        }
    }

    void inventoryClosed(UUID context) {
        inventoryScreen = null;
        for (UUID id : InventoryUiOverlay.sessions()) sessions.close(id);
        send(new Wire.UiInventoryClose(ClientBridge.epoch(), context));
    }

    void send(Wire.Packet packet) {
        if (active()) ClientBridge.send(packet);
    }

    void close(UUID session) {
        discardDeferredWindow(session);
        sessions.close(session);
        assembly.discard(session);
        send(new Wire.UiClose(ClientBridge.epoch(), session));
    }

    void reset() {
        inventoryScreen = null;
        windowAfterLevelLoad = null;
        sessions.reset();
        ClientHud.clear();
        ClientChatToolbar.clear();
        InventoryUiOverlay.clear(false);
        announced = false;
        negotiation.reset();
        assembly.reset();
        var remote = remoteScreen();
        if (remote != null) remote.closeRemote();
        if (Minecraft.getInstance().screen instanceof RemoteRadialScreen radial) radial.closeRemote();
        RemoteUiScreen.clearNavigation();
    }

    void disconnect() {
        reset();
        sessions.disconnect();
    }

    void features(Wire.UiFeatures packet) {
        if (packet.epoch() == ClientBridge.epoch() && active())
            negotiation.acknowledge(packet.schema());
    }

    void snapshot(Wire.UiChunk packet) {
        if (packet.epoch() != ClientBridge.epoch()
                || !active()
                || !sessions.observe(packet.session())) return;
        try {
            assembly.accept(packet, ClientBridge.now()).ifPresent(this::present);
        } catch (RuntimeException ex) {
            rejectSnapshot(packet.session(), ex);
        }
    }

    private void rejectSnapshot(UUID session, RuntimeException error) {
        LogUtils.getLogger().warn("ExpertBridge UI snapshot could not be presented (session={})", session, error);
        closeSurfaces(session, false);
        close(session);
        ClientBridge.recordError(ClientBridge.text("ui_invalid").getString());
    }

    private void present(UiWire.Snapshot snapshot) {
        var minecraft = Minecraft.getInstance();
        try {
            UiSupport.validate(snapshot.document());
            if (!ClientAvatarPreview.installed() && snapshot.document().minimumSchema() > 25) {
                close(snapshot.session());
                return;
            }
            negotiation.acknowledge(snapshot.document().schema());
        } catch (IllegalArgumentException invalid) {
            close(snapshot.session());
            return;
        }
        if (deferUntilLevelLoaded(minecraft, snapshot)) return;

        if (snapshot.document().surface() == UiDocument.Surface.WINDOW
                && minecraft.screen instanceof RemoteUiScreen screen && screen.closing()) screen.closeRemote();

        if (snapshot.document().surface() == UiDocument.Surface.HUD) {
            ClientHud.update(snapshot);
            ready(snapshot);
        } else if (snapshot.document().surface() == UiDocument.Surface.CHAT_COMPOSER) {
            ClientChatToolbar.update(snapshot);
            ready(snapshot);
        } else if (snapshot.document().surface() == UiDocument.Surface.PLAYER_INVENTORY) {
            if (InventoryUiOverlay.update(snapshot)) ready(snapshot);
            else close(snapshot.session());
        } else if (minecraft.screen instanceof RemoteRadialScreen radial) {
            if (!radial.session().equals(snapshot.session())) close(snapshot.session());
            else if (snapshot.document().root().kind() == UiDocument.Kind.RADIAL) {
                if (radial.update(snapshot)) ready(snapshot);
                else radial.onClose();
            } else {
                radial.closeRemote();
                minecraft.setScreen(new RemoteUiScreen(snapshot, radial.nextSequence()));
                ready(snapshot);
            }
        } else if (remoteScreen() != null) {
            var screen = remoteScreen();
            if (screen.session().equals(snapshot.session())) {
                if (snapshot.document().root().kind() == UiDocument.Kind.RADIAL) {
                    // A fresh hold must have a fresh session/sequence space.
                    screen.closeRemote();
                    close(snapshot.session());
                    return;
                } else if (!screen.template().equals(snapshot.document().template())) {
                    if (snapshot.revision() <= screen.revision()) return;
                    minecraft.setScreen(screen.routed(snapshot));
                } else screen.update(snapshot);
                ready(snapshot);
            } else {
                close(snapshot.session());
            }
        } else if (minecraft.screen instanceof ChatScreen chat && ClientChatToolbar.allowsWindow(chat, snapshot)) {
            var screen = new RemoteUiScreen(snapshot);
            screen.returnTo(chat);
            minecraft.setScreen(screen);
            ready(snapshot);
        } else if (minecraft.screen == null) {
            ClientBridge.resetInput();
            minecraft.setScreen(snapshot.document().root().kind() == UiDocument.Kind.RADIAL
                    ? new RemoteRadialScreen(snapshot) : new RemoteUiScreen(snapshot));
            ready(snapshot);
        } else {
            close(snapshot.session());
        }
    }

    private boolean deferUntilLevelLoaded(Minecraft minecraft, UiWire.Snapshot snapshot) {
        if (snapshot.document().surface() != UiDocument.Surface.WINDOW) return false;
        if (windowAfterLevelLoad != null) {
            if (!windowAfterLevelLoad.session().equals(snapshot.session())) {
                close(snapshot.session());
                return true;
            }
            if (snapshot.revision() <= windowAfterLevelLoad.revision()) return true;
            windowAfterLevelLoad = null;
        }
        if (!(minecraft.screen instanceof LevelLoadingScreen)
                || snapshot.document().root().kind() == UiDocument.Kind.RADIAL) return false;
        windowAfterLevelLoad = snapshot;
        if (Boolean.getBoolean("expertbridge.lab"))
            LogUtils.getLogger().info("BRIDGE_UI_WAIT_FOR_LEVEL template={} revision={}",
                    snapshot.document().template(), snapshot.revision());
        return true;
    }

    private void discardDeferredWindow(UUID session) {
        if (windowAfterLevelLoad != null && windowAfterLevelLoad.session().equals(session)) windowAfterLevelLoad = null;
    }

    void result(Wire.UiResult packet) {
        if (packet.epoch() != ClientBridge.epoch()) return;
        var screen = remoteScreen();
        if (screen != null && !screen.closing() && screen.session().equals(packet.session())) {
            screen.result(packet);
        }
        if (Minecraft.getInstance().screen instanceof RemoteRadialScreen radial
                && radial.session().equals(packet.session())) radial.result(packet);
        InventoryUiOverlay.result(packet);
    }

    void remoteClose(Wire.UiClose packet) {
        if (packet.epoch() != ClientBridge.epoch()) return;
        discardDeferredWindow(packet.session());
        sessions.close(packet.session());
        assembly.discard(packet.session());
        closeSurfaces(packet.session(), true);
    }

    private void closeSurfaces(UUID session, boolean animateWindow) {
        ClientChatToolbar.close(session);
        InventoryUiOverlay.close(session);
        ClientHud.close(session);
        if (Minecraft.getInstance().screen instanceof RemoteRadialScreen radial
                && radial.session().equals(session)) radial.closeRemote();
        var screen = remoteScreen();
        if (screen != null && screen.session().equals(session)) {
            if (animateWindow) screen.animateRemoteClose();
            else screen.closeRemote();
        }
    }

    private static RemoteUiScreen remoteScreen() {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof RemoteUiScreen remote) return remote;
        if (screen instanceof BridgeVideoSourceScreen picker) return picker.remoteParent();
        return screen instanceof BridgeVoiceDeviceScreen devices ? devices.remoteParent() : null;
    }

    private void ready(UiWire.Snapshot snapshot) {
        if (snapshot.document().root().kind() == UiDocument.Kind.RADIAL
                && (!(Minecraft.getInstance().screen instanceof RemoteRadialScreen radial)
                    || !radial.session().equals(snapshot.session()))) return;
        ClientBridge.send(
                new Wire.UiReady(ClientBridge.epoch(), snapshot.session(), snapshot.revision()));
    }

    private boolean active() {
        return !blocked && ClientBridge.active();
    }
}
