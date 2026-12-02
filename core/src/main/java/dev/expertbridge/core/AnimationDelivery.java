package dev.expertbridge.core;

import static dev.expertbridge.api.Animations.*;
import static dev.expertbridge.core.AnimationWire.CHUNK_BYTES;

import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;

import java.util.*;
import java.util.function.*;

/** Owns negotiated peers, packet sequencing, and per-viewer animation asset delivery. */
final class AnimationDelivery {
    private static final int HEARTBEAT_MS = 1000;
    private static final int CHUNKS_PER_VIEWER_TICK = 4;
    private static final int CHUNKS_PER_SERVER_TICK = 40;
    private static final int ASSET_ACK_TIMEOUT = 6500;
    private static final int PARTIAL_IDLE_TIMEOUT = 5000;
    private static final int ASSET_ATTEMPTS = 3;
    private static final long ASSET_BUDGET = 32L * 1024 * 1024;
    private static final Set<Capability> FEATURES = Set.of(Capability.values());
    private static final Set<Capability> LEGACY_FEATURES =
            Arrays.stream(Capability.values())
                    .filter(capability -> capability != Capability.HELD_ITEM_SOCKETS && capability != Capability.SCALAR_CURVES && capability != Capability.SCALAR_EXPRESSIONS && capability != Capability.SCALAR_CURVE_SAMPLING && capability != Capability.SCALAR_ANGLES && capability != Capability.COMPACT_SCALAR_CURVES && capability != Capability.PACKED_SCALAR_STORAGE && capability != Capability.SPARSE_SCALAR_TANGENTS && capability != Capability.BINARY32_DATA)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private record SentAsset(int size, long retryAt, int attempts) {}

    private static final class Peer {
        final long epoch;
        int schema;
        long sequence;
        Object pending;
        Object clockPending;
        SceneTransfer scene;
        ProtectedDispatch.Retirement retirement;
        final Map<String, SentAsset> assets = new LinkedHashMap<>(64, .75f, true);
        final Set<String> verified = new HashSet<>();
        int bytes;
        int chunks;
        AnimationAsset partial;
        long partialProgress;
        int index;
        int attempt;
        long nextMissing = Long.MIN_VALUE;
        long nextRefresh = Long.MIN_VALUE;
        long lastHeartbeat = Long.MIN_VALUE;

        Peer(long epoch, int schema) {
            this.epoch = epoch;
            this.schema = schema;
        }
    }

