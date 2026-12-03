package dev.expertbridge.core;

import dev.expertbridge.api.Physics;
import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.api.ResourceProfiles;
import java.util.*;
import java.util.function.LongSupplier;

/** Owner-thread simulation. The authenticated client can acknowledge module readiness only. */
final class ServerPhysics implements Physics {
    static final long STEP_NANOS = 2_000_000L;
    private static final long CONTEXT_BUDGET = 96L * 1024 * 1024;
    private static final long GUEST_DEADLINE_NANOS = 25_000_000L;
    private static final long ARTIFACT_BUDGET = 16L * 1024 * 1024;
    private static final int MAX_OWNER_MODULES = 16, MAX_MODULES = 128;
    private static final int MAX_VIEW_OBJECTS = 96, MAX_INCOMING_PER_TICK = 16;
    private static final int BURST_BYTES = 64 * 1024, REFILL_BYTES = 512 * 1024 / 20;
    private static final int MAX_CONSECUTIVE_OVERRUNS = 4;
    private static final long CHECKPOINT_QUEUE_TARGET_MS = 100, CHECKPOINT_ADMISSION_AGE_MS = 400;
    private static final long FULL_INTERVAL_TICKS = 40;

    @FunctionalInterface
    interface Sender {
        boolean send(UUID viewer, PhysicsWire.Message packet, boolean control, Runnable dispatched, Runnable failed);
    }

    private final class Registration implements Owner {
        final String namespace;
        final Set<RegisteredKernel> kernels = Collections.newSetFromMap(new IdentityHashMap<>());
        boolean closed;

        Registration(String namespace) { this.namespace = namespace; }

        @Override public Kernel register(byte[] wasm) {
            check();
            if (kernels.size() >= MAX_OWNER_MODULES || modules >= MAX_MODULES || artifactBytes + wasm.length > ARTIFACT_BUDGET) {
                throw new IllegalStateException("Physics module admission budget");
            }
            var compiled = new PhysicsInterpreter(wasm, new PhysicsInterpreter.Budget(PhysicsInterpreter.MAX_TICK_WORK, 500_000_000L));
            if (contextBytes + compiled.contextBytes() > CONTEXT_BUDGET) throw new IllegalStateException("Physics context memory budget");
            var kernel = new RegisteredKernel(wasm.clone(), compiled);
            kernels.add(kernel);
            modules++;
            contextBytes += compiled.contextBytes();
            artifactBytes += wasm.length;
            return kernel;
        }

        @Override public boolean start(Kernel code, ObjectSpec object, Authority authority) {
            check();
            if (!(code instanceof RegisteredKernel kernel) || !kernels.contains(kernel)) throw new IllegalArgumentException("Foreign physics module");
            Objects.requireNonNull(authority);
            if (objects.size() >= PhysicsWire.MAX_OBJECTS || objects.containsKey(object.id())) return false;
            long previous = generations.getOrDefault(object.id(), 0L);
            if (previous >= object.generation()) return false;
            var live = new Live(this, kernel, object, authority);
            objects.put(object.id(), live);
            schedule.addLast(object.id());
            generations.put(object.id(), object.generation());
            if (generations.size() > 8192) generations.remove(generations.keySet().iterator().next());
            return true;
        }

        @Override public boolean prepare(Kernel code, UUID viewer) {
            check();
            if (!(code instanceof RegisteredKernel kernel) || !kernels.contains(kernel)) throw new IllegalArgumentException("Foreign physics module");
            Peer peer = peers.get(viewer);
            if (peer == null || peer.refused.contains(kernel.sha256())) return false;
            if (peer.ready.contains(kernel.sha256())) return true;
            if (peer.transfer == null) peer.transfer = new Transfer(kernel, time.getAsLong());
            return false;
        }

        @Override public PhysicsAbi.Output evaluate(Kernel code, PhysicsAbi.Input input, Scene scene) {
            check();
            if (!(code instanceof RegisteredKernel kernel) || !kernels.contains(kernel)) throw new IllegalArgumentException("Foreign physics module");
            if (externalNanos <= 0 || externalWork <= 0) throw new IllegalStateException("Physics step allowance exhausted");
            long start = System.nanoTime();
            var budget = new PhysicsInterpreter.Budget(externalWork, externalNanos);
            try {
                return kernel.interpreter().step(input, scene, budget);
            } finally {
                externalNanos -= System.nanoTime() - start;
                externalWork -= budget.used();
            }
        }

