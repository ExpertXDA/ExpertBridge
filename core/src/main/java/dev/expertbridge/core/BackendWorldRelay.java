package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/** Authenticated backend world streams keep separate resources, identities, epochs and receipts. */
public final class BackendWorldRelay implements AutoCloseable {
    private record Key(boolean state, UUID source) {}
    private record Owned(long backendGeneration, long proxyGeneration, UUID mapped, ActionId program) {}
    private record Definition(ActionId source, String hash, Program scoped) {}
    private record Transfer(long ticket, ActionId program, String hash, Key key, long expires) {}
    private static final class Peer {
        final String backend;
        final long epoch;
        long received, sent;
        boolean firstPerson = true;
        final WorldAssembly assembly = new WorldAssembly();
        final Map<Key, Owned> owned = new LinkedHashMap<>();
        final Map<ActionId, Definition> programs = new LinkedHashMap<>();
        final Map<ActionId, List<Transfer>> preparing = new HashMap<>();
        final Map<Long, List<Transfer>> pending = new LinkedHashMap<>();
        final Map<Key, Long> latestTickets = new HashMap<>();
        Peer(String backend, long epoch) { this.backend = backend; this.epoch = epoch; }
    }

    private final ServerWorldVisuals visuals;
    private final LongSupplier clock;
    private final BiConsumer<UUID, byte[]> replies;
    private final Subscription results;
    private final Subscription requests;
    private final Map<UUID, Peer> peers = new HashMap<>();
    private final Map<UUID, Long> generations = new HashMap<>();
    private final Map<ActionId, Program> definitions = new LinkedHashMap<>();

    public BackendWorldRelay(ServerWorldVisuals visuals, LongSupplier clock,
                             BiConsumer<UUID, byte[]> replies) {
        this.visuals = Objects.requireNonNull(visuals);
        this.clock = Objects.requireNonNull(clock);
        this.replies = Objects.requireNonNull(replies);
        results = visuals.onResult(this::result);
        requests = visuals.onRequest(this::request);
    }

    public void session(UUID viewer, String backend, long epoch, boolean active) {
        Wire.identity(backend);
        Peer previous = peers.get(viewer);
        if (!active) { clear(viewer); return; }
        if (previous != null && previous.backend.equals(backend) && previous.epoch == epoch) return;
        clear(viewer);
        peers.put(viewer, new Peer(backend, epoch));
    }

    public void accept(UUID viewer, String backend, WorldWire.Envelope envelope) {
        Peer peer = peers.get(viewer);
        if (peer == null || !peer.backend.equals(backend) || peer.epoch != envelope.epoch()
                || envelope.sequence() <= peer.received || !visuals.ready(viewer)) return;
        peer.received = envelope.sequence();
        var message = envelope.message();
        if (message instanceof WorldWire.Fragment fragment) {
            WorldAssembly.Completed completed;
            try { completed = peer.assembly.accept(fragment, clock.getAsLong()); }
            catch (IllegalArgumentException invalid) {
                feedback(viewer, peer, new Transfer(fragment.ticket(), null, "", null, 0), false, "proxy-invalid-fragment");
                return;
            }
            if (completed == null) return;
            if (completed.kind() == WorldWire.Kind.PROGRAM && completed.value() instanceof Program program)
                prepare(viewer, peer, completed.ticket(), completed.hash(), program);
            else if (completed.kind() == WorldWire.Kind.FRAME && completed.value() instanceof Frame frame)
                frame(viewer, peer, completed.ticket(), frame);
            else if (completed.kind() == WorldWire.Kind.STATE && completed.value() instanceof State state)
                state(viewer, peer, completed.ticket(), state);
            else feedback(viewer, peer, new Transfer(completed.ticket(), null, "", null, 0), false, "proxy-payload-kind");
        } else if (message instanceof WorldWire.Clear clear) {
            remove(viewer, peer, new Key(false, clear.scope()));
        } else if (message instanceof WorldWire.Stop stop) {
            remove(viewer, peer, new Key(true, stop.instance()));
        } else if (message instanceof WorldWire.ForgetProgram forget) {
            forget(viewer, peer, forget);
        } else if (message instanceof WorldWire.Lease lease) {
            List<UUID> mapped = new ArrayList<>();
            for (UUID source : lease.scopes())
                for (boolean state : new boolean[] {false, true}) {
                    Owned owned = peer.owned.get(new Key(state, source));
                    if (owned != null) mapped.add(owned.mapped());
                }
            for (int i = 0; i < mapped.size(); i += 256)
                visuals.lease(viewer, mapped.subList(i, Math.min(i + 256, mapped.size())), lease.timeoutMillis());
        } else if (message instanceof WorldWire.Clock source) {
            visuals.sourceClock(viewer, source.tickMillis());
        } else if (message instanceof WorldWire.Request request) {
            for (boolean state : new boolean[] {false, true}) {
                Owned owned = peer.owned.get(new Key(state, request.scope()));
                if (owned != null) visuals.requestScope(viewer, owned.mapped());
            }
        }
    }

