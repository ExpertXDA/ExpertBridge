package dev.expertbridge.core;
import dev.expertbridge.api.*;import java.util.*;import java.util.function.*;
public final class ServerActionPicks implements ActionPicks {
 private final Thread thread=Thread.currentThread();private final Predicate<UUID> active;private final Predicate<ActionId> registered;private final BiConsumer<UUID,byte[]> send;private final Map<UUID,Long> epochs=new HashMap<>();private final Set<ActionId> required=new HashSet<>();
 public ServerActionPicks(Predicate<UUID> active,Predicate<ActionId> registered,BiConsumer<UUID,byte[]> send){this.active=active;this.registered=registered;this.send=send;}
 private void check(){if(Thread.currentThread()!=thread)throw new IllegalStateException("Action pick thread");}
 private void configure(UUID viewer){Long epoch=epochs.get(viewer);if(epoch!=null&&active.test(viewer))send.accept(viewer,Wire.encode(new Wire.ActionPickData(ActionPickWire.encode(new ActionPickWire.Configure(epoch,required)))));}
 public void require(ActionId action){check();Objects.requireNonNull(action);if(!registered.test(action))throw new IllegalArgumentException("Registered PRESS action required");if(!required.contains(action)&&required.size()>=64)throw new IllegalStateException("Pick action bound");if(required.add(action))for(UUID v:List.copyOf(epochs.keySet()))configure(v);}
 public void release(ActionId action){check();if(required.remove(action))for(UUID v:List.copyOf(epochs.keySet()))configure(v);}
 public boolean supported(UUID v){check();return active.test(v)&&epochs.containsKey(v);}
 public void negotiate(UUID v,long epoch,int version){check();epochs.remove(v);if(active.test(v)&&version==VERSION){epochs.put(v,epoch);configure(v);}}
 public void disconnect(UUID v){check();epochs.remove(v);}
 /** Same input validation still runs afterwards; this only enforces requested context shape. */
 public boolean accepts(UUID v,Wire.Input input,ActionPick pick){check();boolean requested=input.type()==EventType.PRESS&&required.contains(input.action());if(pick==null)return !requested;return requested&&supported(v)&&input.epoch()==epochs.get(v);}
}
