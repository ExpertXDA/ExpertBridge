package dev.expertbridge.core;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/** Per-player traffic limits and ordered snapshot fragments for the server UI. */
final class UiOutboundQueue {
    private static final int CHUNK_BYTES = 24_576;
    private static final int MAX_QUEUED_SNAPSHOTS = 2;
    private static final int BURST_BYTES = 256 * 1024;
    private static final double BYTES_PER_MS = 65_536.0 / 1000;
    private static final int INVENTORY_OPEN_BURST = 20;

    private static final class Snapshot {
        final UUID session;
        final long epoch;
        final long revision;
        byte[] bytes; final int size; UiWire.Snapshot logical;int logicalSchema;
        final int chunkCount;
        int part; boolean dispatching; OutboundPreparation.Ticket<byte[]> ticket; int reservedPart;

        Snapshot(UUID session, long epoch, long revision, byte[] bytes) {
            this.session = session;
            this.epoch = epoch;
            this.revision = revision;
            this.bytes = bytes;this.size=bytes.length;
            chunkCount = (bytes.length + CHUNK_BYTES - 1) / CHUNK_BYTES;
        }

        Snapshot(UiWire.Snapshot logical,int size,int schema){this.logicalSchema=schema;this.session=logical.session();this.epoch=logical.epoch();this.revision=logical.revision();this.logical=logical;this.size=size;chunkCount=(size+CHUNK_BYTES-1)/CHUNK_BYTES;}
        boolean unsent(UUID candidate) {
            return session.equals(candidate) && part == 0 && !dispatching;
        }
    }

    private static final class Budget {
        boolean failed;
        double tokens = BURST_BYTES;
        double inventoryTokens = INVENTORY_OPEN_BURST;
        long lastTransfer;
        long lastInventoryOpen;
        final ArrayDeque<Snapshot> queue = new ArrayDeque<>();

        Budget(long now) {
            lastTransfer = now;
            lastInventoryOpen = now;
        }
    }

    private final Map<UUID, Budget> budgets = new java.util.LinkedHashMap<>();
    private ProtectedDispatch protectedDispatch;
    void protectedDispatch(ProtectedDispatch dispatch){if(!budgets.isEmpty())throw new IllegalStateException("Configure dispatch before viewers");protectedDispatch=java.util.Objects.requireNonNull(dispatch);}
    private final OutboundPreparation preparation; private boolean closed,ticking; private int rotation; private long queuedBytes; private static final long MAX_QUEUED_BYTES=16L*1024*1024;
    private final LongSupplier clock;
    private final Predicate<UUID> supported;
    private final ToLongFunction<UUID> epoch;
    private final BiConsumer<UUID, byte[]> sender;

    UiOutboundQueue(
            LongSupplier clock,
            Predicate<UUID> supported,
            ToLongFunction<UUID> epoch,
            BiConsumer<UUID, byte[]> sender) {
        this(clock,supported,epoch,sender,null);
    }
    UiOutboundQueue(LongSupplier clock,Predicate<UUID> supported,ToLongFunction<UUID> epoch,BiConsumer<UUID,byte[]> sender,OutboundPreparation preparation){
        this.preparation=preparation;
        this.clock = clock;
        this.supported = supported;
        this.epoch = epoch;
        this.sender = sender;
    }

    boolean inventoryOpenAllowed(UUID player) {
        Budget budget = budget(player);
        long now = clock.getAsLong();
        budget.inventoryTokens =
                Math.min(
                        INVENTORY_OPEN_BURST,
                        budget.inventoryTokens
                                + Math.max(0, now - budget.lastInventoryOpen) / 100.0);
        budget.lastInventoryOpen = now;
        if (budget.inventoryTokens < 1) return false;
        budget.inventoryTokens--;
        return true;
    }

    boolean canQueue(UUID player, UUID session) {
        if(closed)return false;
        Budget budget = budgets.get(player);
        if(budget!=null&&budget.failed)return false;
        return budget == null
                || budget.queue.size() < MAX_QUEUED_SNAPSHOTS
                || budget.queue.stream().anyMatch(snapshot -> snapshot.unsent(session));
    }