        @Override public boolean publish(Kernel code, ObjectSpec spec, Control nextControl, PhysicsAbi.Output state, Set<UUID> viewers) {
            check();
            if (!(code instanceof RegisteredKernel kernel) || !kernels.contains(kernel)) throw new IllegalArgumentException("Foreign physics module");
            if (state.stateSchema() != spec.stateSchema()) throw new IllegalArgumentException("Published physics state schema");
            Live live = objects.get(spec.id());
            if (live == null) {
                if (objects.size() >= PhysicsWire.MAX_OBJECTS || generations.getOrDefault(spec.id(), 0L) >= spec.generation()) return false;
                live = new Live(this, kernel, spec, null);
                objects.put(spec.id(), live);
                schedule.addLast(spec.id());
                generations.put(spec.id(), spec.generation());
                if (generations.size() > 8192) generations.remove(generations.keySet().iterator().next());
            } else if (live.owner != this || live.host != null || live.kernel != kernel || live.spec.generation() != spec.generation()
                    || !live.spec.dimension().equals(spec.dimension())) return false;
            boolean predictionStop = live.stopsPrediction(nextControl);
            live.state = state;
            live.control = nextControl;
            live.manualAudience = Set.copyOf(viewers);
            live.tick = tick;
            live.initialized = true;
            ServerPhysics.this.publish(live, predictionStop);
            return true;
        }

        @Override public void stop(UUID id) {
            check();
            Live object = objects.get(id);
            if (object != null && object.owner == this) end(object, End.STOPPED);
        }

        @Override public void close() {
            thread();
            if (closed) return;
            closed = true;
            owners.remove(namespace, this);
            for (Live object : List.copyOf(objects.values())) if (object.owner == this) end(object, End.OWNER_CLOSED);
            for (RegisteredKernel kernel : kernels) {
                contextBytes -= kernel.interpreter().contextBytes();
                artifactBytes -= kernel.artifact().length;
                modules--;
            }
            kernels.clear();
        }

        private void check() {
            thread();
            if (closed) throw new IllegalStateException("Physics owner closed");
        }
    }

    private record RegisteredKernel(byte[] artifact, PhysicsInterpreter interpreter) implements Kernel {
        @Override public String sha256() { return interpreter.hash(); }
    }

    private static final class Live {
        final Registration owner;
        final RegisteredKernel kernel;
        final ObjectSpec spec;
        final Authority host;
        PhysicsAbi.Output state;
        Control control;
        boolean initialized;
        int consecutiveOverruns;
        long tick;
        Set<UUID> manualAudience = Set.of();

        Live(Registration owner, RegisteredKernel kernel, ObjectSpec spec, Authority host) {
            this.owner = owner;
            this.kernel = kernel;
            this.spec = spec;
            this.host = host;
            state = new PhysicsAbi.Output(spec.stateSchema(), spec.seed(), spec.position(), spec.velocity(), spec.rotation(), new byte[0], List.of());
        }

        Set<UUID> audience() { return host == null ? manualAudience : host.viewers(); }

        boolean stopsPrediction(Control next) {
            return spec.clientPrediction() && initialized && control.predict() && !next.predict();
        }
    }

    private static final class Transfer {
        final RegisteredKernel kernel;
        final long started;
        int next;
        Transfer(RegisteredKernel kernel, long started) { this.kernel = kernel; this.started = started; }
    }

    private static final class Peer {
        final long epoch;
        final Set<String> ready = new HashSet<>(), refused = new HashSet<>();
        final Map<UUID, Long> visible = new LinkedHashMap<>();
        final Map<UUID, Basis> bases = new HashMap<>();
        final LinkedHashMap<UUID, PhysicsWire.Stop> stops = new LinkedHashMap<>();
        final LinkedHashMap<UUID, PendingCheckpoint> checkpoints = new LinkedHashMap<>();
        Transfer transfer;
        int tokens = BURST_BYTES, messages;
        boolean inFlight, compact;
        long dispatchedAt;
        Peer(long epoch) { this.epoch = epoch; }
    }
    private record Basis(PhysicsWire.State state, long lastFullTick) {}
    private record PendingCheckpoint(PhysicsWire.State state, long queuedAt, boolean predictionStop) {}

