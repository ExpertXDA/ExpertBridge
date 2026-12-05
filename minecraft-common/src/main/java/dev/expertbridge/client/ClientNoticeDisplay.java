package dev.expertbridge.client;

import dev.expertbridge.api.ClientNotices;
import dev.expertbridge.core.ClientNoticeReplica;
import dev.expertbridge.core.ClientNoticeWire;
import dev.expertbridge.core.Wire;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Literal chat only. Binding labels are resolved locally at receipt and never invoke an action. */
final class ClientNoticeDisplay {
    private static final ClientNoticeReplica REPLICA = new ClientNoticeReplica();
    private ClientNoticeDisplay() {}
    static void reset() { REPLICA.reset(); ClientChatEntries.reset(); ClientInteractiveToasts.clear(); }
    static void announce() {
        if (!ClientBridge.active()) return;
        REPLICA.announce(ClientBridge.epoch());
        ClientBridge.send(new Wire.ClientNoticeData(ClientNoticeWire.encode(
                new ClientNoticeWire.Features(ClientBridge.epoch(), ClientNotices.VERSION))));
        ClientBridge.send(new Wire.ClientNoticeData(ClientNoticeWire.encode(
                new ClientNoticeWire.EntryFeatures(ClientBridge.epoch(), true))));
        ClientBridge.send(new Wire.ClientNoticeData(ClientNoticeWire.encode(
                new ClientNoticeWire.StyledEntries(ClientBridge.epoch()))));
    }
    static void receive(byte[] payload) {
        final ClientNoticeWire.Message message;
        try { message = ClientNoticeWire.decode(payload); }
        catch (IllegalArgumentException invalid) { return; }
        var minecraft = Minecraft.getInstance();
        if (message instanceof ClientNoticeWire.ToastFrame toast) {
            if (REPLICA.accept(toast, ClientBridge.active(), ClientBridge.epoch(), System.nanoTime() / 1_000_000L))
                ClientInteractiveToasts.offer(toast);
            return;
        }
        if (message instanceof ClientNoticeWire.ToastDismiss dismiss) {
            if (REPLICA.accept(dismiss, ClientBridge.active(), ClientBridge.epoch(), System.nanoTime() / 1_000_000L))
                ClientInteractiveToasts.remove(dismiss);
            return;
        }
        if (minecraft.player != null && message instanceof ClientNoticeWire.Entry entry) {
            if (REPLICA.accept(entry, ClientBridge.active(), ClientBridge.epoch(), System.nanoTime() / 1_000_000L))
                ClientChatEntries.receive(entry);
            return;
        }
        if (minecraft.player == null || !(message instanceof ClientNoticeWire.Show show)
                || !REPLICA.accept(show, ClientBridge.active(), ClientBridge.epoch(),
                        System.nanoTime() / 1_000_000L)) return;
        minecraft.player.displayClientMessage(Component.literal(
                ClientUiKeyLabels.resolve(show.notice().text(), show.notice().keyBindings())), false);
    }
}