    private void forget(UUID viewer, Peer peer, WorldWire.ForgetProgram forget) {
        var definition = peer.programs.get(forget.program());
        if (definition == null || !definition.hash().equals(forget.hash())) return;
        ActionId scoped = definition.scoped().id();
        for (var entry : List.copyOf(peer.owned.entrySet()))
            if (scoped.equals(entry.getValue().program())) remove(viewer, peer, entry.getKey());
        peer.programs.remove(forget.program());
        peer.preparing.remove(scoped);
        visuals.forgetProgram(viewer, scoped);
        dropUnusedPrograms();
    }

    private void prepare(UUID viewer, Peer peer, long ticket, String hash, Program source) {
        Transfer transfer = new Transfer(ticket, source.id(), hash, null, clock.getAsLong() + 2000);
        if (peer.programs.size() >= 256 && !peer.programs.containsKey(source.id())) {
            feedback(viewer, peer, transfer, false, "proxy-program-capacity"); return;
        }
        var previous = peer.programs.get(source.id());
        if (previous != null && !previous.hash().equals(hash)) {
            feedback(viewer, peer, transfer, false, "proxy-program-redefinition"); return;
        }
        ActionId name = scoped(peer.backend, source.id(), hash);
        Program program = new Program(name, source.particles(), source.displays(), source.emitters());
        if (!visuals.register(program)) { feedback(viewer, peer, transfer, false, "proxy-program-registration"); return; }
        definitions.putIfAbsent(name, program);
        peer.programs.put(source.id(), new Definition(source.id(), hash, program));
        if (visuals.ready(viewer, name)) { feedback(viewer, peer, transfer, true, ""); return; }
        if (!visuals.prepare(viewer, name)) { feedback(viewer, peer, transfer, false, "proxy-program-prepare"); return; }
        var waiting = peer.preparing.computeIfAbsent(name, ignored -> new ArrayList<>());
        if (waiting.size() >= 32) { feedback(viewer, peer, transfer, false, "proxy-program-pending-capacity"); return; }
        waiting.add(transfer);
    }

    private Owned ownership(UUID viewer, Peer peer, Key key, long generation, ActionId program) {
        var previous = peer.owned.get(key);
        if (previous != null && previous.backendGeneration() > generation) return null;
        if (previous != null && previous.backendGeneration() == generation
                && Objects.equals(previous.program(), program)) return previous;
        if (previous == null && peer.owned.size() >= 256) return null;
        long serial = generations.merge(viewer, 1L, Long::sum);
        if (serial <= 0) throw new IllegalStateException("Backend world generation exhausted");
        return new Owned(generation, serial, mapped(peer.backend, (key.state() ? "state/" : "frame/") + key.source()), program);
    }