    private static final class FragmentBatch {int admitted,completed;boolean submitting=true,failed;}
    private void retirePeer(UUID viewer,Peer peer,String reason){
        if(peers.get(viewer)==peer)disconnect(viewer);
        if(peer.retirement!=null)peer.retirement.retire(reason);
    }
    /** At most four immutable fragment admissions. Reserved index is local, committed cursor remains callbacks only. */
    private int submitFragments(UUID viewer,Peer peer,List<? extends Message> messages,BiConsumer<Integer,Long> commit,Consumer<String> failed){
        owner();if(closed||peers.get(viewer)!=peer||peer.pending!=null||messages.isEmpty()||messages.size()>4)return 0;
        FragmentBatch batch=new FragmentBatch();peer.pending=batch;
        try{
            for(int i=0;i<messages.size();i++){
                if(closed||peers.get(viewer)!=peer||peer.pending!=batch||batch.failed)break;
                int index=i;Message message=messages.get(i);long seq=peer.sequence+1;
                byte[] bytes=Wire.encode(new Wire.AnimationData(peer.epoch,seq,AnimationWire.encode(message)));boolean[] terminal={false};
                boolean admitted=dispatch.submit(viewer,bytes,at->{
                    owner();if(terminal[0])throw new IllegalStateException("duplicate fragment completion");terminal[0]=true;
                    try{
                        if(!batch.failed&&(!closed&&peers.get(viewer)==peer&&peer.pending==batch)){
                            frames++;sentBytes+=bytes.length;commit.accept(index,at);
                        }else if(!batch.failed){batch.failed=true;failed.accept("stale fragment peer");}
                    }finally{batch.completed++;if(!batch.submitting&&batch.completed==batch.admitted&&peer.pending==batch)peer.pending=null;}
                },why->{
                    owner();if(terminal[0])throw new IllegalStateException("duplicate fragment failure");terminal[0]=true;
                    try{if(!batch.failed){batch.failed=true;failed.accept(why);}}finally{batch.completed++;if(!batch.submitting&&batch.completed==batch.admitted&&peer.pending==batch)peer.pending=null;}
                });
                if(!admitted)break;
                peer.sequence=seq;batch.admitted++;
            }
            return batch.admitted;
        }catch(RuntimeException uncertain){
            batch.failed=true;
            if(batch.admitted>0){try{retirePeer(viewer,peer,"fragment admission exception after partial admission");}finally{failed.accept("fragment admission exception after partial admission");}}
            throw uncertain;
        }finally{batch.submitting=false;if(batch.completed==batch.admitted&&peer.pending==batch)peer.pending=null;}
    }
    private static final class SceneTransfer {
        final UUID id=UUID.randomUUID();final byte[] bytes;final LongConsumer committed;final Consumer<String> failed;int index;boolean done,admitted;long lastProgress;
        SceneTransfer(byte[] b,LongConsumer c,Consumer<String> f){bytes=b;committed=c;failed=f;}
    }
    private final Map<UUID, Peer> peers = new HashMap<>();
    private final LongSupplier clock;
    private final BiConsumer<UUID, byte[]> send;
    private final Consumer<RuntimeException> errors;
    private ProtectedDispatch dispatch;
    private final Thread ownerThread=Thread.currentThread();
    void configureDispatch(ProtectedDispatch value){owner();if(dispatch!=null||!peers.isEmpty())throw new IllegalStateException("configure before peers");dispatch=Objects.requireNonNull(value);}
    private void owner(){if(Thread.currentThread()!=ownerThread)throw new IllegalStateException("owner thread");}
    boolean asynchronous(){return dispatch!=null;}
    private long frames, poseFrames, heartbeatFrames, sentBytes, sendFailures, expiredTransfers;
    private int chunks;
    private boolean closed;

    AnimationDelivery(
            LongSupplier clock, BiConsumer<UUID, byte[]> send, Consumer<RuntimeException> errors) {
        this.clock = clock;
        this.send = send;
        this.errors = errors;
    }

    void closeTransport() {
        closed = true;
    }

    void clear() {
        for(UUID id:List.copyOf(peers.keySet()))disconnect(id);
    }

    boolean closed() {
        return closed;
    }

    boolean differentEpoch(UUID viewer,long epoch){Peer p=peers.get(viewer);return p!=null&&p.epoch!=epoch;}

    boolean hasViewer(UUID viewer) {
        return peers.containsKey(viewer);
    }

    boolean hasViewers(Set<UUID> viewers) {
        return peers.keySet().containsAll(viewers);
    }

    boolean disconnect(UUID viewer) {
        Peer p=peers.remove(viewer);if(p!=null&&p.scene!=null&&!p.scene.done){p.scene.done=true;p.scene.failed.accept("animation peer disconnected");}return p!=null;
    }

    void negotiate(UUID viewer, long epoch, int schema) {
        if (closed || schema < MIN_SCHEMA || schema > Math.max(SCHEMA,BINARY32_SCHEMA)) return;
        Peer peer = peers.get(viewer);
        if (peer == null) {Peer next=new Peer(epoch,schema);if(dispatch!=null)next.retirement=dispatch.captureRetirement(viewer,epoch);if(!closed&&!peers.containsKey(viewer))peers.put(viewer,next);}
        else if (peer.epoch == epoch) peer.schema = Math.max(peer.schema, schema);
    }

    Set<Capability> capabilities(UUID viewer) {
        Peer peer = peers.get(viewer);
        if (peer == null) return Set.of();
        if (peer.schema >= BINARY32_SCHEMA) return FEATURES;
        if (peer.schema == 2) return LEGACY_FEATURES;
        var result = EnumSet.allOf(Capability.class);
        result.remove(Capability.BINARY32_DATA);
        if (peer.schema < 10) result.remove(Capability.SPARSE_SCALAR_TANGENTS);
        if (peer.schema < 9) result.remove(Capability.PACKED_SCALAR_STORAGE);
        if (peer.schema < 8) result.remove(Capability.COMPACT_SCALAR_CURVES);
        if(peer.schema<7)result.remove(Capability.SCALAR_ANGLES);
        if(peer.schema<6)result.remove(Capability.SCALAR_CURVE_SAMPLING);
        if(peer.schema<5)result.remove(Capability.SCALAR_EXPRESSIONS);
        if (peer.schema < 4) result.remove(Capability.SCALAR_CURVES);
        return Set.copyOf(result);
    }

