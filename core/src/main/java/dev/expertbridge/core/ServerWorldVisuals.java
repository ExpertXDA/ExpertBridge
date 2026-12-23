package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.util.*;
import java.util.function.*;

/** Owner-thread world renderer transport. Accepted batches reserve their entire byte budget. */
public final class ServerWorldVisuals implements WorldVisuals {
    private static final int MAX_PROGRAMS = 256, MAX_PROGRAM_BYTES = 32 * 1024 * 1024;
    private static final int BYTES_PER_SECOND = 2 * 1024 * 1024;
    private static final long CLOCK_INTERVAL_TICK_MILLIS = 100;
    private static final long LEASE_DISPATCH_MARGIN_MILLIS = 2500;
    private static final int FOREGROUND_BATCHES_PER_PROFILE_PROGRAM = 4;
    private static final long PROGRAM_CACHE_TIMEOUT_MILLIS = 5000;
    private static final int RECOVERIES_PER_SECOND = BYTES_PER_SECOND / MAX_FRAME_BYTES;
    // Includes the largest logical payload plus conservative metadata room for every fragment.
    private static final int RECOVERY_RESERVE_BYTES = MAX_FRAME_BYTES + WorldWire.MAX_CHUNKS * 256;
    private static final int MAX_BLOCK_DELTAS_IN_FLIGHT = 4;
    private static final int MAX_PROFILE_PROGRAMS_QUEUED = 4;
    private static final int MAX_PROFILE_FRAGMENTS_IN_FLIGHT = 4;
    public record Result(UUID viewer, long ticket, UUID scope, long generation, long frameTick,
                         ActionId program, String hash, boolean accepted, String reason) {}
    private record Definition(Program program, String hash, byte[] bytes) {}
    private record ProgramCacheOffer(long ticket, long expires, Map<ActionId, Definition> definitions) {}
    private record Delivery(UUID scope, long generation, long originalTick, ActionId program, String hash,
                            long expires, boolean blockDelta) {
        Delivery(UUID scope, long generation, long originalTick, ActionId program, String hash, long expires) {
            this(scope, generation, originalTick, program, hash, expires, false);
        }
    }
    private record Canceled(long ticket,Delivery delivery) {}
    private static final class LiveState {
        State state;
        long sampledMillis, sampledTicks;
        LiveState(State state, long now, long ticks) { this.state=state; sampledMillis=now; sampledTicks=ticks; }
    }
    private static final class Viewer {
        long epoch, sequence, ticket, window, recoveryWindow, receivedSequence, lastLease;
        long lastClock = -1;
        final ArrayDeque<AsyncFlight> flights = new ArrayDeque<>();
        final Map<Long, WorldWire.Feedback> earlyFeedback = new HashMap<>();
        boolean failed, lastSentWasClock; ProtectedDispatch.Retirement retirement;
        AsyncFlight flight() { return flights.peekFirst(); }
        final IdentityHashMap<List<WorldWire.Message>,Integer> offsets=new IdentityHashMap<>();
        final Map<Long,CommitScope> commits=new HashMap<>();
        final IdentityHashMap<List<WorldWire.Message>,Map<UUID,Object>> leaseOwners=new IdentityHashMap<>();
        int bytes, recoveryRequests;
        boolean firstPerson = true, playerImprints, programRetirement, blockModels, blockAnimations, blockDetails;
        boolean blockFramePalette, blockModelResidency;
        boolean programCache, cacheInventoryReceived, fragmentClock;
        ProgramCacheOffer cacheOffer;
        long committedCacheTicket;
        WorldWire.ProgramCacheAck earlyCacheAck;
        final Set<UUID> recoveryScopes = new HashSet<>();
        final Map<UUID,Long> pendingRecoveries = new HashMap<>();
        final Set<ActionId> prepared = new HashSet<>();
        final Map<ActionId,String> ready = new HashMap<>();
        final Map<ActionId,String> offeredPrograms = new HashMap<>();
        final Map<UUID,Frame> scopes = new LinkedHashMap<>();
        final Set<UUID> animatedBlockScopes = new HashSet<>();
        final Set<UUID> residentBlockScopes = new HashSet<>();
        final Map<UUID,LiveState> states = new LinkedHashMap<>();
        final Map<UUID,Long> deadlines = new HashMap<>();
        final Map<UUID,Object> dispatchedScopes = new HashMap<>();
        final Map<Long,Delivery> delivery = new LinkedHashMap<>();
        final Set<Long> sent=new HashSet<>();
        final List<Canceled> canceled=new ArrayList<>();
        final LinkedHashMap<String,List<WorldWire.Message>> pending = new LinkedHashMap<>();
        final Set<String> profilePrograms = new HashSet<>();
        int foregroundBatchesSinceProfile;
    }
    private record CommitScope(UUID scope,Object identity,int leaseMillis) {}
    private record AsyncFlight(String key,List<WorldWire.Message> batch,int index,WorldWire.Message message,long sequence,int bytes) {}
    private ProtectedDispatch dispatch;
    private boolean negotiated;
    private final Thread owner = Thread.currentThread();
    private final Predicate<UUID> active;
    private final BiConsumer<UUID,byte[]> transport;
    private final LongSupplier clock;
    private final Map<ActionId,Definition> programs = new LinkedHashMap<>();
    private final Map<UUID,Viewer> viewers = new HashMap<>();
    private final Map<UUID,Long> sourceClocks = new HashMap<>();
    private final List<Consumer<Failure>> failures = new ArrayList<>();
    private final List<Consumer<Result>> results = new ArrayList<>();
    private final List<BiConsumer<UUID,UUID>> requests = new ArrayList<>();
    private long ticks, sentBytes, sentPackets, refused, applied, definitionBytes, registerCalls, programEncodes;
    private long reusedPrograms;
    private long clockPackets, clocksInFragments;