    private void frame(UUID viewer, Peer peer, long ticket, Frame source) {
        Key key = new Key(false, source.scope());
        Transfer transfer = new Transfer(ticket, null, "", key, clock.getAsLong() + 2000);
        Owned owned = ownership(viewer, peer, key, source.generation(), null);
        if (owned == null || peer.pending.size() >= 256) { feedback(viewer, peer, transfer, false, "proxy-frame-capacity-or-generation"); return; }
        var displays = source.displays().stream().map(value -> new Display(
                mapped(peer.backend, "display/" + source.scope() + "/" + value.id()), value.template(),
                value.position(), value.yaw(), value.pitch(), value.interpolate())).toList();
        var removals = source.removals().stream()
                .map(id -> mapped(peer.backend, "display/" + source.scope() + "/" + id)).toList();
        Frame next = new Frame(owned.mapped(), owned.proxyGeneration(), source.tick(), source.dimension(),
                source.replace(), source.particles(), displays, removals, source.leaseMillis());
        if (!visuals.submit(viewer, next)) { feedback(viewer, peer, transfer, false, "proxy-frame-rejected"); return; }
        peer.owned.put(key, owned);
        long proxyTicket = visuals.lastTicket(viewer);
        peer.latestTickets.put(key, proxyTicket);
        peer.pending.computeIfAbsent(proxyTicket, ignored -> new ArrayList<>()).add(transfer);
    }

    private void state(UUID viewer, Peer peer, long ticket, State source) {
        Key key = new Key(true, source.instance());
        Transfer transfer = new Transfer(ticket, null, "", key, clock.getAsLong() + 2000);
        Definition program = peer.programs.get(source.program());
        if (program == null || !visuals.ready(viewer, program.scoped().id())) {
            feedback(viewer, peer, transfer, false, "proxy-program-not-ready"); return;
        }
        Owned owned = ownership(viewer, peer, key, source.generation(), program.scoped().id());
        if (owned == null || peer.pending.size() >= 256) { feedback(viewer, peer, transfer, false, "proxy-state-capacity-or-generation"); return; }
        State next = new State(owned.mapped(), owned.proxyGeneration(), program.scoped().id(), source.dimension(),
                source.anchor(), source.rotation(), source.elapsedMillis(), source.rate(), source.clock(),
                source.seed(), source.parameters(), source.leaseMillis(), source.attachment());
        long previous = visuals.lastTicket(viewer);
        if (!visuals.state(viewer, next)) { feedback(viewer, peer, transfer, false, "proxy-state-rejected"); return; }
        peer.owned.put(key, owned);
        long proxyTicket = visuals.lastTicket(viewer);
        boolean queued = proxyTicket != previous;
        if (queued) peer.latestTickets.put(key, proxyTicket);
        else proxyTicket = peer.latestTickets.getOrDefault(key, 0L);
        if (!queued && !peer.pending.containsKey(proxyTicket))
            feedback(viewer, peer, transfer, true, "");
        else {
            var waiting = peer.pending.computeIfAbsent(proxyTicket, ignored -> new ArrayList<>());
            if (waiting.size() >= 32) feedback(viewer, peer, transfer, false, "proxy-state-pending-capacity");
            else waiting.add(transfer);
        }
    }

    private void result(ServerWorldVisuals.Result result) {
        Peer peer = peers.get(result.viewer());
        if (peer == null) return;
        if (result.ticket() == 0) {
            for (var entry : List.copyOf(peer.owned.entrySet())) {
                Owned owned = entry.getValue();
                if (!owned.mapped().equals(result.scope()) || owned.proxyGeneration() != result.generation()) continue;
                send(result.viewer(), peer, new WorldWire.Fault(entry.getKey().source(),
                        owned.backendGeneration(), result.reason()));
                discard(peer, entry.getKey());
                return;
            }
            return;
        }
        List<Transfer> transfers = result.program() == null
                ? peer.pending.remove(result.ticket()) : peer.preparing.remove(result.program());
        if (transfers == null) return;
        for (Transfer transfer : transfers)
            feedback(result.viewer(), peer, transfer, result.accepted(), result.reason());
    }

    private void feedback(UUID viewer, Peer peer, Transfer transfer, boolean accepted, String reason) {
        String bounded = reason == null ? "" : reason.substring(0, Math.min(reason.length(), 128));
        send(viewer,peer,new WorldWire.Feedback(transfer.ticket(), transfer.program(), transfer.hash(), accepted, bounded));
    }

    private void send(UUID viewer, Peer peer, WorldWire.Message message) {
        replies.accept(viewer, WorldWire.encode(new WorldWire.Envelope(peer.epoch, ++peer.sent,
                Math.max(0, clock.getAsLong()), message)));
    }