    private final Sender sender;
    private final LongSupplier time;
    private final LongSupplier nanos;
    private final Thread ownerThread = Thread.currentThread();
    private final Map<String, Registration> owners = new HashMap<>();
    private final Map<UUID, Live> objects = new LinkedHashMap<>();
    private final ArrayDeque<UUID> schedule = new ArrayDeque<>();
    private final Map<UUID, Long> generations = new LinkedHashMap<>();
    private final Map<UUID, Peer> peers = new HashMap<>();
    private long tick, artifactBytes, contextBytes, faults, longestQueueMillis, expiredCheckpoints, sentDeltas, sentFull;
    private final long[] stepTimes = new long[1024], checkpointWait = new long[1024];
    private int stepSamples, stepCursor, checkpointSamples, checkpointCursor;
    private long externalNanos = STEP_NANOS;
    private int externalWork = PhysicsInterpreter.MAX_TICK_WORK;
    private int modules;

    ServerPhysics(Sender sender, LongSupplier time) { this(sender, time, System::nanoTime); }
    ServerPhysics(Sender sender, LongSupplier time, LongSupplier nanos) {
        this.sender = sender;
        this.time = time;
        this.nanos = Objects.requireNonNull(nanos);
    }

    @Override public Owner owner(String namespace) {
        thread();
        if (!namespace.matches("[a-z0-9_.-]{1,64}") || owners.size() >= 64) throw new IllegalArgumentException("Physics owner namespace");
        var registration = new Registration(namespace);
        if (owners.putIfAbsent(namespace, registration) != null) throw new IllegalArgumentException("Physics owner already registered");
        return registration;
    }

    @Override public boolean supported(UUID viewer) { thread(); return peers.containsKey(viewer); }

    ResourceProfiles.ItemState profileModuleState(UUID viewer, ResourceProfiles.Module module) {
        thread();
        if (!(module.owner() instanceof ServerPhysics.Registration owner) || owner.closed
                || owners.get(owner.namespace) != owner || !owner.kernels.contains(module.kernel()))
            return ResourceProfiles.ItemState.REJECTED;
        var peer = peers.get(viewer);
        if (peer == null) return ResourceProfiles.ItemState.WAITING;
        String hash = module.kernel().sha256();
        if (peer.refused.contains(hash)) return ResourceProfiles.ItemState.REJECTED;
        return peer.ready.contains(hash) ? ResourceProfiles.ItemState.READY : ResourceProfiles.ItemState.WAITING;
    }

    void prepareProfileModule(UUID viewer, ResourceProfiles.Module module) {
        thread();
        if (module.owner() instanceof ServerPhysics.Registration owner && owners.get(owner.namespace) == owner
                && owner.kernels.contains(module.kernel())) owner.prepare(module.kernel(), viewer);
    }
    @Override public boolean ready(UUID viewer, UUID object) {
        thread(); var peer = peers.get(viewer); return peer != null && peer.visible.containsKey(object) && !peer.stops.containsKey(object);
    }