    void enqueue(UUID player, UUID session, LongSupplier revision, byte[] bytes) {
        if(closed)throw new IllegalStateException("UI preparation closed");
        if(bytes.length<1||bytes.length>UiWire.MAX_BYTES)throw new IllegalArgumentException("UI snapshot size");
        Budget budget=budget(player);if(budget.failed)throw new IllegalStateException("UI outbound failed; reconnect required");
        var old=budget.queue.stream().filter(x->x.unsent(session)).toList();
        if(budget.queue.size()-old.size()>=MAX_QUEUED_SNAPSHOTS)throw new IllegalStateException("UI outbound queue full");
        long removed=old.stream().mapToLong(x->x.size).sum();
        if(preparation!=null&&bytes.length>MAX_QUEUED_BYTES-queuedBytes+removed)throw new IllegalStateException("UI outbound global memory limit");
        long e=epoch.applyAsLong(player),r=revision.getAsLong();
        if(budgets.get(player)!=budget||budget.failed||closed||!canQueue(player,session,bytes.length))throw new IllegalStateException("UI owner changed during admission");
        old=budget.queue.stream().filter(x->x.unsent(session)).toList();
        Snapshot next=new Snapshot(session,e,r,preparation==null?bytes:bytes.clone());
        for(var x:old)remove(budget,x);budget.queue.add(next);queuedBytes+=next.size;
    }
    boolean async(){return preparation!=null;}
    boolean canQueue(UUID player,UUID session,int size){if(!canQueue(player,session))return false;var b=budgets.get(player);long removable=b==null?0:b.queue.stream().filter(x->x.unsent(session)).mapToLong(x->x.size).sum();return preparation==null||size<=MAX_QUEUED_BYTES-queuedBytes+removable;}
    void enqueueSnapshot(UUID player,UiWire.Snapshot logical,int size){enqueueSnapshot(player,logical,size,logical.document().schema());}
    void enqueueSnapshot(UUID player,UiWire.Snapshot logical,int size,int schema){
        if(preparation==null)throw new IllegalStateException("async snapshot disabled");
        if(size<1||size>UiWire.MAX_BYTES||!canQueue(player,logical.session(),size))throw new IllegalStateException("UI outbound admission");
        var b=budget(player);if(logical.epoch()!=epoch.applyAsLong(player)||budgets.get(player)!=b||!canQueue(player,logical.session(),size))throw new IllegalStateException("UI epoch/admission changed");
        var next=new Snapshot(logical,size,schema);for(var old:java.util.List.copyOf(b.queue))if(old.unsent(logical.session()))remove(b,old);b.queue.add(next);queuedBytes+=size;
    }
    private void remove(Budget b,Snapshot s){if(b.queue.remove(s)){queuedBytes-=s.size;if(preparation!=null)preparation.cancel(s.ticket);}}
    void cancel(UUID player,UUID session){var b=budgets.get(player);if(b!=null)for(var s:java.util.List.copyOf(b.queue))if(s.session.equals(session))remove(b,s);}
    private void clearBudget(Budget b){for(var s:java.util.List.copyOf(b.queue))remove(b,s);}
    void clear(UUID player){var b=budgets.get(player);if(b!=null)clearBudget(b);}
    void disconnect(UUID player){clear(player);budgets.remove(player);}
    void closePreparation(){closed=true;for(var p:java.util.List.copyOf(budgets.keySet()))clear(p);if(preparation!=null)preparation.reap();}
    long queuedBytes(){return queuedBytes;}
    private boolean current(UUID p,Budget b,Snapshot s){return !closed&&!b.failed&&budgets.get(p)==b&&b.queue.peek()==s;}
    private void asyncTick(){
        if(ticking)throw new IllegalStateException("Reentrant UI drain");ticking=true;
        try{preparation.reap();long now=clock.getAsLong();var players=new java.util.ArrayList<>(budgets.keySet());if(players.isEmpty())return;
            int start=Math.floorMod(rotation,players.size()),frames=0,bytes=0;
            for(int i=0;i<players.size()&&frames<64&&bytes<1024*1024;i++){
                rotation=(start+i+1)%players.size();UUID player=players.get((start+i)%players.size());Budget b=budgets.get(player);if(b==null||b.failed)continue;
                b.tokens=Math.min(BURST_BYTES,b.tokens+Math.max(0,now-b.lastTransfer)*BYTES_PER_MS);b.lastTransfer=now;
                Snapshot s=b.queue.peek();if(s==null||s.dispatching)continue;
                boolean allowed=supported.test(player);if(!current(player,b,s))continue;if(!allowed){clear(player);continue;}
                long actualEpoch=epoch.applyAsLong(player);if(!current(player,b,s))continue;if(actualEpoch!=s.epoch){clear(player);continue;}
                if(s.bytes==null){
                    if(s.ticket==null){UiWire.Snapshot logical=s.logical;int size=s.size,schema=s.logicalSchema;s.ticket=preparation.submit(player,Math.addExact(65536L,8L*size),size,()->UiWire.encode(logical,schema),result->result.length);}
                    if(s.ticket==null)continue;byte[] encoded;
                    try{encoded=preparation.peek(s.ticket);}catch(RuntimeException failure){b.failed=true;clearBudget(b);throw failure;}
                    if(encoded==null)continue;if(encoded.length!=s.size){b.failed=true;clearBudget(b);throw new IllegalStateException("UI exact size diverged");}
                    s.bytes=encoded;s.logical=null;preparation.release(s.ticket);s.ticket=null;
                }
                if(s.ticket==null){byte[] input=s.bytes;UUID session=s.session;long e=s.epoch,r=s.revision;int part=s.part,count=s.chunkCount;s.reservedPart=part;
                    s.ticket=preparation.submit(player,input.length,Wire.MAX_BYTES,()->Wire.encode(new Wire.UiChunk(e,session,r,part,count,Arrays.copyOfRange(input,part*24576,Math.min(input.length,(part+1)*24576)))),result->result.length);
                }
                if(s.ticket==null)continue;byte[] frame;
                try{frame=preparation.peek(s.ticket);}catch(RuntimeException failure){b.failed=true;clearBudget(b);throw failure;}
                if(frame==null||frame.length>b.tokens||frame.length>1024*1024-bytes)continue;
                // No worker callback, no crypto, no platform API between final identity fence and sender.
                if(!current(player,b,s)||s.reservedPart!=s.part)continue;
                s.dispatching=true;
                if(protectedDispatch!=null){
                    final var reserved=s.ticket;final int part=s.part,cost=frame.length;
                    try{boolean accepted=protectedDispatch.submit(player,frame,at->{if(!current(player,b,s)||s.ticket!=reserved||s.part!=part)return;s.dispatching=false;b.tokens-=cost;preparation.release(reserved);s.ticket=null;s.part++;if(s.part==s.chunkCount)remove(b,s);},why->{if(current(player,b,s)&&s.ticket==reserved){s.dispatching=false;b.failed=true;clearBudget(b);}});
                        if(accepted){frames++;bytes+=cost;}else if(current(player,b,s)&&s.ticket==reserved)s.dispatching=false;
                    }catch(RuntimeException|Error failure){if(current(player,b,s)&&s.ticket==reserved){s.dispatching=false;b.failed=true;clearBudget(b);}throw failure;}
                    continue;
                }
                try{sender.accept(player,frame);}catch(RuntimeException|Error failure){b.failed=true;clearBudget(b);throw failure;}finally{s.dispatching=false;}
                frames++;bytes+=frame.length;
                if(!current(player,b,s))continue;
                b.tokens-=frame.length;preparation.release(s.ticket);s.ticket=null;s.part++;
                if(s.part==s.chunkCount)remove(b,s);
            }
        }finally{ticking=false;}
    }

