package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;
/** Main-thread actor authority. Staging is server-side only; VERSION3 wire is unchanged. */
public final class ServerActorControl implements ActorControl {
 public interface Authority {boolean owns(UUID viewer,ActionId owner,ActorControl.Reference reference);}
 public interface PeerAuthority {boolean owns(UUID viewer,ActionId owner,UUID scene);}
 private final Thread thread=Thread.currentThread();private final Predicate<UUID> active;private final BiConsumer<UUID,byte[]> send;private final LongSupplier clock;private final Authority authority;private final PeerAuthority peerAuthority;
 private final Map<UUID,Long> epochs=new HashMap<>(),sequences=new HashMap<>();private final Map<UUID,State> states=new HashMap<>();
 private record FreezePeer(long epoch,UUID offer,boolean acknowledged){}
 private final Map<UUID,FreezePeer> freezePeers=new HashMap<>();
 private final Map<UUID,FreezePeer> syncPeers=new HashMap<>(),syncNoclipPeers=new HashMap<>();
 // A conservative continuation fence: even unrelated reentrant mutation invalidates this operation.
 private long mutation;
 private static final class State {final UUID token=UUID.randomUUID();ActionId owner;UUID scene;Trajectory trajectory;long sequence,expires,ack;boolean preparing;float preparationScale;}
 public ServerActorControl(Predicate<UUID> active,BiConsumer<UUID,byte[]> send,LongSupplier clock,Authority authority){this(active,send,clock,authority,(v,o,s)->false);}
 public ServerActorControl(Predicate<UUID> active,BiConsumer<UUID,byte[]> send,LongSupplier clock,Authority authority,PeerAuthority peerAuthority){this.active=Objects.requireNonNull(active);this.send=Objects.requireNonNull(send);this.clock=Objects.requireNonNull(clock);this.authority=Objects.requireNonNull(authority);this.peerAuthority=Objects.requireNonNull(peerAuthority);}
 private void check(){if(Thread.currentThread()!=thread)throw new IllegalStateException("ActorControl thread");}
 private void emit(UUID player,ActorControlWire.Message packet){send.accept(player,Wire.encode(new Wire.ActorControlData(ActorControlWire.encode(packet))));}
 private long next(UUID player){long n=Math.addExact(sequences.getOrDefault(player,0L),1L);sequences.put(player,n);return n;}
 private boolean unchanged(long stamp,UUID player,State state,Long epoch){return mutation==stamp&&states.get(player)==state&&Objects.equals(epochs.get(player),epoch);}
 private void arguments(Trajectory t,int lease){Objects.requireNonNull(t);if(lease<50||lease>30000)throw new IllegalArgumentException("Actor lease50..30000");}
 /** Each injected callback is followed by a continuation fence, before another effect. */
 private boolean authorized(long stamp,UUID player,State s,Long epoch,ActionId owner,UUID scene,Trajectory t){
  if(epoch==null||!unchanged(stamp,player,s,epoch))return false;
  boolean enabled=active.test(player);if(!enabled||!unchanged(stamp,player,s,epoch))return false;
  boolean owns=authority.owns(player,owner,t.reference());if(!owns||!unchanged(stamp,player,s,epoch))return false;
  if(t.mode()!=RootMode.PEER_SYNC&&t.mode()!=RootMode.PEER_SYNC_NOCLIP)return true;boolean peer=peerAuthority.owns(player,owner,scene);return peer&&unchanged(stamp,player,s,epoch);
 }
 public void negotiate(UUID player,long epoch,int version){check();long stamp=mutation;boolean enabled=active.test(player);if(!enabled||mutation!=stamp||version!=VERSION)return;Long old=epochs.put(player,epoch);if(old==null||old.longValue()!=epoch){freezePeers.remove(player);syncPeers.remove(player);syncNoclipPeers.remove(player);mutation++;if(old!=null){states.remove(player);sequences.remove(player);}}}
 public boolean supported(UUID player){check();long stamp=mutation;Long epoch=epochs.get(player);boolean enabled=active.test(player);return enabled&&epoch!=null&&mutation==stamp&&Objects.equals(epochs.get(player),epoch);}
 public boolean inputFreezeSupported(UUID player){check();Long epoch=epochs.get(player);FreezePeer p=freezePeers.get(player);return epoch!=null&&p!=null&&p.epoch==epoch&&p.acknowledged&&supported(player)&&Objects.equals(epochs.get(player),epoch)&&freezePeers.get(player)==p;}
 public boolean peerSyncSupported(UUID player){check();Long epoch=epochs.get(player);FreezePeer p=syncPeers.get(player);return epoch!=null&&p!=null&&p.epoch==epoch&&p.acknowledged&&supported(player)&&Objects.equals(epochs.get(player),epoch)&&syncPeers.get(player)==p;}
 public boolean peerSyncNoclipSupported(UUID player){check();Long epoch=epochs.get(player);FreezePeer p=syncNoclipPeers.get(player);return epoch!=null&&p!=null&&p.epoch==epoch&&p.acknowledged&&supported(player)&&Objects.equals(epochs.get(player),epoch)&&syncNoclipPeers.get(player)==p;}
 public void offerInputFreeze(UUID player,long epoch){check();Long expected=epochs.get(player);if(expected==null||expected!=epoch||!supported(player)||!Objects.equals(epochs.get(player),expected)||freezePeers.containsKey(player))return;FreezePeer offered=new FreezePeer(epoch,UUID.randomUUID(),false);freezePeers.put(player,offered);try{emit(player,new ActorControlWire.Features(epoch,ActorControlWire.INPUT_FREEZE_OFFER));}catch(RuntimeException|Error failure){FreezePeer current=freezePeers.get(player);if(current!=null&&current.offer.equals(offered.offer))freezePeers.remove(player,current);throw failure;}}
 public void offerPeerSync(UUID player,long epoch){check();Long expected=epochs.get(player);if(expected==null||expected!=epoch||!supported(player)||!Objects.equals(epochs.get(player),expected)||syncPeers.containsKey(player))return;FreezePeer offered=new FreezePeer(epoch,UUID.randomUUID(),false);syncPeers.put(player,offered);try{emit(player,new ActorControlWire.Features(epoch,ActorControlWire.PEER_SYNC_OFFER));}catch(RuntimeException|Error failure){FreezePeer current=syncPeers.get(player);if(current!=null&&current.offer.equals(offered.offer))syncPeers.remove(player,current);throw failure;}}
 public void offerPeerSyncNoclip(UUID player,long epoch){check();Long expected=epochs.get(player);if(expected==null||expected!=epoch||!supported(player)||!Objects.equals(epochs.get(player),expected)||syncNoclipPeers.containsKey(player))return;FreezePeer offered=new FreezePeer(epoch,UUID.randomUUID(),false);syncNoclipPeers.put(player,offered);try{emit(player,new ActorControlWire.Features(epoch,ActorControlWire.PEER_SYNC_NOCLIP_OFFER));}catch(RuntimeException|Error failure){FreezePeer current=syncNoclipPeers.get(player);if(current!=null&&current.offer.equals(offered.offer))syncNoclipPeers.remove(player,current);throw failure;}}
 public boolean consumeInputFreezeFeatures(UUID player,long epoch,ActorControlWire.Features message){check();int version=message.version();boolean freeze=version==ActorControlWire.INPUT_FREEZE_OFFER||version==ActorControlWire.INPUT_FREEZE_ACK,sync=version==ActorControlWire.PEER_SYNC_OFFER||version==ActorControlWire.PEER_SYNC_ACK,noclip=version==ActorControlWire.PEER_SYNC_NOCLIP_OFFER||version==ActorControlWire.PEER_SYNC_NOCLIP_ACK;if(!freeze&&!sync&&!noclip)return false;var peers=freeze?freezePeers:sync?syncPeers:syncNoclipPeers;int ack=freeze?ActorControlWire.INPUT_FREEZE_ACK:sync?ActorControlWire.PEER_SYNC_ACK:ActorControlWire.PEER_SYNC_NOCLIP_ACK;Long expected=epochs.get(player);FreezePeer p=peers.get(player);if(version==ack&&message.epoch()==epoch&&expected!=null&&expected==epoch&&p!=null&&p.epoch==epoch&&supported(player)&&Objects.equals(epochs.get(player),expected)&&peers.get(player)==p)peers.put(player,new FreezePeer(epoch,p.offer,true));return true;}
 public boolean sourceReady(UUID player,ActionId owner,Reference reference){
  check();Objects.requireNonNull(player);Objects.requireNonNull(owner);Objects.requireNonNull(reference);
  long stamp=mutation;State selected=states.get(player);Long epoch=epochs.get(player);
  if(epoch==null)return false;
  boolean enabled=active.test(player);if(!enabled||!unchanged(stamp,player,selected,epoch))return false;
  boolean owns=authority.owns(player,owner,reference);
  return owns&&unchanged(stamp,player,selected,epoch);
 }
 public boolean stagingSupported(UUID player){return supported(player);}
 public UUID start(UUID player,ActionId owner,UUID scene,Trajectory trajectory,int lease){return create(player,owner,scene,trajectory,lease,false,1);}
 public UUID prepare(UUID player,ActionId owner,UUID scene,Trajectory desired,float preparationScale,int lease){check();Objects.requireNonNull(desired);new Trajectory(desired.reference(),desired.origin(),RootMode.INPUT_SCALE,preparationScale);return create(player,owner,scene,desired,lease,true,preparationScale);}
 private UUID create(UUID player,ActionId owner,UUID scene,Trajectory trajectory,int lease,boolean preparing,float scale){
  check();Objects.requireNonNull(player);Objects.requireNonNull(owner);Objects.requireNonNull(scene);arguments(trajectory,lease);
  if(trajectory.mode()==RootMode.INPUT_FREEZE&&!inputFreezeSupported(player))throw new UnsupportedOperationException("Input freeze is not negotiated");
  if(trajectory.mode()==RootMode.PEER_SYNC&&!peerSyncSupported(player))throw new UnsupportedOperationException("Server peer sync is not negotiated");
  if(trajectory.mode()==RootMode.PEER_SYNC_NOCLIP&&!peerSyncNoclipSupported(player))throw new UnsupportedOperationException("Server peer sync with physics lease is not negotiated");
  State old=states.get(player);Long epoch=epochs.get(player);long stamp=mutation;
  if(preparing&&old!=null)throw new IllegalStateException("Preparation requires an unowned actor");
  if(old!=null&&!old.owner.equals(owner))throw new IllegalStateException("Actor owned by another plugin");
  if(!authorized(stamp,player,old,epoch,owner,scene,trajectory))throw new IllegalStateException("Actor/animation owner or current client consent missing or changed");
  if(old!=null){long beforeStop=mutation;stop(player,old.token);old=null;if(mutation!=beforeStop+1||states.containsKey(player)||!Objects.equals(epochs.get(player),epoch))throw new IllegalStateException("Actor changed during replacement");}
  // Replacement Stop can reenter. Recheck authority after it, never trusting the old answer.
  stamp=mutation;if(!authorized(stamp,player,null,epoch,owner,scene,trajectory))throw new IllegalStateException("Actor changed during admission");
  long now=clock.getAsLong();if(!unchanged(stamp,player,null,epoch))throw new IllegalStateException("Actor clock callback changed admission");
  State s=new State();s.owner=owner;s.scene=scene;s.trajectory=trajectory;s.preparing=preparing;s.preparationScale=scale;s.expires=Math.addExact(now,lease);states.put(player,s);mutation++;
  if(!publish(player,s,trajectory,lease,false))throw new IllegalStateException("Actor initial publication failed");return s.token;
 }
 public boolean update(UUID player,UUID token,Trajectory trajectory,int lease){check();State s=states.get(player);return s!=null&&s.token.equals(token)&&publish(player,s,trajectory,lease,false);}
 public boolean preparationReady(UUID player,UUID token){check();State s=states.get(player);return s!=null&&s.preparing&&acknowledged(player,s,token,true);}
 public boolean activatePrepared(UUID player,UUID token,int lease){check();State s=states.get(player);return s!=null&&s.token.equals(token)&&s.preparing&&publish(player,s,s.trajectory,lease,true);}
 private boolean publish(UUID player,State s,Trajectory trajectory,int lease,boolean activating){
  arguments(trajectory,lease);if(trajectory.mode()==RootMode.INPUT_FREEZE&&!inputFreezeSupported(player)||trajectory.mode()==RootMode.PEER_SYNC&&!peerSyncSupported(player)||trajectory.mode()==RootMode.PEER_SYNC_NOCLIP&&!peerSyncNoclipSupported(player))return false;Long epoch=epochs.get(player);long stamp=mutation;long priorSequence=s.sequence;
  try{
   if(!authorized(stamp,player,s,epoch,s.owner,s.scene,trajectory)){retire(player,s,priorSequence);return false;}
   long now=clock.getAsLong();if(!unchanged(stamp,player,s,epoch)){retire(player,s,priorSequence);return false;}
   if(now>=s.expires){retire(player,s,priorSequence);return false;}
   if(activating&&(!s.preparing||s.sequence==0||s.ack!=s.sequence))return false;
   long expires=Math.addExact(now,lease);boolean inputOnly=s.preparing&&!activating;
   Trajectory wire=inputOnly?new Trajectory(trajectory.reference(),trajectory.origin(),RootMode.INPUT_SCALE,s.preparationScale):trajectory;
   long sequence=next(player);s.trajectory=trajectory;s.expires=expires;s.sequence=sequence;s.ack=0;if(activating)s.preparing=false;mutation++;long emittedStamp=mutation;
   try{emit(player,new ActorControlWire.Set(epoch,sequence,s.token,player,s.scene,wire,lease));}
   catch(RuntimeException|LinkageError failure){retireOnFailure(player,s,sequence,failure);throw failure;}
   if(!unchanged(emittedStamp,player,s,epoch)||s.sequence!=sequence){retire(player,s,sequence);return false;}
   return true;
  }catch(RuntimeException|LinkageError failure){retireOnFailure(player,s,priorSequence,failure);throw failure;}
 }
 /** Never removes or sends a Stop for a reentrant replacement/newer publication. */
 private void retire(UUID player,State s,long sequence){if(states.get(player)==s&&s.sequence==sequence)stop(player,s.token);}
 private void retireOnFailure(UUID player,State s,long sequence,Throwable primary){try{retire(player,s,sequence);}catch(RuntimeException|LinkageError cleanup){if(cleanup!=primary)primary.addSuppressed(cleanup);}}
 private boolean acknowledged(UUID player,State s,UUID token,boolean preparing){
  long stamp=mutation;Long epoch=epochs.get(player);long sequence=s.sequence;
  if(!s.token.equals(token)||s.preparing!=preparing||sequence==0)return false;
  if(!authorized(stamp,player,s,epoch,s.owner,s.scene,s.trajectory))return false;
  long now=clock.getAsLong();return unchanged(stamp,player,s,epoch)&&s.preparing==preparing&&s.sequence==sequence&&s.ack==sequence&&now<s.expires;
 }
 public void acknowledge(UUID player,ActorControlWire.Ready ready){
  check();Objects.requireNonNull(ready);State s=states.get(player);Long epoch=epochs.get(player);long stamp=mutation;
  if(s==null||epoch==null||ready.epoch()!=epoch||ready.sequence()!=s.sequence||!ready.token().equals(s.token)||!ready.scene().equals(s.scene))return;
  if(!authorized(stamp,player,s,epoch,s.owner,s.scene,s.trajectory))return;
  long now=clock.getAsLong();if(unchanged(stamp,player,s,epoch)&&ready.sequence()==s.sequence&&now<s.expires)s.ack=ready.sequence();
 }
 public boolean ready(UUID player,UUID token){check();State s=states.get(player);return s!=null&&!s.preparing&&acknowledged(player,s,token,false);}
 public void stop(UUID player,UUID token){check();State s=states.get(player);if(s!=null&&s.token.equals(token)){states.remove(player);mutation++;Long epoch=epochs.get(player);if(epoch!=null)emit(player,new ActorControlWire.Stop(epoch,next(player),token));}}
 public void stopOwner(ActionId owner){check();for(UUID player:List.copyOf(states.keySet())){State s=states.get(player);if(s!=null&&s.owner.equals(owner))stop(player,s.token);}}
 public void disconnect(UUID player){check();State s=states.remove(player);Long epoch=epochs.remove(player);freezePeers.remove(player);syncPeers.remove(player);syncNoclipPeers.remove(player);long stopSequence=epoch!=null&&s!=null?next(player):0;sequences.remove(player);mutation++;if(s!=null&&epoch!=null)emit(player,new ActorControlWire.Stop(epoch,stopSequence,s.token));}
 public void tick(){check();for(UUID player:List.copyOf(states.keySet())){State s=states.get(player);if(s==null)continue;Long epoch=epochs.get(player);long stamp=mutation;long sequence=s.sequence;long now=clock.getAsLong();if(!unchanged(stamp,player,s,epoch))continue;if(now>=s.expires||!authorized(stamp,player,s,epoch,s.owner,s.scene,s.trajectory))retire(player,s,sequence);}}
}
