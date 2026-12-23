package dev.expertbridge.paper;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/** Reads the real Paper 1.21.11 playerdata checkpoint rather than trusting saveData's return value. */
final class PaperSharedPlayerData {
    private static final int MAGIC = 0x45425331;
    private static final long BOOT = ManagementFactory.getRuntimeMXBean().getStartTime();
    private static final UUID ZERO = new UUID(0, 0);
    private static final long MAX_NBT = 64L * 1024 * 1024;
    private static final int SAVE_CHECKS = 21;

    private final Path directory;
    private final NamespacedKey key;
    private final Method readCompressed;
    private final Method limits;
    private final Method compound;
    private final Method contains;
    private final Method intArray;
    private final Method string;
    private final java.lang.reflect.Field savingDisabled;
    private final Method readOnly;

    PaperSharedPlayerData(BridgePlugin plugin) throws ReflectiveOperationException {
        key = new NamespacedKey(plugin, "shared_item_checkpoint");
        var server = Bukkit.getServer();
        var players = server.getClass().getMethod("getHandle").invoke(server);
        var storage = players.getClass().getField("playerIo").get(players);
        directory = ((File) storage.getClass().getMethod("getPlayerDir").invoke(storage)).toPath();
        var nbt = Class.forName("net.minecraft.nbt.NbtIo");
        var counter = Class.forName("net.minecraft.nbt.NbtAccounter");
        var tag = Class.forName("net.minecraft.nbt.CompoundTag");
        readCompressed = nbt.getMethod("readCompressed", Path.class, counter);
        limits = counter.getMethod("create", long.class);
        compound = tag.getMethod("getCompound", String.class);
        contains = tag.getMethod("contains", String.class);
        intArray = tag.getMethod("getIntArray", String.class);
        string = tag.getMethod("getString", String.class);
        savingDisabled = Class.forName("org.spigotmc.SpigotConfig").getField("disablePlayerDataSaving");
        Method leafReadOnly;
        try {
            leafReadOnly = Class.forName("org.dreeam.leaf.config.modules.misc.RegionFormatConfig")
                    .getMethod("isReadOnlyMode");
        } catch (ClassNotFoundException paper) {
            leafReadOnly = null;
        }
        readOnly = leafReadOnly;
    }

    boolean canSave() {
        try {
            return !savingDisabled.getBoolean(null) && (readOnly == null || !Boolean.TRUE.equals(readOnly.invoke(null)));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not inspect native player saving", e);
        }
    }

    UUID liveMarker(Player player) {
        var pdc = player.getPersistentDataContainer();
        var value = pdc.get(key, PersistentDataType.STRING);
        return value == null ? ZERO : UUID.fromString(value);
    }

    void writeMarker(Player player, String value) {
        player.getPersistentDataContainer().set(key, PersistentDataType.STRING, value);
    }

    void restoreMarker(Player player, Checkpoint checkpoint) {
        if (checkpoint.before().equals(ZERO)) player.getPersistentDataContainer().remove(key);
        else writeMarker(player, checkpoint.before().toString());
    }

    Checkpoint capture(Player player) {
        return new Checkpoint(player.getUniqueId(), liveMarker(player), BOOT);
    }

    CompletableFuture<Verdict> inspect(Checkpoint checkpoint, UUID operation) {
        return CompletableFuture.supplyAsync(() -> inspectFile(checkpoint, operation));
    }

    CompletableFuture<Boolean> awaitApplied(Checkpoint checkpoint, UUID operation) {
        return awaitApplied(checkpoint, operation, SAVE_CHECKS);
    }

    private CompletableFuture<Boolean> awaitApplied(Checkpoint checkpoint, UUID operation, int attempts) {
        // Leaf can publish the .dat after saveData returns. Recheck without parking a worker.
        return CompletableFuture.supplyAsync(() -> inspectFile(checkpoint, operation),
                        CompletableFuture.delayedExecutor(attempts == SAVE_CHECKS ? 0 : 250, TimeUnit.MILLISECONDS))
                .thenCompose(verdict -> verdict == Verdict.AFTER || attempts == 1
                        ? CompletableFuture.completedFuture(verdict == Verdict.AFTER)
                        : awaitApplied(checkpoint, operation, attempts - 1));
    }

    private Verdict inspectFile(Checkpoint checkpoint, UUID operation) {
        var path = directory.resolve(checkpoint.player() + ".dat");
        try {
            if (Files.size(path) > MAX_NBT) return Verdict.UNCERTAIN;
            var root = readCompressed.invoke(null, path, limits.invoke(null, MAX_NBT));
            var ids = optional(intArray, root, "UUID");
            if (ids.isEmpty() || !(ids.get() instanceof int[] ints) || ints.length != 4
                    || !checkpoint.player().equals(new UUID(join(ints[0], ints[1]), join(ints[2], ints[3]))))
                return Verdict.UNCERTAIN;
            var values = optional(compound, root, "BukkitValues");
            if (values.isEmpty() && Boolean.TRUE.equals(contains.invoke(root, "BukkitValues")))
                return Verdict.UNCERTAIN;
            UUID observed = ZERO;
            if (values.isPresent()) {
                var pdc = values.get();
                var marker = optional(string, pdc, key.toString());
                if (marker.isPresent()) observed = UUID.fromString((String) marker.get());
                else if (Boolean.TRUE.equals(contains.invoke(pdc, key.toString()))) return Verdict.UNCERTAIN;
            }
            if (observed.equals(operation)) return Verdict.AFTER;
            return observed.equals(checkpoint.before()) ? Verdict.BEFORE : Verdict.UNCERTAIN;
        } catch (NoSuchFileException missing) {
            return checkpoint.before().equals(ZERO) && Files.notExists(directory.resolve(checkpoint.player() + ".dat_old"))
                    ? Verdict.BEFORE : Verdict.UNCERTAIN;
        } catch (InvocationTargetException failed) {
            // A file can move between the size check and NbtIo's open. Its replacement may arrive later.
            return Verdict.UNCERTAIN;
        } catch (IOException | ReflectiveOperationException | IllegalArgumentException failed) {
            return Verdict.UNCERTAIN;
        }
    }

    private static Optional<?> optional(Method method, Object receiver, String key) throws ReflectiveOperationException {
        return (Optional<?>) method.invoke(receiver, key);
    }

    private static long join(int high, int low) {
        return ((long) high << 32) | Integer.toUnsignedLong(low);
    }

    enum Verdict { BEFORE, AFTER, UNCERTAIN }

    record Checkpoint(UUID player, UUID before, long boot) {
        private static final int SIZE = Integer.BYTES + 5 * Long.BYTES;

        boolean previousProcess() { return boot != BOOT; }

        byte[] encode() {
            return ByteBuffer.allocate(SIZE).putInt(MAGIC).putLong(boot)
                    .putLong(player.getMostSignificantBits()).putLong(player.getLeastSignificantBits())
                    .putLong(before.getMostSignificantBits()).putLong(before.getLeastSignificantBits()).array();
        }

        static Optional<Checkpoint> decode(byte[] bytes) {
            if (bytes.length != SIZE) return Optional.empty();
            var data = ByteBuffer.wrap(bytes);
            if (data.getInt() != MAGIC) return Optional.empty();
            long boot = data.getLong();
            return Optional.of(new Checkpoint(new UUID(data.getLong(), data.getLong()),
                    new UUID(data.getLong(), data.getLong()), boot));
        }
    }
}
