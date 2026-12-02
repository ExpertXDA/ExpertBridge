package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;

/** Canonical hash binds a visual definition to every referenced immutable mesh. */
public final class VisualResourceHash {
    private VisualResourceHash() {}
    public static String hash(Visuals.Asset asset, Function<ActionId, String> meshHash) {
        var bytes = new ByteArrayOutputStream();
        bytes.writeBytes(VisualWire.encode(new VisualWire.Frame(0, 0, 0, new VisualWire.Define(asset))));
        var ids = new TreeSet<String>();
        for (var part : asset.parts()) for (var model : part.models()) ids.add(model.item());
        for (var value : ids) {
            if (value.length() > 128) continue;
            String hash = meshHash.apply(new ActionId(value));
            if (hash != null) bytes.writeBytes((value + "=" + hash + "\n").getBytes(StandardCharsets.UTF_8));
        }
        return VisualMeshAssembly.sha256(bytes.toByteArray());
    }
}