    boolean supports(UUID viewer, Rig rig) {
        Peer peer = peers.get(viewer);
        return peer != null && (peer.schema >= 3 || !rig.equals(HUMANOID_HELD_ITEMS));
    }

    boolean supports(UUID viewer, Clip clip) {
        return supports(viewer, clip.rig()) && (!clip.requiresBinary32Data() || peers.get(viewer).schema >= BINARY32_SCHEMA) && (!clip.sparseScalarTangents() || peers.get(viewer).schema >= 10) && (!clip.requiresPackedScalarStorage() || peers.get(viewer).schema >= 9) && (!clip.compactScalars() || peers.get(viewer).schema >= 8) && (!clip.requiresAngleCurves() || peers.get(viewer).schema >= 7) && (!clip.requiresScalarCurves() || peers.get(viewer).schema >= 4)
                && (clip.scalarProgram() == null || peers.get(viewer).schema >= (clip.scalarProgram().curves().isEmpty()?5:6));
    }

    void assetReady(UUID viewer, String hash) {
        Peer peer = peers.get(viewer);
        if (peer == null || !peer.assets.containsKey(hash)) return;
        peer.verified.add(hash);
        if (peer.partial != null && peer.partial.hash.equals(hash)) {
            peer.partial = null;
            peer.index = 0;
        }
    }

    boolean forgetAsset(UUID viewer, String hash) {
        Peer peer = peers.get(viewer);
        long now = clock.getAsLong();
        if (peer == null || !peer.verified.contains(hash) || now < peer.nextMissing) return false;
        peer.nextMissing = now + 250;
        peer.verified.remove(hash);
        peer.bytes -= peer.assets.remove(hash).size;
        return true;
    }

    boolean requestRefresh(UUID viewer) {
        Peer peer = peers.get(viewer);
        long now = clock.getAsLong();
        if (peer == null || now < peer.nextRefresh) return false;
        peer.nextRefresh = now + 2000;
        peer.lastHeartbeat = Long.MIN_VALUE;
        return true;
    }

    void beginTick() {
        expireTransfers();
        chunks = CHUNKS_PER_SERVER_TICK;
        for (Peer peer : peers.values()) peer.chunks = CHUNKS_PER_VIEWER_TICK;
        if(dispatch!=null)for(var entry:List.copyOf(peers.entrySet()))if(entry.getValue().scene!=null)advanceScene(entry.getKey(),entry.getValue());
    }

    void heartbeat(UUID viewer,long now){
        Peer peer=peers.get(viewer);
        if(peer!=null&&(peer.lastHeartbeat==Long.MIN_VALUE||now-peer.lastHeartbeat>=HEARTBEAT_MS))
            submit(viewer,new Heartbeat(),at->{if(peers.get(viewer)==peer)peer.lastHeartbeat=at;},why->{});
    }

    void appendDiagnostics(Map<String, Long> stats) {
        stats.put("viewers", (long) peers.size());
        stats.put("frames", frames);
        stats.put("sentBytes", sentBytes);
        stats.put("sendFailures", sendFailures);
        stats.put("expiredTransfers", expiredTransfers);
        stats.put("poseFrames", poseFrames);
        stats.put("heartbeatFrames", heartbeatFrames);
        stats.put(
                "pendingTransfers",
                peers.values().stream().filter(peer -> peer.partial != null).count());
        stats.put(
                "pendingAssetAcks",
                peers.values().stream()
                        .mapToLong(peer -> peer.assets.size() - peer.verified.size())
                        .sum());
    }

