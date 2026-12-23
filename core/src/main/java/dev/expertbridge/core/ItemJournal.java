package dev.expertbridge.core;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Durable Bridge-owned item bytes and write-ahead intents. No claim of atomicity with vanilla playerdata. */
public final class ItemJournal implements AutoCloseable {
    public static final int FORMAT = 2,
            MAX_ITEM_BYTES = 1024 * 1024,
            MAX_FILE_BYTES = 64 * 1024 * 1024;

    public enum Domain {
        BRIDGE_ONLY,
        VANILLA,
        WORLD,
        EXTERNAL
    }

    public record Cell(String storage, String slot) {
        public Cell {
            if (storage == null
                    || !storage.matches("[a-z0-9_.:/-]{1,160}")
                    || slot == null
                    || !slot.matches("[a-zA-Z0-9_.-]{1,96}"))
                throw new IllegalArgumentException("Invalid persistent slot key");
        }
    }

    public record Change(Cell cell, byte[] before, byte[] after) {
        public Change {
            Objects.requireNonNull(cell);
            before = copy(before);
            after = copy(after);
        }

        @Override
        public byte[] before() {
            return before.clone();
        }

        @Override
        public byte[] after() {
            return after.clone();
        }
    }

    public record Intent(
            UUID operation, Domain domain, List<Change> changes, byte[] participantEvidence) {
        public Intent {
            Objects.requireNonNull(operation);
            Objects.requireNonNull(domain);
            changes = List.copyOf(changes);
            participantEvidence = copy(participantEvidence);
            if (changes.isEmpty()
                    || changes.size() > 512
                    || changes.stream().map(Change::cell).distinct().count() != changes.size())
                throw new IllegalArgumentException("Invalid item changes");
        }

        @Override
        public byte[] participantEvidence() {
            return participantEvidence.clone();
        }
    }

    public enum Outcome {
        PREPARED,
        COMMITTED,
        ABORTED,
        ALREADY_COMMITTED,
        ALREADY_ABORTED,
        ALREADY_PREPARED,
        CONFLICT,
        LOCKED,
        UNKNOWN_OPERATION
    }

    public static final int MAX_QUEUED_OPERATIONS = 64;
    public static final long MAX_RETAINED_WORK_BYTES = 16L * 1024 * 1024;
    private final Path file;
    private final java.util.concurrent.atomic.AtomicLong retainedWork =
            new java.util.concurrent.atomic.AtomicLong();
    private final ThreadPoolExecutor io =
            new ThreadPoolExecutor(
                    1,
                    1,
                    0L,
                    TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(MAX_QUEUED_OPERATIONS),
                    r -> {
                        var t = new Thread(r, "ExpertBridge item journal");
                        t.setDaemon(true);
                        return t;
                    },
                    new ThreadPoolExecutor.AbortPolicy()) {
                @Override
                protected void terminated() {
                    try {
                        try {
                            if (lock != null) lock.release();
                        } finally {
                            if (lockChannel != null) lockChannel.close();
                        }
                    } catch (IOException error) {
                        failed = true;
                    } finally {
                        super.terminated();
                    }
                }
            };
    private final Map<Cell, byte[]> cells = new HashMap<>();
    private final Map<UUID, Intent> pending = new LinkedHashMap<>();
    private final Set<UUID> committed = new LinkedHashSet<>(), aborted = new LinkedHashSet<>();
    private FileChannel lockChannel;
    private java.nio.channels.FileLock lock;
    private volatile boolean closed;
    private boolean failed;