    public ServerWorldVisuals(Predicate<UUID> active, BiConsumer<UUID,byte[]> transport, LongSupplier clock) {
        this.active=active; this.transport=transport; this.clock=clock; this.dispatch=null;
    }
    public ServerWorldVisuals(Predicate<UUID> active, LongSupplier clock, ProtectedDispatch dispatch) {
        this.active=Objects.requireNonNull(active);this.clock=Objects.requireNonNull(clock);
        this.dispatch=Objects.requireNonNull(dispatch);this.transport=null;
    }
    public void configureProtectedDispatch(ProtectedDispatch value){
        thread();Objects.requireNonNull(value);if(dispatch!=null||negotiated||!viewers.isEmpty())throw new IllegalStateException("Configure World dispatch before negotiation");dispatch=value;
    }
    private void thread() { if (Thread.currentThread()!=owner) throw new IllegalStateException("World visuals owning thread"); }
    public void negotiate(UUID viewer, long epoch, int version, String nativeFormat) {
        thread();
        if (!active.test(viewer) || version != VERSION) return;
        if (PlayerImprint.FEATURE.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.playerImprints = true;
            return;
        }
        if (WorldWire.PROGRAM_RETIREMENT.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.programRetirement = true;
            return;
        }
        if (WorldWire.PROGRAM_CACHE.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.programCache = true;
            return;
        }
        if (WorldWire.FRAGMENT_CLOCK.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.fragmentClock = true;
            return;
        }
        if (WorldWire.BLOCK_MODELS.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.blockModels = true;
            return;
        }
        if (WorldWire.BLOCK_MODEL_RESIDENCY.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.blockModelResidency = true;
            return;
        }
        if (WorldWire.BLOCK_ANIMATIONS.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.blockAnimations = true;
            return;
        }
        if (WorldWire.BLOCK_DETAILS.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.blockDetails = true;
            return;
        }
        if (WorldWire.BLOCK_FRAME_PALETTE.equals(nativeFormat)) {
            Viewer peer = viewers.get(viewer);
            if (peer != null && peer.epoch == epoch) peer.blockFramePalette = true;
            return;
        }
        if (!NATIVE_FORMAT.equals(nativeFormat)) return;
        Viewer previous=viewers.get(viewer);
        var next=new Viewer(); next.epoch=epoch; next.window=clock.getAsLong();next.recoveryWindow=next.window;
        if(viewers.get(viewer)!=previous)return;
        if(dispatch!=null){next.retirement=dispatch.captureRetirement(viewer,epoch);if(viewers.get(viewer)!=previous)return;}
        if(previous!=null&&previous.epoch==epoch) {
            var lastFlight = previous.flights.peekLast();
            next.sequence=dispatch!=null&&lastFlight!=null?Math.max(previous.sequence,lastFlight.sequence()):previous.sequence;next.receivedSequence=previous.receivedSequence;next.ticket=previous.ticket;next.firstPerson=previous.firstPerson;next.playerImprints=previous.playerImprints;
            next.programRetirement=previous.programRetirement;
            next.blockModels=previous.blockModels;
            next.blockAnimations=previous.blockAnimations;
            next.blockDetails=previous.blockDetails;
            next.blockFramePalette=previous.blockFramePalette;
            next.blockModelResidency=previous.blockModelResidency;
            next.fragmentClock=previous.fragmentClock;
            next.offeredPrograms.putAll(previous.offeredPrograms);
        }
        viewers.put(viewer,next);negotiated=true;
    }
    @Override public boolean firstPerson(UUID viewer) {
        thread();var v=viewers.get(viewer);return v==null||!ready(viewer)||v.firstPerson;
    }
    public void close(){thread();viewers.clear();sourceClocks.clear();}
    public void disconnect(UUID viewer) { thread(); viewers.remove(viewer); sourceClocks.remove(viewer); }
    public void sourceClock(UUID viewer,long tickMillis) {
        thread();if(tickMillis<0)throw new IllegalArgumentException("Negative source clock");
        sourceClocks.merge(viewer,tickMillis,Math::max);
    }
    public void clearSourceClock(UUID viewer) { thread();sourceClocks.remove(viewer); }
    private long currentTicks(UUID viewer) { return sourceClocks.getOrDefault(viewer,ticks); }
    @Override public boolean ready(UUID viewer) { thread(); return active.test(viewer) && viewers.containsKey(viewer) && !viewers.get(viewer).failed; }
    @Override public boolean playerImprints(UUID viewer) { return ready(viewer) && viewers.get(viewer).playerImprints; }
    @Override public boolean blockModels(UUID viewer) { return ready(viewer) && viewers.get(viewer).blockModels; }
    @Override public boolean blockModelResidency(UUID viewer) { return blockModels(viewer) && viewers.get(viewer).blockModelResidency; }
    @Override public boolean blockAnimations(UUID viewer) { return blockModels(viewer) && viewers.get(viewer).blockAnimations; }
    @Override public boolean blockDetails(UUID viewer) { return blockModels(viewer) && viewers.get(viewer).blockDetails; }
    @Override public long serverTickMillis() { thread(); return ticks; }
    @Override public boolean register(Program program) {
        thread();
        registerCalls++;
        var previous=programs.get(program.id());
        // Program and its nested payloads are immutable; most callers reuse the same object.
        if (previous!=null && previous.program()==program) return true;
        byte[] bytes;
        programEncodes++;
        try { bytes=WorldCodec.encode(program); } catch (IllegalArgumentException tooLarge) { refused++; return false; }
        String hash=WorldCodec.hash(bytes);
        if (previous!=null) return previous.hash().equals(hash);
        if (programs.size()>=MAX_PROGRAMS || definitionBytes+bytes.length>MAX_PROGRAM_BYTES) { refused++; return false; }
        programs.put(program.id(),new Definition(program,hash,bytes)); definitionBytes+=bytes.length;
        return true;
    }
    @Override public void unregister(ActionId program) {
        thread();
        for (UUID viewer : List.copyOf(viewers.keySet())) forgetProgram(viewer, program);
        var previous=programs.remove(program); if(previous!=null) definitionBytes-=previous.bytes().length;
    }
    void forgetProgram(UUID viewerId, ActionId program) {
        thread();
        var viewer = viewers.get(viewerId);
        if (viewer == null) return;
        for (var instance : List.copyOf(viewer.states.entrySet()))
            if (instance.getValue().state.program().equals(program)) stop(viewerId, instance.getKey());
        viewer.prepared.remove(program);
        viewer.ready.remove(program);
        removePendingProgram(viewer, program);
        viewer.delivery.entrySet().removeIf(delivery -> {
            if (!program.equals(delivery.getValue().program())) return false;
            viewer.sent.remove(delivery.getKey());
            return true;
        });
        String hash = viewer.offeredPrograms.remove(program);
        if (hash != null && viewer.programRetirement)
            send(viewerId, viewer, new WorldWire.ForgetProgram(program, hash));
    }
    @Override public boolean prepare(UUID viewer, ActionId program) {
        return prepare(viewer, program, false);
    }
    private boolean prepare(UUID viewer, ActionId program, boolean background) {
        thread(); if(!ready(viewer)) return false;
        var definition=programs.get(program); if(definition==null) return false;
        var v=viewers.get(viewer);
        String key = "program/" + program;
        if (v.prepared.contains(program)) {
            if (!background) v.profilePrograms.remove(key);
            return true;
        }
        var offer = v.cacheOffer;
        if (background && offer != null && offer.expires() > clock.getAsLong()
                && offer.definitions().get(program) == definition) return false;
        if (background && v.profilePrograms.size() >= MAX_PROFILE_PROGRAMS_QUEUED) return false;
        long ticket=++v.ticket;
        var messages=WorldWire.fragments(ticket,WorldWire.Kind.PROGRAM,definition.bytes(),definition.hash());
        if(!reserve(viewer,v,messages)) return false;
        v.pending.put(key,new ArrayList<>(messages)); v.prepared.add(program);
        if (background) v.profilePrograms.add(key);
        v.offeredPrograms.put(program, definition.hash());
        v.delivery.put(ticket,new Delivery(null,0,0,program,definition.hash(),dispatch==null?clock.getAsLong()+5000:Long.MAX_VALUE));
        return true;
    }
    @Override public boolean ready(UUID viewer, ActionId program) {
        thread(); if(!ready(viewer))return false;var definition=programs.get(program); var v=viewers.get(viewer);
        return v!=null && definition!=null && definition.hash().equals(v.ready.get(program));
    }
    @Override public Optional<String> programDigest(ActionId program) {
        thread();
        return Optional.ofNullable(programs.get(program)).map(Definition::hash);
    }
    ResourceProfiles.ItemState profileProgramState(UUID viewer, ActionId program, String hash) {
        thread();
        var definition = programs.get(program);
        if (definition == null) return ResourceProfiles.ItemState.WAITING;
        if (!hash.equals(definition.hash())) return ResourceProfiles.ItemState.REJECTED;
        return ready(viewer, program) ? ResourceProfiles.ItemState.READY : ResourceProfiles.ItemState.WAITING;
    }
    void prepareProfileProgram(UUID viewer, ActionId program, String hash) {
        thread();
        var definition = programs.get(program);
        if (definition != null && hash.equals(definition.hash())) prepare(viewer, program, dispatch != null);
    }
    private static void removePendingProgram(Viewer viewer, ActionId program) {
        String key = "program/" + program;
        var batch = viewer.pending.remove(key);
        if (batch != null) viewer.offsets.remove(batch);
        viewer.profilePrograms.remove(key);
    }
    @Override public boolean submit(UUID viewer, Frame frame) {
        thread(); if(!ready(viewer)) return false;
        var v=viewers.get(viewer); var previous=v.scopes.get(frame.scope());
        if (!v.playerImprints && frame.displays().stream().anyMatch(d -> d.template().kind()==DisplayKind.PLAYER_IMPRINT)) return false;
        if (!v.blockModels && frame.displays().stream().anyMatch(d -> d.template().kind()==DisplayKind.CUSTOM_BLOCK)) return false;
        if (!v.blockAnimations && frame.displays().stream().anyMatch(d -> BlockModelCodec.animated(d.template()))) return false;
        if (!v.blockDetails && frame.displays().stream().anyMatch(d -> BlockModelCodec.detailed(d.template()))) return false;
        if(v.states.containsKey(frame.scope()))return false;
        if(previous!=null && previous.generation()>frame.generation()) return false;
        if(!v.scopes.containsKey(frame.scope()) && v.scopes.size()+v.states.size()>=256) return false;
        Map<UUID,Display> next=new LinkedHashMap<>();
        if(previous!=null && previous.generation()==frame.generation() && !frame.replace())
            for(var display:previous.displays())next.put(display.id(),display);
        for(UUID removed:frame.removals())next.remove(removed);
        for(var display:frame.displays())next.put(display.id(),display);
        // The particle-free authoritative snapshot must remain recoverable as one logical message.
        long snapshotBytes=57L+frame.dimension().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        for(var display:next.values())snapshotBytes+=70L+display.template().metadata().length;
        if(snapshotBytes>MAX_FRAME_BYTES)return false;
        int displayCount=next.size();
        for(var old:v.scopes.entrySet())if(!old.getKey().equals(frame.scope()))displayCount+=old.getValue().displays().size();
        for(var state:v.states.values())displayCount+=programs.get(state.state.program()).program().emitters().stream()
                .filter(emitter->!(emitter instanceof ParticleEmitter)).mapToInt(Emitter::points).sum();
        if(displayCount>4096)return false;
        long ticket=++v.ticket; final List<WorldWire.Fragment> messages;
        try { messages=v.blockFramePalette ? WorldWire.blockFrameFragments(ticket,frame)
                : WorldWire.fragments(ticket,WorldWire.Kind.FRAME,frame); }
        catch(IllegalArgumentException invalid) { refused++; return false; }
        if(!reserve(viewer,v,messages))return false;
        v.pending.put("frame/"+ticket,new ArrayList<>(messages));
        v.scopes.put(frame.scope(),new Frame(frame.scope(),frame.generation(),frame.tick(),frame.dimension(),true,
                List.of(),List.copyOf(next.values()),List.of(),frame.leaseMillis()));
        if (v.blockAnimations && next.values().stream().anyMatch(display -> BlockModelCodec.animated(display.template())))
            v.animatedBlockScopes.add(frame.scope());
        else v.animatedBlockScopes.remove(frame.scope());
        if (v.blockModelResidency && frame.particles().isEmpty() && !next.isEmpty()
                && next.values().stream().allMatch(display -> display.template().kind() == DisplayKind.CUSTOM_BLOCK)) {
            v.residentBlockScopes.add(frame.scope());
            v.deadlines.remove(frame.scope());
        } else v.residentBlockScopes.remove(frame.scope());
        if(dispatch==null)deadline(v, frame.scope(), clock.getAsLong()+frame.leaseMillis());
        else v.commits.put(ticket,new CommitScope(frame.scope(),v.scopes.get(frame.scope()),frame.leaseMillis()));
        boolean blockDelta = messages.size() == 1 && !frame.replace() && frame.particles().isEmpty()
                && frame.removals().isEmpty() && !frame.displays().isEmpty()
                && frame.displays().stream().allMatch(display -> display.template().kind() == DisplayKind.CUSTOM_BLOCK);
        v.delivery.put(ticket,new Delivery(frame.scope(),frame.generation(),frame.tick(),null,"",
                dispatch==null?clock.getAsLong()+2500:Long.MAX_VALUE, blockDelta));
        return true;
    }
    @Override public boolean state(UUID viewer, State state) {
        thread(); if(!ready(viewer,state.program()))return false;
        var v=viewers.get(viewer); var old=v.states.get(state.instance());
        if(v.scopes.containsKey(state.instance()))return false;
        if(old!=null && old.state.generation()>state.generation())return false;
        if(old==null && v.states.size()+v.scopes.size()>=256)return false;
        int cost=programs.get(state.program()).program().emitters().stream()
                .filter(emitter->!(emitter instanceof ParticleEmitter)).mapToInt(Emitter::points).sum();
        for(var entry:v.states.entrySet())if(!entry.getKey().equals(state.instance()))
            cost+=programs.get(entry.getValue().state.program()).program().emitters().stream()
                    .filter(emitter->!(emitter instanceof ParticleEmitter)).mapToInt(Emitter::points).sum();
        for(var scope:v.scopes.values())cost+=scope.displays().size();
        if(cost>4096)return false;
        long now=clock.getAsLong();if(viewers.get(viewer)!=v||v.failed)return false;
        boolean same=old!=null && same(old.state,state)
                && Math.abs(elapsed(old,now,currentTicks(viewer))-state.elapsedMillis())<=25;
        if(!same) {
            long ticket=++v.ticket; var messages=WorldWire.fragments(ticket,WorldWire.Kind.STATE,state);
            if(!reserve(viewer,v,messages))return false;
            var superseded=v.pending.put("state/"+state.instance(),new ArrayList<>(messages));
            if(superseded!=null && !superseded.isEmpty() && superseded.getFirst() instanceof WorldWire.Fragment fragment)
                v.delivery.remove(fragment.ticket());
            v.delivery.put(ticket,new Delivery(state.instance(),state.generation(),0,null,"",dispatch==null?now+2500:Long.MAX_VALUE));
            v.states.put(state.instance(),new LiveState(state,now,currentTicks(viewer)));
            if(dispatch!=null)v.commits.put(ticket,new CommitScope(state.instance(),v.states.get(state.instance()),state.leaseMillis()));
        }
        if(dispatch==null)v.deadlines.put(state.instance(),now+state.leaseMillis());
        else if(same)return lease(viewer,List.of(state.instance()),state.leaseMillis());
        return true;
    }
    private static boolean same(State a,State b) {
        return a.generation()==b.generation() && a.program().equals(b.program()) && a.dimension().equals(b.dimension())
                && a.anchor().equals(b.anchor()) && a.rotation().equals(b.rotation()) && a.rate()==b.rate()
                && a.clock()==b.clock() && a.seed()==b.seed() && a.parameters().equals(b.parameters())
                && Objects.equals(a.attachment(),b.attachment());
    }
    private long elapsed(LiveState state,long now,long sourceTicks) {
        long delta=state.state.clock()==WorldVisuals.Clock.REALTIME ? now-state.sampledMillis : sourceTicks-state.sampledTicks;
        return state.state.elapsedMillis()+(long)(Math.max(0,delta)*state.state.rate());
    }
    @Override public void stop(UUID viewer, UUID instance) {
        thread(); var v=viewers.get(viewer); if(v==null)return;
        v.states.remove(instance); v.deadlines.remove(instance); v.dispatchedScopes.remove(instance); v.pending.remove("state/"+instance);v.pendingRecoveries.remove(instance);
        cancelQueued(v,instance);
        send(viewer,v,new WorldWire.Stop(instance));
    }
    @Override public void clear(UUID viewer, UUID scope) {
        thread(); var v=viewers.get(viewer); if(v==null)return;
        v.scopes.remove(scope);v.animatedBlockScopes.remove(scope);v.residentBlockScopes.remove(scope);v.deadlines.remove(scope);v.dispatchedScopes.remove(scope);v.pendingRecoveries.remove(scope);
        cancelQueued(v,scope);
        send(viewer,v,new WorldWire.Clear(scope));
    }
    private void cancelQueued(Viewer v,UUID scope) {
        for(var entry:List.copyOf(v.delivery.entrySet()))if(scope.equals(entry.getValue().scope())&&!v.sent.contains(entry.getKey())) {
            long ticket=entry.getKey();v.delivery.remove(ticket);
            v.pending.entrySet().removeIf(pending->!pending.getValue().isEmpty()
                    &&pending.getValue().getFirst() instanceof WorldWire.Fragment fragment&&fragment.ticket()==ticket);
            v.canceled.add(new Canceled(ticket,entry.getValue()));
        }
    }
    @Override public boolean lease(UUID viewer, Collection<UUID> scopes, int timeoutMillis) {
        thread(); if(!ready(viewer))return false;
        var lease=new WorldWire.Lease(List.copyOf(scopes),timeoutMillis);var v=viewers.get(viewer);
        for(UUID id:lease.scopes())if(!v.states.containsKey(id)&&!v.scopes.containsKey(id))return false;
        long now=clock.getAsLong();if(viewers.get(viewer)!=v||v.failed)return false;
        var batch=List.<WorldWire.Message>of(lease);String key="lease/"+lease.scopes();
        if (dispatch == null) {
            for (UUID id : lease.scopes()) deadline(v, id, now + timeoutMillis);
        } else {
            var waiting = v.pending.get(key);
            if (waiting == null && v.pending.size() >= 128
                    && (v.pending.size() >= 512 || lease.scopes().stream().anyMatch(id ->
                        v.dispatchedScopes.get(id) != scopeIdentity(v, id)))) return false;
            Map<UUID,Object> previous = waiting == null ? null : v.leaseOwners.get(waiting);
            // Keep the submitted batch identity so its completion can remove it from the queue.
            if (previous != null && waiting.equals(batch)
                    && lease.scopes().stream().allMatch(id -> previous.get(id) == scopeIdentity(v,id))) return true;
            if (waiting != null) {
                v.pending.remove(key, waiting);
                if (v.flight() == null || v.flight().batch() != waiting) v.leaseOwners.remove(waiting);
            }
            var owners = new HashMap<UUID,Object>();
            for (UUID id : lease.scopes()) owners.put(id, scopeIdentity(v,id));
            v.leaseOwners.put(batch, owners);
        }
        v.pending.put(key,batch);
        return true;
    }
    @Override public Subscription onFailure(Consumer<Failure> listener) {
        thread(); failures.add(Objects.requireNonNull(listener));return ()->{thread();failures.remove(listener);};
    }
    public long lastTicket(UUID viewer) { thread();var v=viewers.get(viewer);return v==null?0:v.ticket; }
    public Subscription onResult(Consumer<Result> listener) {
        thread();results.add(Objects.requireNonNull(listener));return ()->{thread();results.remove(listener);};
    }
    public Subscription onRequest(BiConsumer<UUID,UUID> listener) {
        thread();requests.add(Objects.requireNonNull(listener));return ()->{thread();requests.remove(listener);};
    }
    public boolean requestScope(UUID viewer,UUID id) {
        thread();var v=viewers.get(viewer);if(v==null)return false;
        var snapshot=v.scopes.get(id);
        var live=v.states.get(id);
        if(snapshot==null&&live==null)return false;
        var pending=v.pendingRecoveries.get(id);
        if(pending!=null&&v.delivery.containsKey(pending))return true;
        v.pendingRecoveries.remove(id);
        if(!admitRecovery(viewer,v,id))return false;
        boolean accepted;
        if(snapshot!=null)accepted=submit(viewer,new Frame(snapshot.scope(),snapshot.generation(),snapshot.tick(),
                snapshot.dimension(),true,List.of(),snapshot.displays(),List.of(),snapshot.leaseMillis()));
        else {
            var state=live.state;v.states.remove(id);
            accepted=state(viewer,new State(state.instance(),state.generation(),state.program(),state.dimension(),
                    state.anchor(),state.rotation(),elapsed(live,clock.getAsLong(),currentTicks(viewer)),state.rate(),state.clock(),
                    state.seed(),state.parameters(),state.leaseMillis(),state.attachment()));
        }
        if(accepted)v.pendingRecoveries.put(id,v.ticket);
        return accepted;
    }
    private boolean admitRecovery(UUID viewer,Viewer v,UUID scope) {
        long now=clock.getAsLong();if(viewers.get(viewer)!=v||v.failed)return false;
        if(now-v.window>=1000){v.window=now;v.bytes=0;}
        if(now-v.recoveryWindow>=1000){v.recoveryWindow=now;v.recoveryRequests=0;v.recoveryScopes.clear();}
        if(v.recoveryRequests>=RECOVERIES_PER_SECOND||v.recoveryScopes.contains(scope)
                ||v.bytes>BYTES_PER_SECOND-RECOVERY_RESERVE_BYTES||v.pending.size()>=128
                ||v.delivery.size()>=256||v.canceled.size()>=256){refused++;return false;}
        v.recoveryRequests++;v.recoveryScopes.add(scope);return true;
    }
    public void receive(UUID viewer, byte[] payload) {
        thread();var v=viewers.get(viewer);if(v==null||!ready(viewer))return;
        final WorldWire.Envelope envelope;try{envelope=WorldWire.decode(payload);}catch(IllegalArgumentException invalid){return;}
        if(envelope.epoch()!=v.epoch || envelope.sequence()<=v.receivedSequence)return;
        v.receivedSequence=envelope.sequence();
        if (envelope.message() instanceof WorldWire.ProgramInventory inventory) {
            offerCachedPrograms(viewer, v, inventory);
            return;
        }
        if (envelope.message() instanceof WorldWire.ProgramCacheAck ack) {
            acknowledgeCachedPrograms(v, ack);
            return;
        }
        if(envelope.message() instanceof WorldWire.Camera camera) { v.firstPerson=camera.firstPerson();return; }
        if(envelope.message() instanceof WorldWire.Request request) {
            if(v.scopes.containsKey(request.scope())||v.states.containsKey(request.scope()))requestScope(viewer,request.scope());
            else for(var listener:List.copyOf(requests))listener.accept(viewer,request.scope());
            return;
        }
        if(envelope.message() instanceof WorldWire.Fault fault) {
            var state=v.states.get(fault.scope());var frame=v.scopes.get(fault.scope());
            long generation=state!=null?state.state.generation():frame!=null?frame.generation():0;
            if(generation!=fault.generation())return;
            if(state!=null)stop(viewer,fault.scope());else clear(viewer,fault.scope());
            refused++;
            for(var listener:List.copyOf(failures))listener.accept(new Failure(viewer,fault.scope(),generation,0,fault.reason()));
            for(var listener:List.copyOf(results))listener.accept(new Result(viewer,0,fault.scope(),generation,0,null,"",false,fault.reason()));
            return;
        }
        if(!(envelope.message() instanceof WorldWire.Feedback feedback))return;
        feedback(viewer,v,feedback);
    }