    @Override public Map<String, Long> diagnostics() {
        thread();
        long[] samples = Arrays.copyOf(stepTimes, stepSamples);
        Arrays.sort(samples);
        long p95 = samples.length == 0 ? 0 : samples[(int) Math.ceil(samples.length * .95) - 1];
        long[] waits = Arrays.copyOf(checkpointWait, checkpointSamples);
        Arrays.sort(waits);
        long queueP95 = waits.length == 0 ? 0 : waits[(int) Math.ceil(waits.length * .95) - 1];
        long pending = peers.values().stream().mapToLong(peer -> peer.stops.size() + peer.checkpoints.size() + (peer.transfer == null ? 0 : 1)).sum();
        return Map.ofEntries(Map.entry("modules", (long) modules), Map.entry("objects", (long) objects.size()),
                Map.entry("viewers", (long) peers.size()), Map.entry("artifactBytes", artifactBytes),
                Map.entry("contextBytes", contextBytes), Map.entry("faults", faults), Map.entry("pending", pending),
                Map.entry("longestQueueMillis", longestQueueMillis), Map.entry("dispatchQueueP95Millis", queueP95),
                Map.entry("expiredCheckpoints", expiredCheckpoints), Map.entry("cpuP95Nanos", p95),
                Map.entry("samples", (long) stepSamples), Map.entry("sentDeltas", sentDeltas), Map.entry("sentFull", sentFull));
    }

    boolean allowBulk(UUID viewer) {
        thread();
        var peer = peers.get(viewer);
        if (peer == null || tick % 8 == 0) return true;
        long now = time.getAsLong();
        if (peer.inFlight && now - peer.dispatchedAt >= CHECKPOINT_QUEUE_TARGET_MS) return false;
        return peer.checkpoints.values().stream().noneMatch(pending -> now - pending.queuedAt() >= CHECKPOINT_QUEUE_TARGET_MS);
    }

    void receive(UUID viewer, PhysicsWire.Message packet) {
        thread();
        if (packet instanceof PhysicsWire.Features features && features.abi() == PhysicsAbi.VERSION) {
            peers.compute(viewer, (id, current) -> current != null && current.epoch == features.epoch() ? current : new Peer(features.epoch()));
        } else if (packet instanceof PhysicsWire.DeltaSupport enabled) {
            Peer peer = peers.get(viewer);
            if (peer != null && peer.epoch == enabled.epoch() && ++peer.messages <= MAX_INCOMING_PER_TICK) peer.compact = true;
        } else if (packet instanceof PhysicsWire.Prepared prepared) {
            Peer peer = peers.get(viewer);
            if (peer == null || peer.epoch != prepared.epoch() || ++peer.messages > MAX_INCOMING_PER_TICK) return;
            Transfer transfer = peer.transfer;
            if (transfer == null || transfer.next * PhysicsWire.CHUNK_BYTES < transfer.kernel.artifact().length
                    || !transfer.kernel.sha256().equals(prepared.hash())) return;
            if (prepared.accepted() && peer.ready.size() < MAX_MODULES) peer.ready.add(prepared.hash());
            else if (peer.refused.size() < MAX_MODULES) peer.refused.add(prepared.hash());
            peer.transfer = null;
        } else if (packet instanceof PhysicsWire.NeedFull need) {
            Peer peer = peers.get(viewer);
            if (peer == null || peer.epoch != need.epoch() || ++peer.messages > MAX_INCOMING_PER_TICK || !Objects.equals(peer.visible.get(need.id()), need.generation())) return;
            Live current = objects.get(need.id());
            if (current != null && current.spec.generation() == need.generation() && current.audience().contains(viewer)) {
                peer.visible.remove(need.id());
                peer.bases.remove(need.id());
                peer.checkpoints.remove(need.id());
            }
        }
    }

    void disconnect(UUID viewer) { thread(); peers.remove(viewer); }
    void close() {
        thread();
        for (var registration : List.copyOf(owners.values())) registration.close();
        peers.clear();
        generations.clear();
    }

