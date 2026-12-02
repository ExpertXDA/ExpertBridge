package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.PreparedResourceBundle;
import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.api.Visuals;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.zip.ZipInputStream;

/** Validates the authored definition catalog inside a prepared Bundle. */
public final class VisualCatalogArchive {
    private static final int MAX_ENTRIES = 2048;
    private static final int MAX_DEFINITIONS = 512;
    private static final int MAX_EXPANDED_BYTES = 32 * 1024 * 1024;
    private static final String MANIFEST = "manifest.tsv";

    private VisualCatalogArchive() {}

    public static List<Visuals.PreparedMeshAsset> read(String namespace, PreparedResourceBundle bundle) {
        Objects.requireNonNull(bundle, "bundle");
        var assets = new HashMap<String, byte[]>();
        var meshes = new HashMap<String, byte[]>();
        var paths = new HashSet<String>();
        byte[] manifest = null;
        int remaining = MAX_EXPANDED_BYTES;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bundle.copyArchive()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String path = entry.getName();
                if (!paths.add(path) || paths.size() > MAX_ENTRIES)
                    throw new IllegalArgumentException("Invalid mesh catalog entry count");
                if (entry.isDirectory()) continue;
                byte[] bytes = zip.readNBytes(remaining + 1);
                remaining -= bytes.length;
                if (remaining < 0) throw new IllegalArgumentException("Mesh catalog expansion budget");
                if (path.equals(MANIFEST)) manifest = bytes;
                else if (path.startsWith("asset/") && path.endsWith(".asset")) assets.put(path, bytes);
                else if (path.startsWith("mesh/") && path.endsWith(".mesh")) meshes.put(path, bytes);
            }
        } catch (IOException failure) {
            throw new IllegalArgumentException("Invalid authored mesh archive", failure);
        }
        var decoded = new HashMap<String, VisualMesh.Asset>();
        return validate(namespace, manifest, assets, (path, hash) -> decoded.computeIfAbsent(hash, key ->
                decodeMesh(meshes.get(path), key)));
    }

    public static VisualMesh.Asset decodeMesh(byte[] bytes, String hash) {
        if (bytes == null || bytes.length > VisualMesh.MAX_ENCODED_BYTES
                || !hash.equals(VisualMeshAssembly.sha256(bytes)))
            throw new IllegalArgumentException("Mesh catalog dependency hash");
        return VisualMeshCodec.decode(bytes);
    }

    @FunctionalInterface
    public interface MeshLookup {
        VisualMesh.Asset get(String path, String hash);
    }

    public static List<Visuals.PreparedMeshAsset> validate(String namespace, byte[] manifest,
            Map<String, byte[]> definitions, MeshLookup meshes) {
        if (definitions.isEmpty() && manifest == null) return List.of();
        if (manifest == null || manifest.length > 256 * 1024 || definitions.size() > MAX_DEFINITIONS)
            throw new IllegalArgumentException("Missing or oversized authored mesh manifest");
        if (namespace == null || !namespace.matches("[a-z0-9_.-]{1,64}"))
            throw new IllegalArgumentException("Invalid mesh catalog namespace");
        var assets = new HashSet<ActionId>();
        var paths = new HashSet<String>();
        var result = new ArrayList<Visuals.PreparedMeshAsset>();
        for (String line : new String(manifest, StandardCharsets.UTF_8).split("\\R")) {
            if (line.isBlank()) continue;
            String[] fields = line.split("\\t", -1);
            if (fields.length != 4 || !digest(fields[2]) || !digest(fields[3]))
                throw new IllegalArgumentException("Invalid authored mesh manifest row");
            var assetId = new ActionId(fields[0]);
            var meshId = new ActionId(fields[1]);
            if (!assets.add(assetId) || assets.size() > MAX_DEFINITIONS
                    || !assetId.value().startsWith(namespace + ":") || !meshId.value().startsWith(namespace + ":"))
                throw new IllegalArgumentException("Mesh catalog ID ownership or duplication");
            String path = "asset/" + fields[3] + ".asset";
            byte[] bytes = definitions.get(path);
            if (bytes == null || !paths.add(path))
                throw new IllegalArgumentException("Missing or duplicate authored mesh definition");
            var frame = VisualWire.decode(bytes);
            if (frame.epoch() != 0 || frame.sequence() != 0 || frame.sentMillis() != 0
                    || !(frame.operation() instanceof VisualWire.Define define) || !assetId.equals(define.asset().id()))
                throw new IllegalArgumentException("Mesh catalog definition identity");
            var mesh = meshes.get("mesh/" + fields[2] + ".mesh", fields[2]);
            if (mesh == null || !mesh.id().equals(meshId))
                throw new IllegalArgumentException("Mesh catalog dependency identity");
            boolean usesMesh = define.asset().parts().stream().flatMap(part -> part.models().stream())
                    .anyMatch(model -> model.item().equals(meshId.value()));
            if (!usesMesh || !fields[3].equals(VisualResourceHash.hash(define.asset(),
                    id -> id.equals(meshId) ? fields[2] : null)))
                throw new IllegalArgumentException("Mesh catalog definition hash");
            result.add(new Visuals.PreparedMeshAsset(define.asset(), mesh, fields[3], fields[2]));
        }
        if (paths.size() != definitions.size()) throw new IllegalArgumentException("Undeclared authored mesh definition");
        return List.copyOf(result);
    }

    private static boolean digest(String value) {
        return value.matches("[a-f0-9]{64}");
    }
}