    private void offerCachedPrograms(UUID viewer, Viewer state, WorldWire.ProgramInventory inventory) {
        if (!state.programCache || state.cacheInventoryReceived) return;
        state.cacheInventoryReceived = true;
        var hashes = Set.copyOf(inventory.hashes());
        var matches = new LinkedHashMap<ActionId, Definition>();
        for (var entry : programs.entrySet()) {
            if (!state.prepared.contains(entry.getKey()) && hashes.contains(entry.getValue().hash()))
                matches.put(entry.getKey(), entry.getValue());
        }
        if (matches.isEmpty()) return;
        long ticket = ++state.ticket;
        var plan = new WorldWire.ProgramCachePlan(ticket, matches.values().stream().map(Definition::hash).toList());
        if (!reserve(viewer, state, List.of(plan))) return;
        state.cacheOffer = new ProgramCacheOffer(ticket, clock.getAsLong() + PROGRAM_CACHE_TIMEOUT_MILLIS,
                Map.copyOf(matches));
        matches.forEach((id, definition) -> state.offeredPrograms.put(id, definition.hash()));
        if (dispatch == null) state.committedCacheTicket = ticket;
        send(viewer, state, plan);
    }

    private void acknowledgeCachedPrograms(Viewer state, WorldWire.ProgramCacheAck ack) {
        var offer = state.cacheOffer;
        if (offer == null || offer.ticket() != ack.ticket() || offer.expires() <= clock.getAsLong()) return;
        if (state.committedCacheTicket != ack.ticket()) {
            if (state.earlyCacheAck == null && state.flight() != null
                    && state.flight().message() instanceof WorldWire.ProgramCachePlan plan && plan.ticket() == ack.ticket())
                state.earlyCacheAck = ack;
            return;
        }
        state.cacheOffer = null;
        var prepared = Set.copyOf(ack.hashes());
        for (var entry : offer.definitions().entrySet()) {
            ActionId id = entry.getKey();
            var definition = entry.getValue();
            if (!prepared.contains(definition.hash()) || programs.get(id) != definition || state.prepared.contains(id))
                continue;
            state.prepared.add(id);
            state.ready.put(id, definition.hash());
            state.offeredPrograms.put(id, definition.hash());
            reusedPrograms++;
        }
    }
    private void feedback(UUID viewer,Viewer v,WorldWire.Feedback feedback){
        if(viewers.get(viewer)!=v||v.failed)return;
        var delivery=v.delivery.get(feedback.ticket());if(delivery==null)return;
        if(delivery.program()!=null && (!delivery.program().equals(feedback.program()) || !delivery.hash().equals(feedback.hash())))return;
        if(delivery.program()==null && (feedback.program()!=null || !feedback.hash().isEmpty()))return;
        if(dispatch!=null&&!v.sent.contains(feedback.ticket())){
            for (var flight : v.flights) {
                if (flight.index() + 1 == flight.batch().size() && flight.message() instanceof WorldWire.Fragment fragment
                        && fragment.ticket() == feedback.ticket()) {
                    v.earlyFeedback.putIfAbsent(feedback.ticket(), feedback);
                    break;
                }
            }
            return;
        }
        v.delivery.remove(feedback.ticket());
        v.sent.remove(feedback.ticket());
        var acknowledged=programs.get(delivery.program());
        for(var listener:List.copyOf(results))listener.accept(new Result(viewer,feedback.ticket(),delivery.scope(),
                delivery.generation(),delivery.originalTick(),delivery.program(),delivery.hash(),feedback.accepted(),feedback.reason()));
        if(delivery.program()!=null) {
            if(acknowledged==null || programs.get(delivery.program())!=acknowledged || !delivery.hash().equals(acknowledged.hash()))return;
            if(feedback.accepted())v.ready.put(delivery.program(),delivery.hash());
            else{v.ready.remove(delivery.program());v.prepared.remove(delivery.program());refused++;}
        } else if(!feedback.accepted()) {
            refused++;
            rejectCurrent(viewer,v,delivery);
            for(var listener:List.copyOf(failures)) listener.accept(new Failure(viewer,delivery.scope(),
                    delivery.generation(),delivery.originalTick(),feedback.reason()));
        } else applied++;
    }
    private boolean reserve(UUID viewer,Viewer v,List<? extends WorldWire.Message> messages) {
        long now=clock.getAsLong();if(viewers.get(viewer)!=v||v.failed)return false;if(now-v.window>=1000){v.window=now;v.bytes=0;}
        int bytes=0;for(var message:messages)bytes+=WorldWire.encode(new WorldWire.Envelope(v.epoch,1,now,message)).length+4;
        if(v.bytes+bytes>BYTES_PER_SECOND || v.pending.size()>=128 || v.delivery.size()>=256 || v.canceled.size()>=256){refused++;return false;}
        v.bytes+=bytes;return true;
    }
    private void rejectCurrent(UUID viewer,Viewer v,Delivery delivery) {
        if(viewers.get(viewer)!=v)return;
        var state=v.states.get(delivery.scope());var frame=v.scopes.get(delivery.scope());
        long generation=state!=null?state.state.generation():frame!=null?frame.generation():0;
        if(generation!=delivery.generation())return;
        // The publisher receives a failure callback and can resend a complete snapshot.
        // Keep the last accepted carrier presentation until that snapshot or an explicit clear.
        if (v.residentBlockScopes.contains(delivery.scope())) return;
        if(state!=null)stop(viewer,delivery.scope());else clear(viewer,delivery.scope());
    }
    private static void deadline(Viewer viewer, UUID scope, long expires) {
        if (!viewer.residentBlockScopes.contains(scope)) viewer.deadlines.put(scope, expires);
    }
    private void send(UUID viewer,Viewer v,WorldWire.Message message) {
        if(dispatch!=null){
            String key = switch (message) {
                case WorldWire.Stop stop -> "stop/" + stop.instance();
                case WorldWire.Clear clear -> "clear/" + clear.scope();
                case WorldWire.ProgramCachePlan plan -> "program-cache/" + plan.ticket();
                default -> "critical/" + (++v.ticket);
            };
            if(v.pending.size()>=512&&!v.pending.containsKey(key)){v.failed=true;v.retirement.retire("World critical queue capacity");return;}
            v.pending.put(key,List.of(message));return;
        }
        if(message instanceof WorldWire.Fragment fragment)v.sent.add(fragment.ticket());
        byte[] bytes=Wire.encode(new Wire.WorldData(WorldWire.encode(new WorldWire.Envelope(v.epoch,++v.sequence,clock.getAsLong(),message))));
        transport.accept(viewer,bytes);sentPackets++;sentBytes+=bytes.length;
        if (message instanceof WorldWire.Clock) clockPackets++;
    }
    private boolean clockDue(UUID id, Viewer viewer, long sourceTick) {
        return (!viewer.states.isEmpty() || !viewer.animatedBlockScopes.isEmpty())
                && (viewer.lastClock < 0 || sourceTick > viewer.lastClock
                && (sourceClocks.containsKey(id) || sourceTick - viewer.lastClock >= CLOCK_INTERVAL_TICK_MILLIS));
    }