    private void request(UUID viewer, UUID scope) {
        Peer peer = peers.get(viewer);
        if (peer == null) return;
        for (var entry : peer.owned.entrySet())
            if (entry.getValue().mapped().equals(scope)) {
                send(viewer,peer,new WorldWire.Request(entry.getKey().source()));
                return;
            }
    }

    private void remove(UUID viewer, Peer peer, Key key) {
        Owned owned = discard(peer,key);
        if (owned == null) return;
        if (key.state()) visuals.stop(viewer, owned.mapped()); else visuals.clear(viewer, owned.mapped());
    }

    private Owned discard(Peer peer, Key key) {
        Owned owned = peer.owned.remove(key);
        peer.latestTickets.remove(key);
        // Scene authority ends now. Already submitted transfers still own independent receipts:
        // a clear caused by Frame A must not eat the eventual ACK/NACK of pipelined Frame B.
        // Core reports canceled unsent transfers asynchronously; sent ones resolve or time out.
        return owned;
    }

    public void tick() {
        long now = clock.getAsLong();
        for (var entry : peers.entrySet()) {
            UUID viewer = entry.getKey(); Peer peer = entry.getValue();
            boolean firstPerson = visuals.firstPerson(viewer);
            if (visuals.ready(viewer) && firstPerson != peer.firstPerson) {
                send(viewer, peer, new WorldWire.Camera(firstPerson));
                peer.firstPerson = firstPerson;
            }
            peer.assembly.expire(now);
            for (var preparing : List.copyOf(peer.preparing.entrySet())) {
                boolean ready = visuals.ready(viewer, preparing.getKey());
                var waiting = preparing.getValue();
                for (Transfer transfer : List.copyOf(waiting))
                    if (ready || transfer.expires() <= now) {
                        feedback(viewer, peer, transfer, ready, ready ? "" : "proxy-program-timeout");
                        waiting.remove(transfer);
                    }
                if (waiting.isEmpty()) peer.preparing.remove(preparing.getKey());
            }
            for (var pending : List.copyOf(peer.pending.entrySet())) {
                for (Transfer transfer : List.copyOf(pending.getValue()))
                    if (transfer.expires() <= now) {
                        feedback(viewer, peer, transfer, false, "Acknowledgement timeout");
                        pending.getValue().remove(transfer);
                        if (transfer.key() != null
                                && Objects.equals(peer.latestTickets.get(transfer.key()), pending.getKey()))
                            remove(viewer, peer, transfer.key());
                    }
                if (pending.getValue().isEmpty()) peer.pending.remove(pending.getKey());
            }
        }
    }

    public void clear(UUID viewer) {
        Peer peer = peers.remove(viewer);
        if (peer == null) return;
        for (Key key : List.copyOf(peer.owned.keySet())) remove(viewer, peer, key);
        visuals.clearSourceClock(viewer);
        dropUnusedPrograms();
        peer.assembly.clear();
    }

    private void dropUnusedPrograms() {
        Set<ActionId> used = new HashSet<>();
        for (Peer active : peers.values())
            for (Definition definition : active.programs.values()) used.add(definition.scoped().id());
        for (ActionId id : List.copyOf(definitions.keySet()))
            if (!used.contains(id)) { visuals.unregister(id); definitions.remove(id); }
    }

    public void disconnect(UUID viewer) { clear(viewer); generations.remove(viewer); }
    public int scopes(UUID viewer) { Peer peer = peers.get(viewer); return peer == null ? 0 : peer.owned.size(); }

    static UUID mapped(String backend, String source) {
        return UUID.nameUUIDFromBytes(("expertbridge/backend-world/" + backend + "/" + source).getBytes(StandardCharsets.UTF_8));
    }
    static ActionId scoped(String backend, ActionId source, String hash) {
        return new ActionId("expertbridge:backend/world/" + WorldCodec.hash((backend + "\0" + source.value() + "\0" + hash)
                .getBytes(StandardCharsets.UTF_8)).substring(0, 48));
    }

    @Override public void close() {
        for (UUID viewer : List.copyOf(peers.keySet())) disconnect(viewer);
        results.close();
        requests.close();
    }
}
