package dev.expertbridge.api;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipInputStream;

/** Immutable index of native 1.21.11 item and equipment models in a bounded vanilla resource pack. */
public final class NativeModelPack {
    public static final int MAX_ARCHIVE_BYTES = 16 * 1024 * 1024;
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_EXPANDED_BYTES = 64 * 1024 * 1024;

    private final ActionId id;
    private final long revision;
    private final String sha1;
    private final String sha256;
    private final Set<ActionId> itemModels;
    private final Set<ActionId> equipmentModels;

    private NativeModelPack(ActionId id, long revision, byte[] zip, Set<ActionId> items, Set<ActionId> equipment) {
        this.id = id;
        this.revision = revision;
        this.sha1 = hash("SHA-1", zip);
        this.sha256 = hash("SHA-256", zip);
        this.itemModels = Set.copyOf(items);
        this.equipmentModels = Set.copyOf(equipment);
    }

    public ActionId id() { return id; }
    public long revision() { return revision; }
    public String sha1() { return sha1; }
    public String sha256() { return sha256; }
    public Set<ActionId> itemModels() { return itemModels; }
    public Set<ActionId> equipmentModels() { return equipmentModels; }

    /** Pure bounded inspection, suitable for a worker. Pack delivery uses the server's native pack flow. */
    public static NativeModelPack inspect(ActionId id, long revision, byte[] archive) {
        Objects.requireNonNull(id);
        if (revision < 1 || archive.length == 0 || archive.length > MAX_ARCHIVE_BYTES)
            throw new IllegalArgumentException("Native model pack bounds");
        byte[] zip = archive.clone();
        var names = new HashSet<String>();
        var items = new HashSet<ActionId>();
        var equipment = new HashSet<ActionId>();
        byte[] buffer = new byte[8192];
        int expanded = 0;
        boolean metadata = false;
        try (var input = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                String name = entry.getName();
                if (name.length() > 240 || name.startsWith("/") || name.contains("\\") || name.contains(":")
                        || name.contains("..") || !names.add(name) || names.size() > MAX_ENTRIES)
                    throw new IllegalArgumentException("Invalid native model pack entry");
                int length = 0;
                for (int read; (read = input.read(buffer)) != -1;) {
                    length += read;
                    expanded += read;
                    if (expanded > MAX_EXPANDED_BYTES) throw new IllegalArgumentException("Expanded model pack limit");
                }
                if (entry.isDirectory() || length == 0) continue;
                if (name.equals("pack.mcmeta")) metadata = true;
                String[] path = name.split("/", 4);
                if (path.length != 4 || !path[0].equals("assets") || !path[3].endsWith(".json")) continue;
                String model = path[3].substring(0, path[3].length() - 5);
                if (path[2].equals("items")) items.add(new ActionId(path[1] + ":" + model));
                if (path[2].equals("equipment")) equipment.add(new ActionId(path[1] + ":" + model));
            }
        } catch (IOException error) {
            throw new IllegalArgumentException("Invalid native model pack ZIP", error);
        }
        if (!metadata || items.isEmpty() && equipment.isEmpty())
            throw new IllegalArgumentException("Native pack needs pack.mcmeta and at least one model");
        return new NativeModelPack(id, revision, zip, items, equipment);
    }

    private static String hash(String algorithm, byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