    private static void expireProgramCache(Viewer viewer, long now) {
        var offer = viewer.cacheOffer;
        if (offer == null || offer.expires() > now) return;
        viewer.pending.remove("program-cache/" + offer.ticket());
        viewer.cacheOffer = null;
        viewer.earlyCacheAck = null;
    }

    public void tick() {
        thread(); ticks+=50;long now=clock.getAsLong();
        if(dispatch!=null){asyncTick(now);return;}
        for(var entry:List.copyOf(viewers.entrySet())) {
            UUID id=entry.getKey();var v=entry.getValue();if(!active.test(id)){viewers.remove(id);continue;}
            expireProgramCache(v, now);
            var canceled=List.copyOf(v.canceled);v.canceled.clear();
            for(var cancel:canceled) {
                var delivery=cancel.delivery();
                for(var listener:List.copyOf(failures))listener.accept(new Failure(id,delivery.scope(),delivery.generation(),
                        delivery.originalTick(),"Frame canceled before delivery"));
                for(var listener:List.copyOf(results))listener.accept(new Result(id,cancel.ticket(),delivery.scope(),delivery.generation(),
                        delivery.originalTick(),null,"",false,"Frame canceled before delivery"));
            }
            for(var expiry:List.copyOf(v.deadlines.entrySet()))if(expiry.getValue()<=now) {
                if(v.states.containsKey(expiry.getKey()))stop(id,expiry.getKey());else clear(id,expiry.getKey());
            }
            for(var expired:List.copyOf(v.delivery.entrySet()))if(expired.getValue().expires()<=now) {
                long ticket=expired.getKey();var delivery=v.delivery.remove(ticket);if(delivery==null)continue;
                v.sent.remove(ticket);
                if(delivery.program()!=null) {
                    v.prepared.remove(delivery.program());v.ready.remove(delivery.program());
                    removePendingProgram(v, delivery.program());
                } else {
                    rejectCurrent(id,v,delivery);
                    for(var listener:List.copyOf(failures))listener.accept(new Failure(id,delivery.scope(),
                            delivery.generation(),delivery.originalTick(),"Acknowledgement timeout"));
                }
                refused++;
                for(var listener:List.copyOf(results))listener.accept(new Result(id,ticket,delivery.scope(),
                        delivery.generation(),delivery.originalTick(),delivery.program(),delivery.hash(),false,"Acknowledgement timeout"));
            }
            var outgoing=new ArrayList<>(v.pending.values());v.pending.clear();
            long sourceTick=currentTicks(id);
            if(clockDue(id,v,sourceTick)||!v.states.isEmpty()&&sourceClocks.containsKey(id)) {
                send(id,v,new WorldWire.Clock(sourceTick));
                v.lastClock=sourceTick;
            }
            for(var batch:outgoing) {
                List<? extends WorldWire.Message> actual=batch;
                if(!batch.isEmpty() && batch.getFirst() instanceof WorldWire.Fragment fragment
                        && fragment.kind()==WorldWire.Kind.STATE) {
                    var delivery=v.delivery.get(fragment.ticket());
                    var live=delivery==null?null:v.states.get(delivery.scope());
                    if(live!=null) {
                        var state=live.state;
                        var sampled=new State(state.instance(),state.generation(),state.program(),state.dimension(),
                                state.anchor(),state.rotation(),elapsed(live,now,currentTicks(id)),state.rate(),state.clock(),
                                state.seed(),state.parameters(),state.leaseMillis(),state.attachment());
                        actual=WorldWire.fragments(fragment.ticket(),WorldWire.Kind.STATE,sampled);
                    }
                }
                for(var message:actual)send(id,v,message);
            }
            int renewal=2000;
            for(var state:v.states.values())renewal=Math.min(renewal,state.state.leaseMillis()/2);
            if(now-v.lastLease>=renewal&&!v.states.isEmpty()) {
                v.lastLease=now;List<UUID> ids=new ArrayList<>(v.states.keySet());
                int remaining=30000;
                for(UUID scope:ids)remaining=Math.min(remaining,(int)Math.max(1000,v.deadlines.get(scope)-now));
                for(int i=0;i<ids.size();i+=256)send(id,v,new WorldWire.Lease(ids.subList(i,Math.min(ids.size(),i+256)),remaining));
            }
        }
    }
    private static Object scopeIdentity(Viewer v,UUID scope){Object state=v.states.get(scope);return state!=null?state:v.scopes.get(scope);}
    private boolean current(UUID id,Viewer v){return viewers.get(id)==v&&!v.failed;}
    private static Map.Entry<String,List<WorldWire.Message>> nextBatch(Viewer viewer) {
        var first = viewer.pending.firstEntry();
        if (first == null || !viewer.profilePrograms.contains(first.getKey())
                || viewer.offsets.containsKey(first.getValue())) return first;
        for (var entry : viewer.pending.entrySet()) {
            if (viewer.profilePrograms.contains(entry.getKey())) continue;
            // A partially sent batch already has a reassembly deadline on the client.
            if (viewer.offsets.containsKey(entry.getValue())
                    || viewer.foregroundBatchesSinceProfile < FOREGROUND_BATCHES_PER_PROFILE_PROGRAM) return entry;
            break;
        }
        return first;
    }
    private static Map.Entry<String,List<WorldWire.Message>> urgentLease(Viewer viewer, long now) {
        if (viewer.leaseOwners.isEmpty()) return null;
        Map.Entry<String,List<WorldWire.Message>> next = null;
        long earliest = Long.MAX_VALUE;
        for (var entry : viewer.pending.entrySet()) {
            var owners = viewer.leaseOwners.get(entry.getValue());
            if (owners == null) continue;
            var lease = (WorldWire.Lease) entry.getValue().getFirst();
            long deadline = publishedLeaseDeadline(viewer, owners);
            if (deadline < earliest
                    && deadline - now <= Math.min(LEASE_DISPATCH_MARGIN_MILLIS, lease.timeoutMillis() / 2)) {
                earliest = deadline;
                next = entry;
            }
        }
        return next;
    }