    boolean transmit(UUID viewer, Message message) {
        if(dispatch!=null)throw new IllegalStateException("async producer requires dispatch completion");
        // Bukkit disables the plugin before onDisable, so its plugin-message transport is already
        // closed.
        // Leased clients restore vanilla independently when no more playback heartbeats arrive.
        if (closed) return false;
        Peer peer = peers.get(viewer);
        if (peer == null || peer.schema < 4 && hasScalars(message)
                || peer.schema < BINARY32_SCHEMA && hasBinary32Data(message)) return false;
        byte[] bytes =
                Wire.encode(
                        new Wire.AnimationData(
                                peer.epoch, ++peer.sequence, AnimationWire.encode(message)));
        try {
            send.accept(viewer, bytes);
            frames++;
            if (message instanceof Pose) poseFrames++;
            if (message instanceof Heartbeat) heartbeatFrames++;
            sentBytes += bytes.length;
            return true;
        } catch (RuntimeException error) {
            sendFailures++;
            errors.accept(error);
            return false;
        }
    }

    /** Admission only. Snapshot/sequence on owner; all commits happen only after actual dispatch. */
    boolean submit(UUID viewer, Message message, LongConsumer committed, Consumer<String> failed) {
        return submitInternal(viewer,message,committed,failed,false);
    }
    private boolean submitInternal(UUID viewer, Message message, LongConsumer committed, Consumer<String> failed,boolean scenePart) {
        owner();Objects.requireNonNull(committed);Objects.requireNonNull(failed);
        if(dispatch==null){boolean ok=transmit(viewer,message);if(ok)committed.accept(clock.getAsLong());return ok;}
        if(message instanceof TickClock)return submitTickClock(viewer,message,committed,failed);
        Peer peer=peers.get(viewer);
        if(closed||peer==null||peer.pending!=null||peer.scene!=null&&!scenePart||peer.schema<4&&hasScalars(message)||peer.schema<BINARY32_SCHEMA&&hasBinary32Data(message))return false;
        long sequence=peer.sequence+1;
        byte[] bytes=Wire.encode(new Wire.AnimationData(peer.epoch,sequence,AnimationWire.encode(message)));
        Object token=new Object();peer.pending=token;
        boolean[] terminal={false};
        try {
            LongConsumer success=at->{
                owner();if(terminal[0])throw new IllegalStateException("duplicate completion");terminal[0]=true;
                if(peer.pending==token)peer.pending=null;
                if(closed||peers.get(viewer)!=peer){failed.accept("stale animation peer");return;}
                frames++;sentBytes+=bytes.length;if(message instanceof Pose)poseFrames++;if(message instanceof Heartbeat)heartbeatFrames++;
                committed.accept(at);
            };
            Consumer<String> failure=why->{owner();if(terminal[0])throw new IllegalStateException("duplicate completion");terminal[0]=true;if(peer.pending==token)peer.pending=null;sendFailures++;failed.accept(why);};
            boolean critical=message instanceof Stop||message instanceof Heartbeat||message instanceof TickClock;
            boolean admitted=critical?dispatch.submitCritical(viewer,bytes,success,failure):dispatch.submit(viewer,bytes,success,failure);
            if(!admitted){if(terminal[0])throw new IllegalStateException("rejected with completion");if(peer.pending==token)peer.pending=null;return false;}
            peer.sequence=sequence;return true;
        } catch(RuntimeException uncertain){if(peer.pending==token)peer.pending=null;throw uncertain;}
    }

    /** One in-flight clock per viewer, sequenced in the same ordered protected outbox as scenes.
     * Newer clocks are sampled on subsequent ticks; no unbounded clock backlog is retained. */
    private boolean submitTickClock(UUID viewer,Message message,LongConsumer committed,Consumer<String> failed){
        Peer peer=peers.get(viewer);
        if(closed||peer==null||peer.clockPending!=null)return false;
        long sequence=peer.sequence+1;
        byte[] bytes=Wire.encode(new Wire.AnimationData(peer.epoch,sequence,AnimationWire.encode(message)));
        Object token=new Object();peer.clockPending=token;boolean[] terminal={false};
        try{
            boolean admitted=dispatch.submitCritical(viewer,bytes,at->{
                owner();if(terminal[0])throw new IllegalStateException("duplicate clock completion");terminal[0]=true;
                if(peer.clockPending==token)peer.clockPending=null;
                if(closed||peers.get(viewer)!=peer){failed.accept("stale animation peer");return;}
                frames++;sentBytes+=bytes.length;committed.accept(at);
            },why->{
                owner();if(terminal[0])throw new IllegalStateException("duplicate clock failure");terminal[0]=true;
                if(peer.clockPending==token)peer.clockPending=null;
                sendFailures++;failed.accept(why);
            });
            if(!admitted){if(terminal[0])throw new IllegalStateException("rejected with completion");if(peer.clockPending==token)peer.clockPending=null;return false;}
            peer.sequence=sequence;return true;
        }catch(RuntimeException uncertain){
            if(peer.clockPending==token)peer.clockPending=null;
            try{retirePeer(viewer,peer,"uncertain clock admission");}
            catch(RuntimeException cleanup){if(cleanup!=uncertain)uncertain.addSuppressed(cleanup);}
            throw uncertain;
        }
    }

