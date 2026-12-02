package dev.expertbridge.client;

import dev.expertbridge.core.VisualMeshAssembly;
import dev.expertbridge.core.Wire;

import java.util.LinkedHashMap;
import java.util.SequencedMap;

/** Paces resource acknowledgements that can all become ready in one render frame. */
final class ClientResourceReadiness {
    private static final int CAPACITY = VisualMeshAssembly.MAX_ASSETS + 8;
    private static final long SEND_INTERVAL_MS = 50;
    private static final long RETRY_INTERVAL_MS = 1250;

    private record Retry(Wire.Packet packet, long due) {}

    private final SequencedMap<Object, Wire.Packet> pending = new LinkedHashMap<>();
    private final SequencedMap<Object, Retry> retries = new LinkedHashMap<>();
    private long nextSend = Long.MIN_VALUE;

    boolean enqueue(Wire.Packet packet) {
        Object key = switch (packet) {
            case Wire.AudioBankReady audio -> audio.bank().namespace();
            case Wire.VisualAssetReady visual -> visual.asset();
            default -> null;
        };
        if (key == null) return false;
        retries.remove(key);
        pending.put(key, packet);
        if (pending.size() > CAPACITY) pending.pollFirstEntry();
        return true;
    }

    Wire.Packet poll(long now) {
        if (now < nextSend) return null;
        var first = pending.pollFirstEntry();
        if (first != null) {
            var packet = first.getValue();
            retries.put(first.getKey(), new Retry(packet, now + RETRY_INTERVAL_MS));
            if (retries.size() > CAPACITY) retries.pollFirstEntry();
            nextSend = now + SEND_INTERVAL_MS;
            return packet;
        }
        var retry = retries.firstEntry();
        if (retry == null || now < retry.getValue().due()) return null;
        retries.pollFirstEntry();
        nextSend = now + SEND_INTERVAL_MS;
        return retry.getValue().packet();
    }

    void clear() {
        pending.clear();
        retries.clear();
        nextSend = Long.MIN_VALUE;
    }
}