    private static long publishedLeaseDeadline(Viewer viewer, Map<UUID, Object> owners) {
        long deadline = Long.MAX_VALUE;
        for (var scope : owners.entrySet()) {
            var id = scope.getKey();
            // A lease has no generation on the wire. Leave it behind its own frame.
            if (scope.getValue() != scopeIdentity(viewer, id)
                    || scope.getValue() != viewer.dispatchedScopes.get(id)) return Long.MAX_VALUE;
            deadline = Math.min(deadline, viewer.deadlines.getOrDefault(id, Long.MAX_VALUE));
        }
        return deadline;
    }

    private void dispatchUrgentLeases(UUID id, Viewer viewer, Map.Entry<String, List<WorldWire.Message>> first, long now) {
        var firstLease = (WorldWire.Lease) first.getValue().getFirst();
        int timeout = firstLease.timeoutMillis();
        long margin = Math.min(LEASE_DISPATCH_MARGIN_MILLIS, timeout / 2);
        var owners = new LinkedHashMap<UUID, Object>();
        var firstOwners = viewer.leaseOwners.get(first.getValue());
        for (var scope : firstLease.scopes()) owners.put(scope, firstOwners.get(scope));
        var originals = new ArrayList<Map.Entry<String, List<WorldWire.Message>>>();
        originals.add(Map.entry(first.getKey(), first.getValue()));
        for (var entry : viewer.pending.entrySet()) {
            var batch = entry.getValue();
            var pendingOwners = viewer.leaseOwners.get(batch);
            if (batch == first.getValue() || pendingOwners == null
                    || !(batch.getFirst() instanceof WorldWire.Lease lease) || lease.timeoutMillis() != timeout
                    || owners.size() + pendingOwners.size() > WorldWire.Lease.MAX_SCOPES) continue;
            long deadline = publishedLeaseDeadline(viewer, pendingOwners);
            if (deadline == Long.MAX_VALUE || deadline - now > margin) continue;
            for (var scope : lease.scopes()) owners.putIfAbsent(scope, pendingOwners.get(scope));
            originals.add(Map.entry(entry.getKey(), batch));
        }
        if (originals.size() == 1) {
            dispatchMessage(id, viewer, first.getKey(), first.getValue(), 0, -1);
            return;
        }

        String key = "urgent-lease";
        var combined = List.<WorldWire.Message>of(new WorldWire.Lease(List.copyOf(owners.keySet()), timeout));
        viewer.pending.putFirst(key, combined);
        viewer.leaseOwners.put(combined, owners);
        if (dispatchMessage(id, viewer, key, combined, 0, -1)) {
            // Transfer the exact queued renewals only after protected admission succeeds.
            for (var entry : originals) {
                if (viewer.pending.get(entry.getKey()) != entry.getValue()) continue;
                viewer.pending.remove(entry.getKey());
                viewer.leaseOwners.remove(entry.getValue());
            }
        } else {
            viewer.pending.remove(key, combined);
            viewer.leaseOwners.remove(combined);
        }
    }

