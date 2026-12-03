package dev.expertbridge.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.minecraft.resources.Identifier;

/** Checks GUI bundle assets before the client can stage them for resource reload. */
final class GuiPackAssets {
    private static final Set<String> RESERVED_NAMESPACES = Set.of("minecraft", "realms", "expertbridge");
    private static final Set<String> TTF_PROVIDER_KEYS = Set.of("type", "file", "shift", "size", "oversample");

    private GuiPackAssets() {}

    static Map<Identifier, byte[]> prepare(String namespace, Map<String, byte[]> entries) {
        if (entries.isEmpty()) return Map.of();
        if (!namespace.matches("[a-z0-9_][a-z0-9_.-]{0,63}") || RESERVED_NAMESPACES.contains(namespace)) {
            throw new IllegalArgumentException("Reserved GUI namespace");
        }

        String prefix = "assets/" + namespace + "/";
        Map<Identifier, byte[]> assets = new LinkedHashMap<>();
        long pixels = 0;
        int fonts = 0;
        for (var entry : entries.entrySet()) {
            if (!entry.getKey().startsWith(prefix)) throw new IllegalArgumentException("Cross namespace GUI asset");

            String path = entry.getKey().substring(prefix.length());
            byte[] data = entry.getValue();
            if (path.length() > 192 || !path.matches("[a-z0-9_./-]+") || path.contains("..") || path.contains("//")) {
                throw new IllegalArgumentException("GUI asset path");
            }
            if (path.startsWith("textures/") && path.endsWith(".png")) {
                pixels += validatePng(data, 16_777_216 - pixels);
            } else if (path.startsWith("font/") && path.endsWith(".ttf")) {
                if (++fonts > 8) throw new IllegalArgumentException("TTF budget");
                validateTrueType(data);
            } else if (path.startsWith("font/") && path.endsWith(".json")) {
                if (data.length > 16_384) throw new IllegalArgumentException("Font definition budget");
            } else {
                throw new IllegalArgumentException("Unsupported GUI asset");
            }
            if (assets.size() >= 256 || assets.put(Identifier.fromNamespaceAndPath(namespace, path), data) != null) {
                throw new IllegalArgumentException("GUI entry budget");
            }
        }

        for (var entry : assets.entrySet()) {
            if (entry.getKey().getPath().endsWith(".json")) validateFont(namespace, entry.getValue(), assets);
        }
        return Map.copyOf(assets);
    }

    private static long validatePng(byte[] data, long remainingPixels) {
        if (data.length < 33 || data.length > 4 * 1024 * 1024) throw new IllegalArgumentException("PNG bytes");
        ByteBuffer header = ByteBuffer.wrap(data);
        if (header.getLong() != 0x89504e470d0a1a0aL || header.getInt() != 13 || header.getInt() != 0x49484452) {
            throw new IllegalArgumentException("PNG header");
        }
        int width = header.getInt();
        int height = header.getInt();
        long pixels = (long) width * height;
        if (width < 1 || height < 1 || width > 4096 || height > 4096 || pixels > remainingPixels) {
            throw new IllegalArgumentException("PNG pixel budget");
        }

        try {
            var image = ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(data)));
            if (image == null || image.getWidth() != width || image.getHeight() != height) {
                throw new IllegalArgumentException("PNG decode");
            }
            image.flush();
        } catch (IOException error) {
            throw new IllegalArgumentException("PNG decode", error);
        }
        return pixels;
    }

    private static void validateTrueType(byte[] data) {
        if (data.length < 12 || data.length > 2 * 1024 * 1024) throw new IllegalArgumentException("TTF budget");
        ByteBuffer header = ByteBuffer.wrap(data);
        if (header.getInt() != 0x00010000) throw new IllegalArgumentException("TrueType signature");
        int tableCount = Short.toUnsignedInt(header.getShort());
        if (tableCount < 1 || tableCount > 256 || 12 + tableCount * 16 > data.length) {
            throw new IllegalArgumentException("TrueType tables");
        }
        for (int table = 0; table < tableCount; table++) {
            int entry = 12 + table * 16;
            long offset = Integer.toUnsignedLong(header.getInt(entry + 8));
            long length = Integer.toUnsignedLong(header.getInt(entry + 12));
            if (offset + length > data.length) throw new IllegalArgumentException("TrueType table bounds");
        }
    }

    private static void validateFont(String namespace, byte[] data, Map<Identifier, byte[]> assets) {
        String json = new String(data, StandardCharsets.UTF_8);
        checkJsonDepth(json);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (!root.keySet().equals(Set.of("providers"))) throw new IllegalArgumentException("Font keys");
        JsonArray providers = root.getAsJsonArray("providers");
        if (providers.isEmpty() || providers.size() > 4) throw new IllegalArgumentException("Font providers");

        for (JsonElement value : providers) {
            JsonObject provider = value.getAsJsonObject();
            switch (provider.get("type").getAsString()) {
                case "reference" -> {
                    if (!provider.keySet().equals(Set.of("type", "id"))
                        || !provider.get("id").getAsString().equals("minecraft:default")) {
                        throw new IllegalArgumentException("Font reference");
                    }
                }
                case "ttf" -> validateTrueTypeProvider(namespace, provider, assets);
                default -> throw new IllegalArgumentException("Font provider type");
            }
        }
    }

    private static void checkJsonDepth(String json) {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (char character : json.toCharArray()) {
            if (quoted) {
                if (escaped) escaped = false;
                else if (character == '\\') escaped = true;
                else if (character == '"') quoted = false;
            } else if (character == '"') {
                quoted = true;
            } else if (character == '{' || character == '[') {
                if (++depth > 16) throw new IllegalArgumentException("Font JSON depth");
            } else if (character == '}' || character == ']') {
                depth--;
            }
        }
    }

    private static void validateTrueTypeProvider(String namespace, JsonObject provider, Map<Identifier, byte[]> assets) {
        if (!TTF_PROVIDER_KEYS.containsAll(provider.keySet())) throw new IllegalArgumentException("Font provider keys");
        Identifier file = Identifier.parse(provider.get("file").getAsString());
        if (!file.getNamespace().equals(namespace) || !file.getPath().endsWith(".ttf")
            || !assets.containsKey(Identifier.fromNamespaceAndPath(namespace, "font/" + file.getPath()))) {
            throw new IllegalArgumentException("Font file");
        }
        checkNumber(provider, "size", 18, 1, 48);
        checkNumber(provider, "oversample", 1, 1, 3);
        if (provider.has("shift")) {
            JsonArray shift = provider.getAsJsonArray("shift");
            if (shift.size() != 2) throw new IllegalArgumentException("Font shift");
            for (JsonElement value : shift) {
                double offset = value.getAsDouble();
                if (!Double.isFinite(offset) || Math.abs(offset) > 32) throw new IllegalArgumentException("Font shift");
            }
        }
    }

    private static void checkNumber(JsonObject provider, String key, double fallback, double min, double max) {
        double value = provider.has(key) ? provider.get(key).getAsDouble() : fallback;
        if (!Double.isFinite(value) || value < min || value > max) throw new IllegalArgumentException("Font " + key);
    }
}
