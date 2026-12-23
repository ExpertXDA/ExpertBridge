package dev.expertbridge.client;

import dev.expertbridge.core.VisualMeshAssembly;
import dev.expertbridge.core.Wire;

import java.util.ArrayList;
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

    Wire.Packet poll(long now, boolean batchSupported) {
        if (now < nextSend) return null;
        var packet = take(now);
        if (packet == null) return null;
        nextSend = now + SEND_INTERVAL_MS;
        if (!batchSupported || !(packet instanceof Wire.VisualAssetReady first)
                || !nextVisual(now, first.epoch())) return packet;

        var entries = new ArrayList<Wire.VisualAssetReady>(Wire.VisualReadyBatch.MAX_ENTRIES);
        entries.add(first);
        do {
            entries.add((Wire.VisualAssetReady) take(now));
        } while (entries.size() < Wire.VisualReadyBatch.MAX_ENTRIES && nextVisual(now, first.epoch()));
        return new Wire.VisualReadyBatch(first.epoch(), entries);
    }

    private boolean nextVisual(long now, long epoch) {
        var first = pending.firstEntry();
        if (first != null) return first.getValue() instanceof Wire.VisualAssetReady ready && ready.epoch() == epoch;
        var retry = retries.firstEntry();
        return retry != null && now >= retry.getValue().due()
                && retry.getValue().packet() instanceof Wire.VisualAssetReady ready && ready.epoch() == epoch;
    }

    private Wire.Packet take(long now) {
        var first = pending.pollFirstEntry();
        if (first != null) {
            var packet = first.getValue();
            retries.put(first.getKey(), new Retry(packet, now + RETRY_INTERVAL_MS));
            if (retries.size() > CAPACITY) retries.pollFirstEntry();
            return packet;
        }
        var retry = retries.firstEntry();
        if (retry == null || now < retry.getValue().due()) return null;
        retries.pollFirstEntry();
        return retry.getValue().packet();
    }

    void clear() {
        pending.clear();
        retries.clear();
        nextSend = Long.MIN_VALUE;
    }
}