    void tick() {
        thread();
        tick++;
        long now = time.getAsLong();
        long start = nanos.getAsLong();
        long lastBoundary = start;
        long estimatedStepNanos = 0;
        var budget = new PhysicsInterpreter.Budget(PhysicsInterpreter.MAX_TICK_WORK, GUEST_DEADLINE_NANOS);
        int started = 0, initializing = 0;
        for (int remaining = schedule.size(); remaining > 0; remaining--) {
            if (started > 0) {
                long boundary = nanos.getAsLong();
                estimatedStepNanos = Math.max(estimatedStepNanos, elapsed(lastBoundary, boundary));
                // Leave time for the complete authority step, including publishing its state.
                if (estimatedStepNanos >= STEP_NANOS - elapsed(start, boundary)) break;
                lastBoundary = boundary;
            }
            UUID id = schedule.removeFirst();
            Live live = objects.get(id);
            if (live == null) continue;
            schedule.addLast(id);
            if (live.host == null) {
                if (tick - live.tick > 10) end(live, End.STOPPED);
                continue;
            }
            if (!live.initialized && initializing >= 1) continue;
            started++;
            if (!live.initialized) initializing++;
            long guestNanos = advance(live, budget);
            if (objects.get(id) == live && guestNanos >= 0) {
                if (guestNanos >= STEP_NANOS) {
                    if (++live.consecutiveOverruns >= MAX_CONSECUTIVE_OVERRUNS) end(live, End.BUDGET_OVERLOAD);
                } else {
                    live.consecutiveOverruns = 0;
                }
            }
        }
        long elapsed = elapsed(start, nanos.getAsLong());
        if (started != 0) {
            stepTimes[stepCursor] = elapsed;
            stepCursor = (stepCursor + 1) % stepTimes.length;
            stepSamples = Math.min(stepSamples + 1, stepTimes.length);
        }
        externalNanos = STEP_NANOS - elapsed;
        externalWork = PhysicsInterpreter.MAX_TICK_WORK - budget.used();
        for (var entry : List.copyOf(peers.entrySet())) {
            Peer peer = entry.getValue();
            peer.messages = 0;
            peer.tokens = Math.min(BURST_BYTES, peer.tokens + REFILL_BYTES);
            flush(entry.getKey(), peer, now);
        }
    }

    private long advance(Live live, PhysicsInterpreter.Budget budget) {
        PhysicsAbi.Output proposed;
        long guestNanos;
        boolean predictionStop;
        try {
            Control control = live.host.controls(tick, live.state);
            if (objects.get(live.spec.id()) != live) return -1;
            var input = Physics.input(live.spec, tick, live.state, control);
            Scene scene = live.host.scene(tick);
            if (objects.get(live.spec.id()) != live) return -1;
            predictionStop = live.stopsPrediction(control);
            live.control = control;
            long guestStart = nanos.getAsLong();
            proposed = live.initialized ? live.kernel.interpreter().step(input, scene, budget) : live.kernel.interpreter().init(input, scene, budget);
            guestNanos = elapsed(guestStart, nanos.getAsLong());
        } catch (PhysicsInterpreter.ResourceLimit exhausted) {
            end(live, exhausted.aggregate() ? End.BUDGET_OVERLOAD : End.MODULE_FAULT);
            return -1;
        } catch (RuntimeException failed) {
            faults++;
            end(live, End.MODULE_FAULT);
            return -1;
        }
        try {
            if (objects.get(live.spec.id()) != live) return -1;
            live.state = Objects.requireNonNull(live.host.accept(tick, proposed));
            if (live.state.stateSchema() != live.spec.stateSchema()) throw new IllegalArgumentException("Authority changed state schema");
            live.tick = tick;
            live.initialized = true;
            if (objects.get(live.spec.id()) == live) publish(live, predictionStop);
        } catch (RuntimeException failed) {
            faults++;
            end(live, End.ADAPTER_FAULT);
            return -1;
        }
        return guestNanos;
    }

    private static long elapsed(long start, long end) {
        long elapsed = end - start;
        return elapsed < 0 ? Long.MAX_VALUE : elapsed;
    }