    void tick() {
        if(closed)return;if(preparation!=null){asyncTick();return;}
        long now = clock.getAsLong();
        for (var entry : budgets.entrySet()) {
            UUID player = entry.getKey();
            Budget budget = entry.getValue();
            budget.tokens =
                    Math.min(
                            BURST_BYTES,
                            budget.tokens + Math.max(0, now - budget.lastTransfer) * BYTES_PER_MS);
            budget.lastTransfer = now;
            if (supported.test(player)) flush(player, budget);
        }
    }

    private void flush(UUID player, Budget budget) {
        while (!budget.queue.isEmpty()) {
            var snapshot = budget.queue.peek();
            int start = snapshot.part * CHUNK_BYTES;
            int end = Math.min(snapshot.bytes.length, start + CHUNK_BYTES);
            if (end - start + 37 > budget.tokens) break;
            byte[] frame =
                    Wire.encode(
                            new Wire.UiChunk(
                                    snapshot.epoch,
                                    snapshot.session,
                                    snapshot.revision,
                                    snapshot.part,
                                    snapshot.chunkCount,
                                    Arrays.copyOfRange(snapshot.bytes, start, end)));
            budget.tokens -= frame.length;
            sender.accept(player, frame);
            if (++snapshot.part == snapshot.chunkCount) remove(budget,snapshot);
        }
    }

    private Budget budget(UUID player) {
        return budgets.computeIfAbsent(player, key -> new Budget(clock.getAsLong()));
    }
}