    private void asyncTick(long now){
        for(var entry:List.copyOf(viewers.entrySet())){
            UUID id=entry.getKey();Viewer v=entry.getValue();
            boolean activeNow=active.test(id);if(!current(id,v))continue;if(!activeNow){viewers.remove(id,v);continue;}
            expireProgramCache(v, now);
            // Detached metadata is bounded by live pending/delivery identities, not historical renewals.
            v.offsets.keySet().removeIf(batch->v.pending.values().stream().noneMatch(pending->pending==batch));
            v.leaseOwners.keySet().removeIf(batch->(v.flight()==null||v.flight().batch()!=batch)
                    &&v.pending.values().stream().noneMatch(pending->pending==batch));
            v.commits.keySet().removeIf(ticket->!v.delivery.containsKey(ticket));
            for(var expiry:List.copyOf(v.deadlines.entrySet()))if(expiry.getValue()<=now){if(v.states.containsKey(expiry.getKey()))stop(id,expiry.getKey());else clear(id,expiry.getKey());}
            for(var expired:List.copyOf(v.delivery.entrySet()))if(expired.getValue().expires()<=now){
                long ticket=expired.getKey();var delivery=v.delivery.remove(ticket);if(delivery==null)continue;v.sent.remove(ticket);
                if(delivery.program()!=null){v.prepared.remove(delivery.program());v.ready.remove(delivery.program());removePendingProgram(v,delivery.program());}
                else {rejectCurrent(id,v,delivery);for(var listener:List.copyOf(failures))listener.accept(new Failure(id,delivery.scope(),delivery.generation(),delivery.originalTick(),"Acknowledgement timeout"));}refused++;
                for(var listener:List.copyOf(results))listener.accept(new Result(id,ticket,delivery.scope(),delivery.generation(),delivery.originalTick(),delivery.program(),delivery.hash(),false,"Acknowledgement timeout"));
            }
            if(!current(id,v)||!v.flights.isEmpty())continue;
            var canceled=List.copyOf(v.canceled);v.canceled.clear();
            for(var cancel:canceled){var delivery=cancel.delivery();
                for(var listener:List.copyOf(failures))listener.accept(new Failure(id,delivery.scope(),delivery.generation(),delivery.originalTick(),"Frame canceled before delivery"));
                for(var listener:List.copyOf(results))listener.accept(new Result(id,cancel.ticket(),delivery.scope(),delivery.generation(),delivery.originalTick(),null,"",false,"Frame canceled before delivery"));
            }
            if(!current(id,v))continue;
            if(v.pending.isEmpty()&&!v.states.isEmpty()&&now-v.lastLease>=1000){
                var ids=new ArrayList<UUID>();int remaining=30000;
                for(UUID scope:v.states.keySet()){Long deadline=v.deadlines.get(scope);if(deadline!=null){ids.add(scope);remaining=Math.min(remaining,(int)Math.max(1000,deadline-now));}}
                for(int i=0;i<ids.size();i+=256) {
                    var batchIds=List.copyOf(ids.subList(i,Math.min(ids.size(),i+256)));
                    v.pending.put("lease-heartbeat/"+i,List.of(new WorldWire.Lease(batchIds,remaining)));
                }
            }
            if(!current(id,v))continue;
            long sourceTick=currentTicks(id);
            var first = nextBatch(v);
            var urgent = first != null && first.getValue().getFirst() instanceof WorldWire.Fragment
                    ? urgentLease(v, now) : null;
            long fragmentTick = -1;
            if (urgent != null) {
                dispatchUrgentLeases(id, v, urgent, now);
                continue;
            }
            if (v.fragmentClock && first != null && first.getValue().getFirst() instanceof WorldWire.Fragment
                    && clockDue(id, v, sourceTick)) {
                fragmentTick = sourceTick;
            } else if (clockDue(id,v,sourceTick) && (!v.lastSentWasClock || v.pending.isEmpty())
                    && v.pending.size() < 512) {
                v.pending.putFirst("clock", List.of(new WorldWire.Clock(sourceTick)));
                first = v.pending.firstEntry();
            }
            if (first == null) continue;
            String key = first.getKey();
            var selected = first.getValue();
            int index = v.offsets.getOrDefault(selected, 0);
            if(index==0&&!selected.isEmpty()&&selected.getFirst() instanceof WorldWire.Fragment fragment&&fragment.kind()==WorldWire.Kind.STATE){
                var delivery=v.delivery.get(fragment.ticket());var live=delivery==null?null:v.states.get(delivery.scope());
                if(live!=null){var state=live.state;var sampled=new State(state.instance(),state.generation(),state.program(),state.dimension(),state.anchor(),state.rotation(),elapsed(live,now,currentTicks(id)),state.rate(),state.clock(),state.seed(),state.parameters(),state.leaseMillis(),state.attachment());
                    var replacement=new ArrayList<WorldWire.Message>(WorldWire.fragments(fragment.ticket(),WorldWire.Kind.STATE,sampled));v.pending.put(key,replacement);v.offsets.remove(selected);selected=replacement;
                }
            }
            final var batch=selected;
            if(index>=batch.size()){v.pending.remove(key,batch);v.profilePrograms.remove(key);continue;}
            if (v.profilePrograms.contains(key)) dispatchProfilePrograms(id, v, key, batch, index, fragmentTick);
            else if (dispatchMessage(id, v, key, batch, index, fragmentTick) && blockDelta(v, batch))
                dispatchBlockDeltas(id, v, key);
        }
    }

