package dev.expertbridge.client;

import dev.expertbridge.api.Physics;
import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.PhysicsInterpreter;
import dev.expertbridge.core.PhysicsWire;
import dev.expertbridge.core.VisualMeshAssembly;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Local prediction of server-owned objects. Only authenticated checkpoints can change authority. */
final class ClientPhysics {
    private static final long PRESENTATION_NANOS = 100_000_000L;
    private static final long LEASE_NANOS = 600_000_000L;
    // Leave room inside the 2 ms client-step target for expiry, input and presentation work.
    private static final long PREDICTION_SLICE_NANOS = 1_500_000L;
    private static final Physics.Scene UNKNOWN = (kind, from, to) -> Physics.QueryResult.unknown();
    private static final Map<String, PhysicsInterpreter> kernels = new LinkedHashMap<>();
    private static final Map<UUID, Live> objects = new LinkedHashMap<>();
    private static final LinkedHashMap<UUID, PhysicsWire.Stop> retired = new LinkedHashMap<>();
    private static final LinkedHashMap<UUID, Long> fullRequests = new LinkedHashMap<>();
    private static final ClientPhysicsAdmission admission = new ClientPhysicsAdmission();
    private static final Executor prepare = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), runnable -> {
                Thread thread = new Thread(runnable, "ExpertBridge physics module");
                thread.setDaemon(true);
                return thread;
            });
    private static Transfer transfer;
    private static ClientLevel level;
    private static volatile long session;
    private static long contextBytes;
    private static int predictionOffset;
    private static final boolean available = hasRuntime();

    private ClientPhysics() {}

    private static final class Transfer {
        final long epoch;
        final long admissionGeneration;
        final String hash;
        final byte[] data;
        final long expires = System.nanoTime() + 30_000_000_000L;
        int next;
        long reservedContextBytes;
        boolean complete, preparing;
        Transfer(PhysicsWire.ModuleChunk initial) {
            epoch = initial.epoch();
            admissionGeneration = admission.generation();
            hash = initial.hash();
            data = new byte[initial.total()];
        }
    }

    private record Pose(Vec3 position, Quaternionf rotation) { }

    private static final class Live {
        final Physics.ObjectSpec spec;
        final PhysicsInterpreter kernel;
        final LinkedHashMap<Long, PhysicsAbi.Output> history = new LinkedHashMap<>();
        PhysicsWire.State checkpoint;
        PhysicsAbi.Output displayed;
        Pose from;
        long changedAt, confirmedAt, predictedTick;
        boolean predictionFault;

        Live(PhysicsWire.State state, PhysicsInterpreter kernel, long now) {
            spec = state.spawn();
            this.kernel = kernel;
            checkpoint = state;
            displayed = state.output();
            from = asPose(displayed);
            changedAt = confirmedAt = now;
            predictedTick = state.tick();
        }

        Pose pose(long now) {
            float blend = (float) Math.clamp((double) (now - changedAt) / PRESENTATION_NANOS, 0, 1);
            var target = asPose(displayed);
            return new Pose(from.position().lerp(target.position(), blend), new Quaternionf(from.rotation()).slerp(target.rotation(), blend));
        }

        void target(PhysicsAbi.Output output, long now, boolean snap) {
            from = snap ? asPose(output) : pose(now);
            displayed = output;
            changedAt = now;
        }

        void failPrediction(long now) {
            predictionFault = true;
            predictedTick = checkpoint.tick();
            history.clear();
            target(checkpoint.output(), now, false);
        }
    }

    static void offer(PhysicsWire.Features features) {
        if (available && features.abi() == PhysicsAbi.VERSION && ClientBridge.active() && features.epoch() == ClientBridge.epoch()) {
            ClientBridge.sendPhysics(features);
            ClientBridge.sendPhysics(new PhysicsWire.DeltaSupport(features.epoch()));
        }
    }

    static void reset() {
        session++;
        objects.clear();
        retired.clear();
        fullRequests.clear();
        kernels.clear();
        contextBytes = 0;
        transfer = null;
        admission.reset();
        level = null;
        predictionOffset = 0;
    }

    static void receive(PhysicsWire.Message packet) {
        if (!available || !ClientBridge.active() || packet.epoch() != ClientBridge.epoch()) return;
        switch (packet) {
            case PhysicsWire.ModuleChunk chunk -> receiveModule(chunk);
            case PhysicsWire.State state -> receiveState(state);
            case PhysicsWire.Batch batch -> batch.states().forEach(ClientPhysics::receiveState);
            case PhysicsWire.CompactBatch batch -> batch.states().forEach(ClientPhysics::receiveCheckpoint);
            case PhysicsWire.Stop stop -> {
                Live live = objects.get(stop.id());
                if (live != null && sameOrNewer(stop, live)) objects.remove(stop.id(), live);
                var previous = retired.get(stop.id());
                if (previous == null || stop.generation() > previous.generation() || stop.tick() > previous.tick()) retired.put(stop.id(), stop);
                while (retired.size() > 4096) retired.pollFirstEntry();
            }
            default -> { }
        }
    }

    private static boolean sameOrNewer(PhysicsWire.Stop stop, Live live) {
        return stop.generation() > live.spec.generation() || stop.generation() == live.spec.generation() && stop.tick() >= live.checkpoint.tick();
    }

    private static void receiveModule(PhysicsWire.ModuleChunk chunk) {
        if (kernels.containsKey(chunk.hash())) {
            if (last(chunk)) ClientBridge.sendPhysics(new PhysicsWire.Prepared(chunk.epoch(), chunk.hash(), true));
            return;
        }
        if (admission.rejected(chunk.hash())) {
            if (last(chunk)) ClientBridge.sendPhysics(new PhysicsWire.Prepared(chunk.epoch(), chunk.hash(), false));
            return;
        }
        if (chunk.index() == 0) {
            if (transfer != null) return;
            if (!admission.admit(chunk.hash(), chunk.total())) {
                if (last(chunk)) ClientBridge.sendPhysics(new PhysicsWire.Prepared(chunk.epoch(), chunk.hash(), false));
                return;
            }
            transfer = new Transfer(chunk);
        }
        Transfer data = transfer;
        if (data == null || !data.hash.equals(chunk.hash()) || data.next != chunk.index() || data.data.length != chunk.total()) {
            if (data == null && last(chunk) && !admission.canAdmit(chunk.total()))
                ClientBridge.sendPhysics(new PhysicsWire.Prepared(chunk.epoch(), chunk.hash(), false));
            return;
        }
        System.arraycopy(chunk.payload(), 0, data.data, data.next * PhysicsWire.CHUNK_BYTES, chunk.payload().length);
        if (++data.next * PhysicsWire.CHUNK_BYTES < data.data.length) return;
        data.complete = true;
        startPreparation(data);
    }

    private static boolean last(PhysicsWire.ModuleChunk chunk) {
        return (chunk.index() + 1L) * PhysicsWire.CHUNK_BYTES >= chunk.total();
    }

    private static void startPreparation(Transfer data) {
        long now = System.nanoTime();
        if (transfer != data || !data.complete || data.preparing || !admission.preparationReady(now)) return;
        data.preparing = true;
        admission.preparationStarted(now);
        long expectedSession = session;
        try {
            prepare.execute(() -> {
                var budget = new PhysicsInterpreter.Budget(PhysicsInterpreter.MAX_TICK_WORK, 500_000_000);
                PhysicsInterpreter candidate = null;
                try {
                    if (VisualMeshAssembly.sha256(data.data).equals(data.hash)) {
                        var prepared = PhysicsInterpreter.prepare(data.data, budget);
                        if (expectedSession == session && admission.reserveContext(data.admissionGeneration, prepared.contextBytes())) {
                            data.reservedContextBytes = prepared.contextBytes();
                            candidate = new PhysicsInterpreter(prepared, budget);
                        }
                    }
                } catch (RuntimeException invalid) {
                    // Report exact module failure without replacing any resident kernel.
                }
                PhysicsInterpreter completed = candidate;
                Minecraft.getInstance().execute(() -> finishPreparation(expectedSession, data, completed));
            });
        } catch (RejectedExecutionException full) {
            finishPreparation(expectedSession, data, null);
        }
    }

    private static void finishPreparation(long expectedSession, Transfer data, PhysicsInterpreter candidate) {
        if (expectedSession != session || transfer != data) return;
        if (data.reservedContextBytes != 0) {
            if (candidate == null) admission.releaseContext(data.reservedContextBytes);
            else admission.commitContext(data.reservedContextBytes);
            data.reservedContextBytes = 0;
        }
        transfer = null;
        boolean accept = candidate != null;
        if (accept) {
            kernels.put(data.hash, candidate);
            contextBytes += candidate.contextBytes();
        } else admission.reject(data.hash);
        ClientBridge.sendPhysics(new PhysicsWire.Prepared(data.epoch, data.hash, accept));
    }

    private static void receiveState(PhysicsWire.State state) {
        long now = System.nanoTime();
        var old = objects.get(state.id());
        var tombstone = retired.get(state.id());
        if (tombstone != null && (state.generation() < tombstone.generation()
                || state.generation() == tombstone.generation() && state.tick() <= tombstone.tick())) return;
        if (old == null || old.spec.generation() != state.generation()) {
            if (old == null && objects.size() >= PhysicsWire.MAX_OBJECTS || old != null && old.spec.generation() > state.generation()) return;
            if (state.spawn() == null) {
                requestFull(state, now);
                return;
            }
            PhysicsInterpreter kernel = kernels.get(state.module());
            if (state.spawn().clientPrediction() && kernel == null) return;
            objects.put(state.id(), new Live(state, kernel, now));
            fullRequests.remove(state.id());
            if (Boolean.getBoolean("expertbridge.lab")) com.mojang.logging.LogUtils.getLogger().info(
                    "PHYSICS_CLIENT_SPAWN object={} tick={} module={}", state.id(), state.tick(), state.module());
            return;
        }
        if (old.checkpoint.tick() >= state.tick() || old.spec.stateSchema() != state.output().stateSchema()) return;
        var predicted = old.history.get(state.tick());
        var previous = predicted == null ? old.checkpoint.output() : predicted;
        boolean predictionStopped = old.checkpoint.control().predict() && !state.control().predict();
        boolean snap = predictionStopped || vec(previous.position()).distanceTo(vec(state.output().position())) > 1;
        old.checkpoint = state;
        old.confirmedAt = now;
        old.predictedTick = state.tick();
        old.history.clear();
        old.target(state.output(), now, snap);
    }

    private static void receiveCheckpoint(PhysicsWire.Checkpoint frame) {
        if (frame instanceof PhysicsWire.State state) {
            receiveState(state);
            return;
        }
        var delta = (PhysicsWire.Delta) frame;
        var tombstone = retired.get(delta.id());
        if (tombstone != null && (delta.generation() < tombstone.generation()
                || delta.generation() == tombstone.generation() && delta.tick() <= tombstone.tick())) return;
        var live = objects.get(delta.id());
        if (live != null && (live.spec.generation() > delta.generation()
                || live.spec.generation() == delta.generation() && live.checkpoint.tick() >= delta.tick())) return;
        if (live == null || live.spec.generation() != delta.generation() || live.checkpoint.tick() != delta.baseTick()) {
            requestFull(delta, System.nanoTime());
            return;
        }
        try {
            receiveState(PhysicsWire.apply(live.checkpoint, delta));
        } catch (IllegalArgumentException invalid) {
            requestFull(delta, System.nanoTime());
        }
    }

    private static void requestFull(PhysicsWire.Checkpoint frame, long now) {
        Long last = fullRequests.get(frame.id());
        if (last == null || now - last >= 500_000_000L) {
            fullRequests.put(frame.id(), now);
            if (fullRequests.size() > PhysicsWire.MAX_OBJECTS) fullRequests.pollFirstEntry();
            if (Boolean.getBoolean("expertbridge.lab")) com.mojang.logging.LogUtils.getLogger().info(
                    "PHYSICS_CLIENT_NEED_FULL object={} delta={}", frame.id(), frame instanceof PhysicsWire.Delta);
            ClientBridge.sendPhysics(new PhysicsWire.NeedFull(frame.epoch(), frame.id(), frame.generation()));
        }
    }

    static void tick(Minecraft minecraft) {
        long now = System.nanoTime();
        if (level != minecraft.level) {
            objects.clear();
            level = minecraft.level;
            predictionOffset = 0;
        }
        if (transfer != null && !transfer.preparing && now - transfer.expires >= 0) {
            admission.reject(transfer.hash);
            transfer = null;
        } else if (transfer != null && transfer.complete) startPreparation(transfer);
        if (level == null || minecraft.player == null || objects.isEmpty()) return;
        String dimension = level.dimension().identifier().toString();
        objects.values().removeIf(live -> !dimension.equals(live.spec.dimension()) || now - live.confirmedAt > LEASE_NANOS);
        var candidates = objects.values().toArray(Live[]::new);
        long remaining = PREDICTION_SLICE_NANOS - (System.nanoTime() - now);
        if (candidates.length == 0 || remaining <= 0) return;
        var budget = new PhysicsInterpreter.Budget(PhysicsInterpreter.MAX_TICK_WORK, remaining);
        int startIndex = predictionOffset % candidates.length;
        for (int i = 0; i < candidates.length; i++) {
            int index = (startIndex + i) % candidates.length;
            var live = candidates[index];
            var checkpoint = live.checkpoint;
            var control = checkpoint.control();
            if (live.kernel == null || live.predictionFault || !control.predict() || now - live.confirmedAt > PRESENTATION_NANOS
                    || live.predictedTick >= checkpoint.tick() + 2) continue;
            long nextTick = live.predictedTick + 1;
            try {
                boolean[] unknown = {false};
                long offset = Math.round((nextTick - checkpoint.tick()) * control.stepMicros() * control.timeScale());
                if (control.gameplayMicros() > Long.MAX_VALUE - offset) continue;
                var predictedControl = new Physics.Control(control.stepMicros(), control.timeScale(), control.worldRevision(),
                        control.gameplayMicros() + offset, control.events(), true);
                var output = live.kernel.step(Physics.input(live.spec, nextTick, live.displayed, predictedControl), (kind, start, end) -> {
                    Physics.QueryResult result = query(minecraft, kind, start, end);
                    unknown[0] |= result.status() == Physics.QueryStatus.UNKNOWN;
                    return result;
                }, budget);
                if (unknown[0]) continue;
                live.predictedTick = nextTick;
                live.history.put(nextTick, output);
                while (live.history.size() > 32) live.history.pollFirstEntry();
                live.target(output, now, false);
            } catch (PhysicsInterpreter.ResourceLimit exhausted) {
                if (exhausted.aggregate()) {
                    // This object can reconcile to server checkpoints, and the next tick starts after it.
                    predictionOffset = index + 1;
                    break;
                }
                live.failPrediction(now);
            } catch (RuntimeException trap) {
                live.failPrediction(now);
            }
        }
    }

    private static Physics.QueryResult query(Minecraft minecraft, int kind, Visuals.Vec start, Visuals.Vec end) {
        if (kind != 1) return UNKNOWN.query(kind, start, end);
        Vec3 a = vec(start), b = vec(end);
        int steps = Math.max(1, (int) Math.ceil(a.distanceTo(b)));
        for (int i = 0; i <= steps; i++) {
            BlockPos point = BlockPos.containing(a.lerp(b, (double) i / steps));
            if (!minecraft.level.getChunkSource().hasChunk(point.getX() >> 4, point.getZ() >> 4)) return Physics.QueryResult.unknown();
        }
        var hit = minecraft.level.clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, minecraft.player));
        if (hit.getType() == HitResult.Type.MISS) return new Physics.QueryResult(Physics.QueryStatus.MISS, 1, Visuals.Vec.ZERO, null);
        var normal = hit.getDirection().getUnitVec3();
        double fraction = a.distanceToSqr(b) == 0 ? 0 : Math.clamp(a.distanceTo(hit.getLocation()) / a.distanceTo(b), 0, 1);
        return new Physics.QueryResult(Physics.QueryStatus.HIT, fraction, new Visuals.Vec(normal.x, normal.y, normal.z), null);
    }

    static VisualPose presentation(Visuals.Instance instance, VisualPose fallback) {
        if (fallback == null || instance.attachment().target() != Visuals.Target.WORLD) return fallback;
        var live = objects.get(instance.id());
        if (live == null || !live.spec.dimension().equals(instance.attachment().dimension())) return fallback;
        Pose pose = live.pose(System.nanoTime());
        return new VisualPose(pose.position(), new Quaternionf(pose.rotation()).mul(fallback.rotation()), fallback.scale());
    }

    private static Pose asPose(PhysicsAbi.Output state) {
        var q = state.rotation();
        return new Pose(vec(state.position()), new Quaternionf(q.x(), q.y(), q.z(), q.w()));
    }

    private static Vec3 vec(Visuals.Vec v) { return new Vec3(v.x(), v.y(), v.z()); }

    private static boolean hasRuntime() {
        try {
            Class.forName("com.dylibso.chicory.runtime.Instance", false, ClientPhysics.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException unavailable) {
            return false;
        }
    }
}