    private static boolean hasScalars(Message message) {
        return message instanceof Pose p && p.scalarPose() != null
                || message instanceof SceneStart s && s.roles().stream().anyMatch(AnimationDelivery::hasScalars);
    }

    private static boolean hasBinary32Data(Message message) {
        return message instanceof Pose p && p.scalarPose()!=null && p.scalarPose().requiresBinary32Data()
                || message instanceof SceneStart s && s.roles().stream().anyMatch(AnimationDelivery::hasBinary32Data);
    }

    boolean submitScene(UUID viewer,SceneStart batch,LongConsumer committed,Consumer<String> failed){
        owner();if(dispatch==null){boolean ok=transmitScene(viewer,batch);if(ok)committed.accept(clock.getAsLong());return ok;}
        Peer p=peers.get(viewer);if(closed||p==null||p.scene!=null||p.pending!=null||p.schema<4&&hasScalars(batch)||p.schema<BINARY32_SCHEMA&&hasBinary32Data(batch))return false;
        SceneTransfer transfer=new SceneTransfer(AnimationWire.encode(batch),committed,failed);transfer.lastProgress=clock.getAsLong();if(closed||peers.get(viewer)!=p||p.scene!=null||p.pending!=null)return false;p.scene=transfer;
        try{if(advanceScene(viewer,p)){transfer.admitted=true;return true;}return false;}finally{if(!transfer.admitted&&p.scene==transfer)p.scene=null;}
    }
    private boolean advanceScene(UUID viewer,Peer p){
        SceneTransfer t=p.scene;if(t==null||t.done||closed||peers.get(viewer)!=p||p.pending!=null)return false;
        long now=clock.getAsLong();if(closed||peers.get(viewer)!=p||p.scene!=t||t.done||p.pending!=null)return false;
        if(now-t.lastProgress>=PARTIAL_IDLE_TIMEOUT){t.done=true;p.scene=null;if(t.admitted)t.failed.accept("scene fragment preparation expired");return false;}
        int first=t.index,total=AnimationWire.count(t.bytes.length),limit=Math.min(4,total-first);
        List<ScenePart> batch=new ArrayList<>();for(int i=0;i<limit;i++){int index=first+i,offset=index*CHUNK_BYTES;batch.add(new ScenePart(t.id,t.bytes.length,index,Arrays.copyOfRange(t.bytes,offset,Math.min(t.bytes.length,offset+CHUNK_BYTES))));}
        return submitFragments(viewer,p,batch,(offset,at)->{
            if(t.done)return;
            if(peers.get(viewer)!=p||p.scene!=t||t.index!=first+offset)throw new IllegalStateException("scene completion order changed");
            t.index++;t.lastProgress=at;
            if(t.index==total){t.done=true;p.scene=null;t.committed.accept(at);}
        },why->{if(!t.done){t.done=true;if(p.scene==t)p.scene=null;t.failed.accept(why);}})>0;
    }

    boolean transmitScene(UUID viewer, SceneStart batch) {
        Peer peer = peers.get(viewer);
        if (peer == null || peer.schema < 4 && hasScalars(batch)
                || peer.schema < BINARY32_SCHEMA && hasBinary32Data(batch)) return false;
        byte[] data = AnimationWire.encode(batch);
        UUID transfer = UUID.randomUUID();
        for (int index = 0, offset = 0; offset < data.length; index++, offset += CHUNK_BYTES) {
            byte[] bytes =
                    Arrays.copyOfRange(data, offset, Math.min(data.length, offset + CHUNK_BYTES));
            if (!transmit(viewer, new ScenePart(transfer, data.length, index, bytes))) return false;
        }
        return true;
    }