    private void dispatchProfilePrograms(UUID id, Viewer viewer, String key, List<WorldWire.Message> batch,
                                         int index, long confirmedTick) {
        int remaining = MAX_PROFILE_FRAGMENTS_IN_FLIGHT;
        for (int i = index; i < batch.size() && remaining > 0; i++, remaining--) {
            if (!dispatchMessage(id, viewer, key, batch, i, i == index ? confirmedTick : -1)) return;
        }
        // Finish the chosen program first. Only start others in the same burst when no live traffic is waiting.
        if (remaining == 0 || viewer.pending.size() != viewer.profilePrograms.size()) return;
        for (var entry : viewer.pending.entrySet()) {
            if (entry.getKey().equals(key)) continue;
            var next = entry.getValue();
            for (int i = 0; i < next.size() && remaining > 0; i++, remaining--) {
                if (!dispatchMessage(id, viewer, entry.getKey(), next, i, -1)) return;
            }
            if (remaining == 0) return;
        }
    }

    private static boolean blockDelta(Viewer viewer, List<WorldWire.Message> batch) {
        if (batch.size() != 1 || !(batch.getFirst() instanceof WorldWire.Fragment fragment)) return false;
        var delivery = viewer.delivery.get(fragment.ticket());
        return delivery != null && delivery.blockDelta();
    }

    /** Admit newly produced block deltas before a platform's next regular transport tick. */
    boolean prepareBlockDeltas() {
        thread();
        if (dispatch == null) return false;
        boolean admitted = false;
        long now = clock.getAsLong();
        for (var entry : List.copyOf(viewers.entrySet())) {
            var id = entry.getKey();
            var viewer = entry.getValue();
            if (!viewer.flights.isEmpty() || viewer.pending.isEmpty() || !active.test(id) || !current(id, viewer)) continue;
            var first = nextBatch(viewer);
            if (first == null || !blockDelta(viewer, first.getValue()) || urgentLease(viewer, now) != null) continue;
            if (!viewer.canceled.isEmpty() || viewer.deadlines.values().stream().anyMatch(deadline -> deadline <= now)) continue;
            long sourceTick = currentTicks(id);
            boolean clockDue = clockDue(id, viewer, sourceTick);
            if (clockDue && !viewer.fragmentClock && !viewer.lastSentWasClock && viewer.pending.size() < 512) continue;
            long confirmedTick = clockDue && viewer.fragmentClock ? sourceTick : -1;
            if (dispatchMessage(id, viewer, first.getKey(), first.getValue(), 0, confirmedTick)) {
                dispatchBlockDeltas(id, viewer, first.getKey());
                admitted = true;
            }
        }
        return admitted;
    }