    private void publish(Live live, boolean predictionStop) {
        UUID id = live.spec.id();
        Set<UUID> audience = Objects.requireNonNull(live.audience());
        long now = time.getAsLong();
        for (var entry : peers.entrySet()) {
            Peer peer = entry.getValue();
            if (!audience.contains(entry.getKey())) { unpublish(peer, live); continue; }
            String hash = live.spec.clientPrediction() ? live.kernel.sha256() : PhysicsWire.NONE;
            if (live.spec.clientPrediction() && !peer.ready.contains(hash)) {
                if (peer.transfer == null && !peer.refused.contains(hash)) peer.transfer = new Transfer(live.kernel, now);
                continue;
            }
            boolean spawn = !Objects.equals(peer.visible.get(id), live.spec.generation());
            if (peer.stops.containsKey(id) || spawn && peer.visible.size() >= MAX_VIEW_OBJECTS) continue;
            // Stagger regular updates. A prediction stop marks the exact boundary before a new motion starts.
            int cadence = peer.visible.size() > 64 ? 4 : 2;
            if (!spawn && !predictionStop && Math.floorMod(id.hashCode(), cadence) != tick % cadence) continue;
            PendingCheckpoint pending = peer.checkpoints.get(id);
            if (pending != null && pending.predictionStop()) continue;
            if (pending == null && peer.checkpoints.size() + peer.stops.size() >= 128) continue;
            Control publicControl = live.spec.clientPrediction() && live.control.predict() ? live.control : new Control(live.control.stepMicros(), live.control.timeScale(), live.control.worldRevision(), live.control.gameplayMicros(), new byte[0], false);
            var value = live.state;
            var publicOutput = live.spec.clientPrediction() ? value : new PhysicsAbi.Output(value.stateSchema(), 0, value.position(), value.velocity(), value.rotation(), new byte[0], List.of());
            var spec = live.spec;
            ObjectSpec publicSpec = spec.clientPrediction() ? spec : new ObjectSpec(id, spec.generation(), spec.dimension(), spec.stateSchema(),
                    0, publicOutput.position(), publicOutput.velocity(), publicOutput.rotation(), new byte[0], false);
            var state = new PhysicsWire.State(peer.epoch, id, spec.generation(), tick, spawn ? publicSpec : null, hash, publicControl, publicOutput);
            peer.checkpoints.put(id, new PendingCheckpoint(state, pending == null ? now : pending.queuedAt(), predictionStop));
        }
    }

    private void end(Live live, End reason) {
        if (!objects.remove(live.spec.id(), live)) return;
        schedule.remove(live.spec.id());
        for (Peer peer : peers.values()) unpublish(peer, live);
        if (live.host != null) {
            try { live.host.stopped(reason); } catch (RuntimeException ignored) { faults++; }
        }
    }

    private void unpublish(Peer peer, Live live) {
        UUID id = live.spec.id();
        peer.checkpoints.remove(id);
        peer.bases.remove(id);
        if (peer.visible.containsKey(id)) peer.stops.put(id, new PhysicsWire.Stop(peer.epoch, id, live.spec.generation(), tick));
    }

