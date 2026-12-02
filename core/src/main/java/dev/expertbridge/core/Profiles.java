package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/** Immutable-copy mutations; atomic replace with forced temporary file. Schema 1 is never overwritten on unsupported schema. */
public final class Profiles {
    private final Path path;
    // A published snapshot is never mutated. Disk writers serialize without blocking readers.
    private volatile Properties values = new Properties();
    private final Object writeLock = new Object();

    public Profiles(Path path) throws IOException {
        this.path = path;
        if (Files.exists(path)) {
            try (var in = Files.newInputStream(path)) {
                values.load(in);
            }
            String schema = values.getProperty("schema", "0");
            if (!Set.of("0", "1").contains(schema))
                throw new IOException("Unsupported ExpertBridge profile schema: " + schema);
        }
        values.setProperty("schema", "1");
    }

    public synchronized long timing(String name, long fallback) {
        try {
            long n = Long.parseLong(values.getProperty("input." + name, Long.toString(fallback)));
            return n >= 1 && n <= 5000 ? n : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String key(String... parts) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                        String.join("\0", parts).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public synchronized boolean trusted(String origin, String network) {
        return "true".equals(values.getProperty("trust." + key(origin, network)));
    }

    public void trust(String origin, String network, boolean allowed) throws IOException {
        change("trust." + key(origin, network), Boolean.toString(allowed));
    }

    private String slot(String origin, String network, String server, ActionDefinition a) {
        return key(
                origin,
                network,
                a.scope() == Scope.NETWORK ? "network" : "backend:" + server,
                a.id().value());
    }

    public synchronized List<Integer> binding(
            String origin, String network, String server, ActionDefinition a) {
        String s = values.getProperty("bind." + slot(origin, network, server, a));
        if (s == null) return a.recommendedKeys();
        if (s.isEmpty()) return List.of();
        try {
            var keys = Arrays.stream(s.split(",")).map(Integer::parseInt).toList();
            return keys.size() <= 4 && keys.stream().allMatch(ActionDefinition::validKey)
                    ? keys
                    : a.recommendedKeys();
        } catch (RuntimeException e) {
            return a.recommendedKeys();
        }
    }

    public void bind(
            String origin, String network, String server, ActionDefinition a, List<Integer> keys)
            throws IOException {
        if (keys.size() > 4
                || keys.stream().distinct().count() != keys.size()
                || !keys.stream().allMatch(ActionDefinition::validKey))
            throw new IllegalArgumentException("Invalid binding");
        change(
                "bind." + slot(origin, network, server, a),
                String.join(",", keys.stream().map(Object::toString).toList()));
    }

    public synchronized boolean hidden(
            String origin, String network, String server, ActionDefinition a) {
        return Boolean.parseBoolean(
                values.getProperty("hide." + slot(origin, network, server, a), "false"));
    }

    public void hide(String o, String n, String s, ActionDefinition a, boolean hidden)
            throws IOException {
        change("hide." + slot(o, n, s, a), Boolean.toString(hidden));
    }

    public void reset(String o, String n, String s, ActionDefinition a) throws IOException {
        change("bind." + slot(o, n, s, a), null);
    }

    private void change(String key, String value) throws IOException {
        synchronized (writeLock) {
            var next = new Properties();
            next.putAll(values);
            if (value == null) next.remove(key);
            else next.setProperty(key, value);
            Path parent = path.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            Path temp = Files.createTempFile(parent, "expertbridge-", ".tmp");
            try {
                try (var out = Files.newOutputStream(temp)) {
                    next.store(
                            out, "ExpertBridge local profiles; no entered text or account credentials");
                }
                try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                    channel.force(true);
                }
                Files.move(
                        temp,
                        path,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                values = next;
            } finally {
                Files.deleteIfExists(temp);
        }
        }
    }
}