    private ItemJournal(Path directory) throws IOException {
        Files.createDirectories(directory);
        file = directory.resolve("items.ebj");
        try {
            lockChannel =
                    FileChannel.open(
                            directory.resolve("items.lock"),
                            StandardOpenOption.CREATE,
                            StandardOpenOption.WRITE);
            try {
                lock = lockChannel.tryLock();
            } catch (java.nio.channels.OverlappingFileLockException e) {
                throw new IOException("Item journal already open", e);
            }
            if (lock == null) throw new IOException("Item journal already open");
            load();
            boolean recovered = false;
            for (var intent : List.copyOf(pending.values()))
                if (intent.domain() == Domain.BRIDGE_ONLY) {
                    pending.remove(intent.operation());
                    aborted.add(intent.operation());
                    recovered = true;
                }
            if (recovered) persist();
            io.prestartCoreThread();
        } catch (IOException | RuntimeException e) {
            try {
                try {
                    if (lock != null) lock.release();
                } finally {
                    if (lockChannel != null) lockChannel.close();
                }
            } catch (IOException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    public static CompletableFuture<ItemJournal> open(Path directory) {
        return CompletableFuture.supplyAsync(
                () -> {
                    try {
                        return new ItemJournal(directory);
                    } catch (IOException e) {
                        throw new CompletionException(e);
                    }
                });
    }

    private static byte[] copy(byte[] bytes) {
        Objects.requireNonNull(bytes);
        if (bytes.length > MAX_ITEM_BYTES)
            throw new IllegalArgumentException("Item or evidence size limit");
        return bytes.clone();
    }

    public int queuedOperations() {
        return io.getQueue().size();
    }

    public long retainedWorkBytes() {
        return retainedWork.get();
    }

    private boolean reserve(long bytes) {
        if (bytes < 0 || bytes > MAX_RETAINED_WORK_BYTES) return false;
        for (; ; ) {
            long current = retainedWork.get();
            if (current > MAX_RETAINED_WORK_BYTES - bytes) return false;
            if (retainedWork.compareAndSet(current, current + bytes)) return true;
        }
    }

    private static long retained(Intent intent) {
        if (intent == null) return 0;
        long bytes = 256L + intent.participantEvidence.length;
        for (var change : intent.changes)
            bytes += 512L + change.before.length + change.after.length;
        return bytes;
    }

    private <T> CompletableFuture<T> task(Callable<T> work) {
        return task(work, 0);
    }

    private <T> CompletableFuture<T> task(Callable<T> work, long bytes) {
        var result = new CompletableFuture<T>();
        if (closed) {
            result.completeExceptionally(new IllegalStateException("Item journal closed"));
            return result;
        }
        if (!reserve(bytes)) {
            result.completeExceptionally(
                    new RejectedExecutionException("Item journal retained-work budget full"));
            return result;
        }
        try {
            io.execute(
                    () -> {
                        T value = null;
                        Throwable failure = null;
                        try {
                            if (failed)
                                throw new IOException(
                                        "Item journal requires reopen after I/O failure");
                            value = work.call();
                        } catch (Throwable error) {
                            if (error instanceof IOException || error instanceof Error)
                                failed = true;
                            failure = error;
                        } finally {
                            retainedWork.addAndGet(-bytes);
                        }
                        if (failure != null) {
                            result.completeExceptionally(failure);
                            if (failure instanceof Error fatal) throw fatal;
                        } else result.complete(value);
                    });
        } catch (RejectedExecutionException rejected) {
            retainedWork.addAndGet(-bytes);
            result.completeExceptionally(rejected);
        }
        return result;
    }

    public CompletableFuture<byte[]> read(Cell cell) {
        return task(() -> cells.getOrDefault(cell, new byte[0]).clone());
    }

    public CompletableFuture<Map<Cell, byte[]>> readCells(List<Cell> keys) {
        return readCells(keys, false);
    }

    /** Shared player-facing views must not offer a cell while an external payment is undecided. */
    public CompletableFuture<Map<Cell, byte[]>> readUnreservedCells(List<Cell> keys) {
        return readCells(keys, true);
    }

    public static final class ReservedCell extends IllegalStateException {
        private ReservedCell(Cell cell) { super("Pending item operation for " + cell); }
    }

    private CompletableFuture<Map<Cell, byte[]>> readCells(List<Cell> keys, boolean unreserved) {
        var requested = List.copyOf(keys);
        if (requested.size() > 256) throw new IllegalArgumentException("Too many requested item cells");
        return task(() -> {
            if (unreserved && !pending.isEmpty()) {
                var lookup = new HashSet<>(requested);
                for (var operation : pending.values())
                    for (var change : operation.changes())
                        if (lookup.contains(change.cell())) throw new ReservedCell(change.cell());
            }
            var snapshot = new LinkedHashMap<Cell, byte[]>();
            long size = 0L;
            for (var key : new LinkedHashSet<>(requested)) {
                var value = cells.get(key);
                size += value == null ? 0 : value.length;
                if (size > MAX_RETAINED_WORK_BYTES / 2)
                    throw new IllegalArgumentException("Item snapshot byte limit");
                snapshot.put(key, value == null ? new byte[0] : value.clone());
            }
            return Collections.unmodifiableMap(snapshot);
        }, 256L + requested.size() * 192L);
    }

    public CompletableFuture<List<Intent>> recovery() {
        return task(() -> List.copyOf(pending.values()));
    }

    public CompletableFuture<Outcome> prepare(Intent intent) {
        return task(
                () -> {
                    var refusal = checkBefore(intent);
                    if (refusal != null) return refusal;
                    pending.put(intent.operation(), intent);
                    persist();
                    return Outcome.PREPARED;
                },
                retained(intent));
    }

    /**
     * Compare and apply an operation entirely in this file, with one durable replacement.
     * There is no external mutation to coordinate before committing these cells.
     */
    public CompletableFuture<Outcome> commitInternal(Intent intent) {
        if (intent.domain() != Domain.BRIDGE_ONLY)
            throw new IllegalArgumentException("Single-file commit requires Bridge-owned cells");
        return task(() -> {
            var refusal = checkBefore(intent);
            if (refusal != null) return refusal;
            return finish(intent, true);
        }, retained(intent));
    }

    private Outcome checkBefore(Intent intent) {
        if (committed.contains(intent.operation())) return Outcome.ALREADY_COMMITTED;
        if (aborted.contains(intent.operation())) return Outcome.ALREADY_ABORTED;
        var prior = pending.get(intent.operation());
        if (prior != null) return same(prior, intent) ? Outcome.ALREADY_PREPARED : Outcome.CONFLICT;
        if (pending.size() >= 4096 || committed.size() + aborted.size() >= 1000000)
            throw new IllegalStateException("Journal entry budget full");
        var locked = new HashSet<Cell>();
        for (var op : pending.values()) for (var c : op.changes()) locked.add(c.cell());
        for (var c : intent.changes()) {
            if (locked.contains(c.cell())) return Outcome.LOCKED;
            if (!Arrays.equals(c.before(), cells.getOrDefault(c.cell(), new byte[0]))) return Outcome.CONFLICT;
        }
        return null;
    }

    /** Only operations wholly inside Bridge storage may use automatic commit. */
    public CompletableFuture<Outcome> commit(UUID operation) {
        return task(
                () -> {
                    if (committed.contains(operation)) return Outcome.ALREADY_COMMITTED;
                    if (aborted.contains(operation)) return Outcome.ALREADY_ABORTED;
                    var intent = pending.get(operation);
                    if (intent == null) return Outcome.UNKNOWN_OPERATION;
                    if (intent.domain() != Domain.BRIDGE_ONLY)
                        throw new IllegalStateException(
                                "External participant requires verified recovery; automatic commit forbidden");
                    return finish(intent, true);
                });
    }

    /**
     * Finalize a VANILLA checkpoint after the platform proves the participant persisted the
     * operation, or proves it never applied. The original evidence must match the reservation.
     * Ambiguous outcomes remain pending. Manual resolutions still use the audited resolve method.
     */
    public CompletableFuture<Outcome> finishVanillaCheckpoint(UUID operation, boolean applied, byte[] evidence) {
        byte[] expected = copy(evidence);
        if (expected.length == 0) throw new IllegalArgumentException("Missing player checkpoint evidence");
        return task(() -> {
            var intent = pending.get(operation);
            if (intent == null) {
                if (committed.contains(operation)) return applied ? Outcome.ALREADY_COMMITTED : Outcome.CONFLICT;
                if (aborted.contains(operation)) return applied ? Outcome.CONFLICT : Outcome.ALREADY_ABORTED;
                return Outcome.UNKNOWN_OPERATION;
            }
            if (intent.domain() != Domain.VANILLA || !Arrays.equals(expected, intent.participantEvidence))
                return Outcome.CONFLICT;
            return finish(intent, applied);
        }, 256L + expected.length);
    }

    /** Recovery decision is explicit, evidenced and durable; callers must implement administrative authorization. */
    public CompletableFuture<Outcome> resolve(UUID operation, boolean apply, byte[] proof) {
        byte[] evidence = copy(proof);
        return task(
                () -> {
                    if (evidence.length == 0)
                        throw new IllegalArgumentException("Recovery evidence required");
                    if (committed.contains(operation)) return Outcome.ALREADY_COMMITTED;
                    if (aborted.contains(operation)) return Outcome.ALREADY_ABORTED;
                    var intent = pending.get(operation);
                    if (intent == null) return Outcome.UNKNOWN_OPERATION;
                    // Keep original and decision in an independent, forced audit record before
                    // releasing any reservation.
                    Path audit = file.resolveSibling("recovery-" + operation + ".ebj");
                    var bytes = new ByteArrayOutputStream();
                    var out = new DataOutputStream(bytes);
                    out.writeBoolean(apply);
                    intent(out, intent);
                    blob(out, evidence);
                    byte[] record = bytes.toByteArray();
                    if (Files.exists(audit)) {
                        if (!Arrays.equals(record, Files.readAllBytes(audit)))
                            throw new IOException(
                                    "Recovery decision conflict; original evidence preserved");
                    } else
                        try (var channel =
                                FileChannel.open(
                                        audit,
                                        StandardOpenOption.CREATE_NEW,
                                        StandardOpenOption.WRITE)) {
                            var buffer = java.nio.ByteBuffer.wrap(record);
                            while (buffer.hasRemaining()) channel.write(buffer);
                            channel.force(true);
                        }
                    return finish(intent, apply);
                },
                256L + evidence.length);
    }

    /** Abort only before external mutation. External operations remain quarantined until resolve(). */
    public CompletableFuture<Outcome> abort(UUID operation) {
        return task(
                () -> {
                    var intent = pending.get(operation);
                    if (intent == null)
                        return committed.contains(operation)
                                ? Outcome.ALREADY_COMMITTED
                                : aborted.contains(operation)
                                        ? Outcome.ALREADY_ABORTED
                                        : Outcome.UNKNOWN_OPERATION;
                    if (intent.domain() != Domain.BRIDGE_ONLY)
                        throw new IllegalStateException(
                                "External outcome must be resolved explicitly");
                    return finish(intent, false);
                });
    }

    private Outcome finish(Intent intent, boolean apply) throws IOException {
        if (apply)
            for (var c : intent.changes()) {
                if (c.after().length == 0) cells.remove(c.cell());
                else cells.put(c.cell(), c.after());
            }
        pending.remove(intent.operation());
        if (apply) committed.add(intent.operation());
        else aborted.add(intent.operation());
        persist();
        return apply ? Outcome.COMMITTED : Outcome.ABORTED;
    }

    private static boolean same(Intent a, Intent b) {
        if (a.domain() != b.domain()
                || !Arrays.equals(a.participantEvidence(), b.participantEvidence())
                || a.changes().size() != b.changes().size()) return false;
        for (int i = 0; i < a.changes().size(); i++) {
            var x = a.changes().get(i);
            var y = b.changes().get(i);
            if (!x.cell().equals(y.cell())
                    || !Arrays.equals(x.before(), y.before())
                    || !Arrays.equals(x.after(), y.after())) return false;
        }
        return true;
    }

    private void persist() throws IOException {
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeInt(0x4542494a);
        out.writeInt(FORMAT);
        out.writeInt(cells.size());
        for (var e : cells.entrySet()) {
            cell(out, e.getKey());
            blob(out, e.getValue());
            if (bytes.size() > MAX_FILE_BYTES)
                throw new IOException("Item storage budget exceeded");
        }
        out.writeInt(pending.size());
        for (var intent : pending.values()) {
            intent(out, intent);
            if (bytes.size() > MAX_FILE_BYTES)
                throw new IOException("Item storage budget exceeded");
        }
        out.writeInt(committed.size());
        for (var id : committed) uuid(out, id);
        out.writeInt(aborted.size());
        for (var id : aborted) uuid(out, id);
        out.flush();
        bytes.writeBytes(digest(bytes.toByteArray()));
        if (bytes.size() > MAX_FILE_BYTES) throw new IOException("Item storage budget exceeded");
        Path temp = file.resolveSibling("items.ebj.tmp");
        try (var channel =
                FileChannel.open(
                        temp,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE)) {
            var buffer = java.nio.ByteBuffer.wrap(bytes.toByteArray());
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static byte[] digest(byte[] bytes) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void load() throws IOException {
        if (!Files.exists(file)) return;
        if (Files.size(file) > MAX_FILE_BYTES) throw new IOException("Item journal too large");
        byte[] encoded = Files.readAllBytes(file);
        if (encoded.length < 40
                || !java.security.MessageDigest.isEqual(
                        digest(Arrays.copyOf(encoded, encoded.length - 32)),
                        Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length)))
            throw new IOException("Item journal checksum mismatch; original preserved");
        try (var in =
                new DataInputStream(new ByteArrayInputStream(encoded, 0, encoded.length - 32))) {
            if (in.readInt() != 0x4542494a || in.readInt() != FORMAT)
                throw new IOException("Unsupported item journal format; original preserved");
            int n = count(in, 262144);
            for (int i = 0; i < n; i++)
                if (cells.put(cell(in), blob(in)) != null) throw new IOException("Duplicate cell");
            n = count(in, 4096);
            for (int i = 0; i < n; i++) {
                var intent = intent(in);
                if (pending.put(intent.operation(), intent) != null)
                    throw new IOException("Duplicate intent");
            }
            n = count(in, 1000000);
            for (int i = 0; i < n; i++)
                if (!committed.add(uuid(in))) throw new IOException("Duplicate commit");
            n = count(in, 1000000);
            for (int i = 0; i < n; i++)
                if (!aborted.add(uuid(in))) throw new IOException("Duplicate abort");
            if (in.read() != -1) throw new IOException("Trailing item journal data");
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid item journal; original preserved", e);
        }
    }

    private static int count(DataInputStream in, int max) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > max) throw new IOException("Journal count limit");
        return n;
    }

    private static void blob(DataOutputStream out, byte[] b) throws IOException {
        out.writeInt(b.length);
        out.write(b);
    }

    private static byte[] blob(DataInputStream in) throws IOException {
        int n = count(in, MAX_ITEM_BYTES);
        byte[] b = in.readNBytes(n);
        if (b.length != n) throw new EOFException();
        return b;
    }

    private static void cell(DataOutputStream out, Cell c) throws IOException {
        out.writeUTF(c.storage());
        out.writeUTF(c.slot());
    }

    private static Cell cell(DataInputStream in) throws IOException {
        return new Cell(in.readUTF(), in.readUTF());
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static void intent(DataOutputStream out, Intent i) throws IOException {
        uuid(out, i.operation());
        out.writeByte(i.domain().ordinal());
        out.writeInt(i.changes().size());
        for (var c : i.changes()) {
            cell(out, c.cell());
            blob(out, c.before());
            blob(out, c.after());
        }
        blob(out, i.participantEvidence());
    }

    private static Intent intent(DataInputStream in) throws IOException {
        UUID id = uuid(in);
        int d = in.readUnsignedByte();
        if (d >= Domain.values().length) throw new IOException("Unknown item domain");
        int n = count(in, 512);
        var changes = new ArrayList<Change>(n);
        for (int j = 0; j < n; j++) changes.add(new Change(cell(in), blob(in), blob(in)));
        return new Intent(id, Domain.values()[d], changes, blob(in));
    }

    public synchronized void close() {
        if (closed) return;
        closed = true;
        io.shutdown();
    }

    public boolean awaitClose(long timeout, TimeUnit unit) throws InterruptedException {
        return io.awaitTermination(timeout, unit);
    }
}
