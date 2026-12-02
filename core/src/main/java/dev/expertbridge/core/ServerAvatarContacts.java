package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;
/** One grant per local actor. Profile ownership, current consent and epoch are rechecked on every use. */
public final class ServerAvatarContacts implements AvatarContacts {
 @FunctionalInterface public interface OwnedBinding {boolean ready(UUID viewer,UUID token,UUID actor,ActionId owner,String hash,long minRevision);}
 private final Thread thread=Thread.currentThread();private final Predicate<UUID> active;private final BiConsumer<UUID,byte[]> send;
 private final LongSupplier clock;private final Consumer<RuntimeException> errors;private final OwnedBinding bindings;
 private final Map<UUID,Long> epochs=new HashMap<>();private final Map<UUID,Live> live=new HashMap<>();
 private record Listener(ActionId owner,Consumer<Intent> consumer){}
 private final List<Listener> listeners=new ArrayList<>();
 private static final class Live {UUID viewer;Grant grant;BooleanSupplier authorized;long expires,sequence,frame=-1,window;int count;boolean releasing;}
 public ServerAvatarContacts(Predicate<UUID> active,BiConsumer<UUID,byte[]> send,LongSupplier clock,Consumer<RuntimeException> errors,OwnedBinding bindings){this.active=Objects.requireNonNull(active);this.send=Objects.requireNonNull(send);this.clock=Objects.requireNonNull(clock);this.errors=Objects.requireNonNull(errors);this.bindings=Objects.requireNonNull(bindings);}
 private void check(){if(Thread.currentThread()!=thread)throw new IllegalStateException("Contact server thread");}
 private void emit(UUID viewer,AvatarContactWire.Message message){send.accept(viewer,Wire.encode(new Wire.AvatarContactData(AvatarContactWire.encode(message))));}
 public void negotiate(UUID viewer,long epoch,int version){check();if(!active.test(viewer)||version!=VERSION){disconnect(viewer);return;}Long old=epochs.get(viewer);if(old!=null&&old!=epoch)disconnect(viewer);epochs.put(viewer,epoch);}
 public boolean supported(UUID viewer){check();return active.test(viewer)&&epochs.containsKey(viewer);}
 private Live find(UUID viewer,UUID token){Live state=live.get(token);return state!=null&&state.viewer.equals(viewer)?state:null;}
 private boolean owned(UUID viewer,ActionId owner,BindingRef b){return bindings.ready(viewer,b.token(),b.actor(),owner,b.hash(),b.revision());}
 private boolean valid(UUID viewer,Live state){
  if(!supported(viewer)||clock.getAsLong()>=state.expires||!owned(viewer,state.grant.owner(),state.grant.actor())||!owned(viewer,state.grant.owner(),state.grant.target()))return false;
  try{return state.authorized.getAsBoolean();}catch(RuntimeException failure){errors.accept(failure);return false;}
 }
 public UUID start(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,float range,int lease,BooleanSupplier authorized){return start(viewer,owner,scene,actor,target,point,InputPolicy.SOURCE,range,lease,authorized);}
 public UUID start(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,InputPolicy input,float range,int lease,BooleanSupplier authorized){return create(viewer,owner,scene,actor,target,point,input,Snapshot.ZERO,true,range,lease,authorized);}
 public UUID start(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,InputPolicy input,Snapshot snapshot,float range,int lease,BooleanSupplier authorized){return create(viewer,owner,scene,actor,target,point,input,snapshot,true,range,lease,authorized);}
 public UUID observe(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,InputPolicy input,Snapshot snapshot,float range,int lease,BooleanSupplier authorized){return create(viewer,owner,scene,actor,target,point,input,snapshot,false,range,lease,authorized);}
 private UUID create(UUID viewer,ActionId owner,UUID scene,BindingRef actor,BindingRef target,Point point,InputPolicy input,Snapshot snapshot,boolean inputEnabled,float range,int lease,BooleanSupplier authorized){check();Objects.requireNonNull(viewer);Objects.requireNonNull(authorized);
  Grant grant=new Grant(UUID.randomUUID(),scene,owner,actor,target,1,lease,range,point,input,inputEnabled,snapshot);
  if(inputEnabled&&!viewer.equals(actor.actor()))throw new IllegalArgumentException("Contact viewer must be the controlled actor");
  Live prior=null;int count=0;for(Live item:live.values())if(item.viewer.equals(viewer)){count++;Grant g=item.grant;boolean overlap=g.actor().actor().equals(actor.actor())||g.actor().actor().equals(target.actor())||g.target().actor().equals(actor.actor())||g.target().actor().equals(target.actor())||inputEnabled&&g.inputEnabled();if(overlap){if(!g.owner().equals(owner)||prior!=null)throw new IllegalStateException("Contact actor belongs to another owner");prior=item;}}
  if(prior==null&&(count>=16||live.size()>=4096))throw new IllegalStateException("Contact grant budget");
  Live state=new Live();state.viewer=viewer;state.grant=grant;state.authorized=authorized;state.expires=clock.getAsLong()+lease;
  if(!valid(viewer,state))throw new IllegalStateException("Contact requires active consent and owned ready profiles");
  if(prior!=null)stop(viewer,prior.grant.token());live.put(grant.token(),state);emit(viewer,new AvatarContactWire.Set(epochs.get(viewer),grant));return grant.token();
 }
 public boolean state(UUID viewer,UUID token,Snapshot snapshot){check();Objects.requireNonNull(snapshot);Live state=find(viewer,token);if(state==null||state.grant.inputEnabled()||state.releasing||!state.grant.token().equals(token))return false;if(!valid(viewer,state)){stop(viewer,token);return false;}Grant g=state.grant;if(snapshot.sequence()<=g.snapshot().sequence())return false;state.grant=new Grant(g.token(),g.scene(),g.owner(),g.actor(),g.target(),g.revision(),g.leaseMillis(),g.range(),g.point(),g.input(),false,snapshot);emit(viewer,new AvatarContactWire.State(epochs.get(viewer),token,snapshot));return true;}
 public boolean update(UUID viewer,UUID token,Point point,int lease){check();Objects.requireNonNull(point);AvatarContacts.lease(lease);Live state=find(viewer,token);if(state==null||state.releasing||!state.grant.token().equals(token))return false;
  if(!valid(viewer,state)){stop(viewer,token);return false;}Grant g=state.grant;
  state.grant=new Grant(g.token(),g.scene(),g.owner(),g.actor(),g.target(),Math.addExact(g.revision(),1),lease,g.range(),point,g.input(),g.inputEnabled(),g.snapshot());state.expires=clock.getAsLong()+lease;emit(viewer,new AvatarContactWire.Set(epochs.get(viewer),state.grant));return true;
 }
 public boolean release(UUID viewer,UUID token){check();Live state=find(viewer,token);if(state==null||state.releasing||!state.grant.token().equals(token))return false;if(!valid(viewer,state)){stop(viewer,token);return false;}state.releasing=true;state.expires=clock.getAsLong()+1000;emit(viewer,new AvatarContactWire.Release(epochs.get(viewer),token));return true;}
 public void stop(UUID viewer,UUID token){check();Live state=find(viewer,token);if(state==null||!state.grant.token().equals(token))return;live.remove(token);Long epoch=epochs.get(viewer);if(epoch!=null)emit(viewer,new AvatarContactWire.Stop(epoch,token));}
 public void stopOwner(ActionId owner){check();Objects.requireNonNull(owner);for(Live state:List.copyOf(live.values()))if(state.grant.owner().equals(owner))stop(state.viewer,state.grant.token());}
 public void disconnect(UUID viewer){check();for(Live state:List.copyOf(live.values()))if(state.viewer.equals(viewer))stop(viewer,state.grant.token());epochs.remove(viewer);}
 public void tick(){check();for(Live state:List.copyOf(live.values()))if(!valid(state.viewer,state))stop(state.viewer,state.grant.token());}
 public void receive(UUID viewer,AvatarContactWire.Intent packet){check();Live state=find(viewer,packet.token());if(state==null||!state.grant.inputEnabled()||!viewer.equals(state.grant.actor().actor()))return;
  if(!valid(viewer,state)){stop(viewer,state.grant.token());return;}
  if(packet.epoch()!=epochs.get(viewer)||!packet.token().equals(state.grant.token())||packet.sequence()<=state.sequence||packet.frame()<state.frame)return;
  state.sequence=packet.sequence();state.frame=packet.frame();long now=clock.getAsLong();if(now-state.window>=1000){state.window=now;state.count=0;}if(state.count++>=40)return;
  Grant g=state.grant;Intent event=new Intent(viewer,g.token(),g.scene(),g.owner(),packet.sequence(),packet.frame(),packet.x(),packet.y(),packet.weight(),packet.pressureFade(),packet.pressure(),packet.heldFlags());
  for(Listener listener:List.copyOf(listeners))if(listener.owner.equals(g.owner())){try{listener.consumer.accept(event);}catch(RuntimeException e){errors.accept(e);}}
 }
 public Subscription onIntent(ActionId owner,Consumer<Intent> listener){check();Listener entry=new Listener(Objects.requireNonNull(owner),Objects.requireNonNull(listener));listeners.add(entry);return ()->{check();listeners.remove(entry);};}
}
