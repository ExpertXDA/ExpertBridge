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
    static void reset() { REPLICA.reset(); }
    static void announce() {
        if (!ClientBridge.active()) return;
        REPLICA.announce(ClientBridge.epoch());
        ClientBridge.send(new Wire.ClientNoticeData(ClientNoticeWire.encode(
                new ClientNoticeWire.Features(ClientBridge.epoch(), ClientNotices.VERSION))));
    }
    static void receive(byte[] payload) {
        final ClientNoticeWire.Message message;
        try { message = ClientNoticeWire.decode(payload); }
        catch (IllegalArgumentException invalid) { return; }
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !(message instanceof ClientNoticeWire.Show show)
                || !REPLICA.accept(show, ClientBridge.active(), ClientBridge.epoch(),
                        System.nanoTime() / 1_000_000L)) return;
        minecraft.player.displayClientMessage(Component.literal(
                ClientUiKeyLabels.resolve(show.notice().text(), show.notice().keyBindings())), false);
    }
}