    /** Match the client's unfinished-assembly lifetime. Expiring the transfer releases only
     * its pin; registered assets and active/preparing playbacks retain their independent pins.
     * Any later demand starts again at chunk zero, never resumes an expired client assembly. */
    void expireTransfers() {
        long now = clock.getAsLong();
        for (Peer peer : peers.values()) if (peer.partial != null && peer.pending == null && now - peer.partialProgress >= PARTIAL_IDLE_TIMEOUT) {
            peer.partial = null;
            peer.index = 0;
            peer.attempt = 0;
            expiredTransfers++;
        }
    }

    /** A partially transmitted asset is still retained even without a playback. */
    boolean pinned(AnimationAsset asset) {
        return peers.values().stream().anyMatch(peer -> peer.partial == asset);
    }

    boolean verified(UUID viewer,String hash) { Peer peer=peers.get(viewer);return peer!=null&&peer.verified.contains(hash); }

    boolean deliver(UUID viewer, AnimationAsset asset) {
        expireTransfers();
        Peer peer = peers.get(viewer);
        if (peer == null || !supports(viewer, asset.clip)) return false;
        SentAsset sent = peer.assets.get(asset.hash);
        if (peer.verified.contains(asset.hash)) return true;
        if (sent != null && (sent.attempts >= ASSET_ATTEMPTS || clock.getAsLong() < sent.retryAt))
            return false;
        if (peer.partial == null) {
            peer.partial = asset;
            peer.partialProgress = clock.getAsLong();
            peer.attempt = sent == null ? 1 : sent.attempts + 1;
        }
        // Finish one contiguous transfer per viewer. Even if its playback ended, the next request
        // can advance this partial asset and release the transfer slot.
        AnimationAsset current = peer.partial;
        int total = AnimationWire.count(current.data.length);
        if(dispatch!=null){
            if(peer.pending!=null||peer.scene!=null||peer.index>=total||peer.chunks<=0||chunks<=0)return false;
            int first=peer.index,limit=Math.min(4,Math.min(peer.chunks,Math.min(chunks,total-first)));
            List<Chunk> batch=new ArrayList<>();for(int i=0;i<limit;i++){int index=first+i,offset=index*CHUNK_BYTES;batch.add(new Chunk(current.hash,current.data.length,index,Arrays.copyOfRange(current.data,offset,Math.min(current.data.length,offset+CHUNK_BYTES))));}
            int admitted=submitFragments(viewer,peer,batch,(offset,at)->{
                if(peer.partial!=current||peer.index!=first+offset)throw new IllegalStateException("asset completion order changed");
                peer.index++;peer.partialProgress=at;if(peer.index==total)completeAsset(peer,current,at);
            },why->{});
            peer.chunks-=admitted;chunks-=admitted;return false;
        }
        while (peer.index < total && peer.chunks > 0 && chunks > 0) {
            int offset = peer.index * CHUNK_BYTES;
            byte[] part =
                    Arrays.copyOfRange(
                            current.data,
                            offset,
                            Math.min(current.data.length, offset + CHUNK_BYTES));
            if (!transmit(viewer, new Chunk(current.hash, current.data.length, peer.index, part)))
                return false;
            peer.index++;
            peer.partialProgress = clock.getAsLong();
            peer.chunks--;
            chunks--;
        }
        if (peer.index < total) return false;
        completeAsset(peer,current,clock.getAsLong());
        return false; // The client must decode and acknowledge before use.
    }
    private void completeAsset(Peer peer,AnimationAsset current,long dispatchedAt){
        SentAsset replaced = peer.assets.remove(current.hash);
        if (replaced != null) peer.bytes -= replaced.size;
        int cacheLimit = peer.schema >= 3 ? MAX_CLIPS : 64;
        while (peer.assets.size() >= cacheLimit
                || peer.bytes + current.data.length > ASSET_BUDGET) {
            var oldest = peer.assets.entrySet().iterator();
            var removed = oldest.next();
            peer.bytes -= removed.getValue().size;
            peer.verified.remove(removed.getKey());
            oldest.remove();
        }
        peer.assets.put(
                current.hash,
                new SentAsset(
                        current.data.length, dispatchedAt + ASSET_ACK_TIMEOUT, peer.attempt));
        peer.bytes += current.data.length;
        peer.partial = null;
        peer.index = 0;
    }

}