    private void dispatchBlockDeltas(UUID id, Viewer viewer, String firstKey) {
        // Put consecutive small block deltas in the same protected worker batch. Other
        // messages keep their existing queue position, deadlines and single-flight policy.
        int limit = MAX_BLOCK_DELTAS_IN_FLIGHT - 1;
        if (!viewer.profilePrograms.isEmpty())
            limit = Math.min(limit, FOREGROUND_BATCHES_PER_PROFILE_PROGRAM - viewer.foregroundBatchesSinceProfile - 1);
        if (limit <= 0) return;
        var followers = new ArrayList<Map.Entry<String, List<WorldWire.Message>>>(limit);
        boolean foundFirst = false;
        for (var entry : viewer.pending.entrySet()) {
            if (!foundFirst) {
                foundFirst = entry.getKey().equals(firstKey);
                continue;
            }
            if (!blockDelta(viewer, entry.getValue())) break;
            followers.add(Map.entry(entry.getKey(), entry.getValue()));
            if (followers.size() == limit) break;
        }
        for (var candidate : followers) {
            if (!dispatchMessage(id, viewer, candidate.getKey(), candidate.getValue(), 0, -1)) break;
        }
    }

    private boolean dispatchMessage(UUID id, Viewer viewer, String key, List<WorldWire.Message> batch,
                                    int index, long confirmedTick) {
        WorldWire.Message message = batch.get(index);
        var previous = viewer.flights.peekLast();
        long stamp = clock.getAsLong();
        if (!current(id, viewer) || viewer.pending.get(key) != batch || viewer.flights.peekLast() != previous) return false;
        long sequence = (previous == null ? viewer.sequence : previous.sequence()) + 1;
        byte[] bytes = Wire.encode(new Wire.WorldData(WorldWire.encode(
                new WorldWire.Envelope(viewer.epoch, sequence, stamp, message, confirmedTick))));
        var flight = new AsyncFlight(key, batch, index, message, sequence, bytes.length);
        boolean background = viewer.profilePrograms.contains(key);
        viewer.flights.addLast(flight);
        boolean[] submitting = {true};
        LongConsumer done = at -> {
            thread();
            if (!current(id, viewer)) return;
            if (submitting[0] || at < 0 || viewer.flight() != flight) {
                viewer.failed = true;
                viewer.retirement.retire("Invalid World dispatch completion");
                return;
            }
            viewer.flights.removeFirst();
            finishDispatch(id, viewer, flight, confirmedTick, background, at);
        };
        Consumer<String> failure = reason -> {
            thread();
            if (viewers.get(id) != viewer || !viewer.flights.contains(flight)) return;
            viewer.flights.clear();
            viewer.earlyFeedback.clear();
            viewer.failed = true;
            if (submitting[0]) viewer.retirement.retire("Inline World failure callback");
        };
        try {
            boolean critical = !(message instanceof WorldWire.Fragment || message instanceof WorldWire.ProgramCachePlan);
            boolean admitted = critical ? dispatch.submitCritical(id, bytes, done, failure)
                    : dispatch.submit(id, bytes, done, failure);
            if (!admitted && viewer.flights.peekLast() == flight) {
                viewer.flights.removeLast();
                if (viewer.flights.isEmpty()) {
                    viewer.earlyFeedback.clear();
                    viewer.earlyCacheAck = null;
                }
            }
            return admitted && current(id, viewer);
        } catch (RuntimeException submissionFailure) {
            if (viewers.get(id) == viewer) {
                viewer.failed = true;
                viewer.flights.clear();
                viewer.earlyFeedback.clear();
                viewer.retirement.retire("Uncertain World admission");
            }
            return false;
        } finally {
            submitting[0] = false;
        }
    }

    private void finishDispatch(UUID id, Viewer viewer, AsyncFlight flight, long confirmedTick, boolean background, long at) {
        var batch = flight.batch();
        String key = flight.key();
        int index = flight.index();
        var message = flight.message();
        viewer.sequence = flight.sequence();
        sentPackets++;
        sentBytes += flight.bytes();
        boolean last = index + 1 == batch.size();
        if (viewer.pending.get(key) == batch) {
            if (last) {
                viewer.pending.remove(key, batch);
                viewer.offsets.remove(batch);
                viewer.profilePrograms.remove(key);
            } else viewer.offsets.put(batch, index + 1);
        }
        if (message instanceof WorldWire.Fragment fragment && last) {
            viewer.foregroundBatchesSinceProfile = background ? 0
                    : Math.min(FOREGROUND_BATCHES_PER_PROFILE_PROGRAM, viewer.foregroundBatchesSinceProfile + 1);
            var delivery = viewer.delivery.get(fragment.ticket());
            if (delivery != null) {
                viewer.sent.add(fragment.ticket());
                viewer.delivery.put(fragment.ticket(), new Delivery(delivery.scope(), delivery.generation(),
                        delivery.originalTick(), delivery.program(), delivery.hash(),
                        at + (delivery.program() != null ? 5000 : 2500), delivery.blockDelta()));
                var commit = viewer.commits.remove(fragment.ticket());
                if (commit != null && scopeIdentity(viewer, commit.scope()) == commit.identity()) {
                    deadline(viewer, commit.scope(), at + commit.leaseMillis());
                    viewer.dispatchedScopes.put(commit.scope(), commit.identity());
                }
            }
            var received = viewer.earlyFeedback.remove(fragment.ticket());
            if (received != null) feedback(id, viewer, received);
        }
        if (!current(id, viewer)) return;
        if (message instanceof WorldWire.ProgramCachePlan plan) {
            viewer.committedCacheTicket = plan.ticket();
            var ack = viewer.earlyCacheAck;
            viewer.earlyCacheAck = null;
            if (ack != null) acknowledgeCachedPrograms(viewer, ack);
        }
        viewer.lastSentWasClock = message instanceof WorldWire.Clock;
        if (confirmedTick >= 0) {
            viewer.lastClock = confirmedTick;
            clocksInFragments++;
        } else if (message instanceof WorldWire.Clock sentClock) {
            viewer.lastClock = sentClock.tickMillis();
            clockPackets++;
        }
        if (message instanceof WorldWire.Lease lease) {
            var owners = viewer.leaseOwners.remove(batch);
            if (owners != null) for (var item : owners.entrySet()) {
                if (scopeIdentity(viewer, item.getKey()) == item.getValue())
                    deadline(viewer, item.getKey(), at + lease.timeoutMillis());
            }
            viewer.lastLease = at;
        }
    }
    @Override public Map<String,Long> diagnostics() {
        thread();
        return Map.ofEntries(Map.entry("viewers", (long) viewers.size()), Map.entry("programs", (long) programs.size()),
                Map.entry("programBytes", definitionBytes), Map.entry("packets", sentPackets), Map.entry("bytes", sentBytes),
                Map.entry("refused", refused), Map.entry("applied", applied), Map.entry("registerCalls", registerCalls),
                Map.entry("programEncodes", programEncodes), Map.entry("programCacheHits", reusedPrograms),
                Map.entry("clockPackets", clockPackets), Map.entry("clocksInFragments", clocksInFragments));
    }
}