    private void flush(UUID viewer, Peer peer, long now) {
        if (peer.inFlight) return;
        for (var checkpoints = peer.checkpoints.values().iterator(); checkpoints.hasNext();) {
            long age = now - checkpoints.next().queuedAt();
            // Leave room for protected preparation and the next owner flush within the 500 ms transport window.
            if (age <= CHECKPOINT_ADMISSION_AGE_MS) continue;
            checkpoints.remove();
            expiredCheckpoints++;
            // The object is still owned and visible. A fresh checkpoint may follow, and the client already has a lease.
        }
        if (!peer.stops.isEmpty()) {
            PhysicsWire.Stop stop = peer.stops.pollFirstEntry().getValue();
            if (!dispatch(viewer, peer, stop, true, () -> peer.visible.remove(stop.id(), stop.generation()))) peer.stops.putFirst(stop.id(), stop);
            return;
        }
        if (!peer.checkpoints.isEmpty()) {
            var selected = new ArrayList<PendingCheckpoint>();
            var batch = new ArrayList<PhysicsWire.State>();
            var compactBatch = new ArrayList<PhysicsWire.Checkpoint>();
            long earliest = now;
            int bytes = 10;
            int spawnSlots = MAX_VIEW_OBJECTS - peer.visible.size();
            for (PendingCheckpoint pending : peer.checkpoints.values()) {
                PhysicsWire.State state = pending.state();
                boolean addsVisibleObject = state.spawn() != null && !peer.visible.containsKey(state.id());
                if (addsVisibleObject && spawnSlots <= 0) continue;
                var previous = peer.bases.get(state.id());
                PhysicsWire.Delta delta = peer.compact && previous != null && state.tick() - previous.lastFullTick() < FULL_INTERVAL_TICKS
                        ? PhysicsWire.compact(previous.state(), state) : null;
                PhysicsWire.Checkpoint frame = delta == null ? state : delta;
                int next = PhysicsWire.encode(frame).length + 2;
                if (batch.size() == 64 || bytes + next > PhysicsWire.MAX_BYTES) break;
                selected.add(pending);
                batch.add(state);
                earliest = Math.min(earliest, pending.queuedAt());
                if (peer.compact) compactBatch.add(frame);
                bytes += next;
                if (addsVisibleObject) spawnSlots--;
            }
            if (!batch.isEmpty()) {
                long queued = earliest;
                PhysicsWire.Message packet = peer.compact ? new PhysicsWire.CompactBatch(peer.epoch, compactBatch) : new PhysicsWire.Batch(peer.epoch, batch);
                if (dispatch(viewer, peer, packet, true, () -> {
                    recordCheckpointWait(time.getAsLong() - queued);
                    for (int i = 0; i < batch.size(); i++) {
                        PhysicsWire.State state = batch.get(i);
                        boolean delta = packet instanceof PhysicsWire.CompactBatch && compactBatch.get(i) instanceof PhysicsWire.Delta;
                        if (delta) sentDeltas++; else sentFull++;
                        if (state.spawn() != null) {
                            peer.visible.put(state.id(), state.generation());
                            Live live = objects.get(state.id());
                            if (live == null || live.spec.generation() != state.generation() || !live.audience().contains(viewer))
                                peer.stops.put(state.id(), new PhysicsWire.Stop(peer.epoch, state.id(), state.generation(), tick));
                        }
                        if (packet instanceof PhysicsWire.CompactBatch && !peer.stops.containsKey(state.id())
                                && Objects.equals(peer.visible.get(state.id()), state.generation())) {
                            Basis previous = peer.bases.get(state.id());
                            long lastFull = delta && previous != null
                                    ? previous.lastFullTick() : state.tick();
                            peer.bases.put(state.id(), new Basis(state, lastFull));
                        }
                    }
                })) {
                    for (var pending : selected) peer.checkpoints.remove(pending.state().id(), pending);
                }
                if ((tick & 3) != 0 || peer.inFlight) return;
            }
        }
        Transfer transfer = peer.transfer;
        if (transfer == null) return;
        if (now - transfer.started > 30_000) {
            if (peer.refused.size() < MAX_MODULES) peer.refused.add(transfer.kernel.sha256());
            peer.transfer = null;
            return;
        }
        byte[] source = transfer.kernel.artifact();
        int offset = transfer.next * PhysicsWire.CHUNK_BYTES;
        if (offset >= source.length) return;
        byte[] piece = Arrays.copyOfRange(source, offset, Math.min(source.length, offset + PhysicsWire.CHUNK_BYTES));
        var chunk = new PhysicsWire.ModuleChunk(peer.epoch, transfer.kernel.sha256(), source.length, transfer.next, piece);
        dispatch(viewer, peer, chunk, false, () -> transfer.next++);
    }

    private void recordCheckpointWait(long millis) {
        longestQueueMillis = Math.max(longestQueueMillis, millis);
        checkpointWait[checkpointCursor] = Math.max(0, millis);
        checkpointCursor = (checkpointCursor + 1) % checkpointWait.length;
        checkpointSamples = Math.min(checkpointSamples + 1, checkpointWait.length);
    }

    private boolean dispatch(UUID viewer, Peer peer, PhysicsWire.Message message, boolean critical, Runnable success) {
        int bytes = PhysicsWire.encode(message).length + 64;
        if (bytes + (critical ? 0 : 4096) > peer.tokens) return false;
        peer.inFlight = true;
        peer.dispatchedAt = time.getAsLong();
        boolean admitted = sender.send(viewer, message, critical, () -> {
            if (peers.get(viewer) != peer) return;
            peer.inFlight = false;
            success.run();
        }, () -> peers.remove(viewer, peer));
        if (admitted) peer.tokens -= bytes;
        else peer.inFlight = false;
        return admitted;
    }

    private void thread() {
        if (Thread.currentThread() != ownerThread) throw new IllegalStateException("Physics owner thread required");
    }
}
