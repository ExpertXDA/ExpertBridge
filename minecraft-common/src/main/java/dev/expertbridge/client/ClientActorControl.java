package dev.expertbridge.client;
import dev.expertbridge.api.ActorControl;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Own-local-player only. Samples the existing animation timeline; never advances another clock. */
public final class ClientActorControl {
 private static ActorControlWire.Set pending;private static long expires,sequence,epoch,freezeEpoch,syncEpoch,syncNoclipEpoch;private static LocalPlayer owned;private static boolean applied,freezeOffered,syncOffered,syncNoclipOffered;
 private static final LocalActorPhysicsLease<LocalPlayer> physics=new LocalActorPhysicsLease<>(new LocalActorPhysicsLease.Flags<>(){public boolean noPhysics(LocalPlayer p){return p.noPhysics;}public boolean noGravity(LocalPlayer p){return p.isNoGravity();}public void noPhysics(LocalPlayer p,boolean v){p.noPhysics=v;}public void noGravity(LocalPlayer p,boolean v){p.setNoGravity(v);}});
 private ClientActorControl(){}
 public static void reset(){release();pending=null;expires=0;sequence=0;epoch=0;freezeEpoch=0;syncEpoch=0;syncNoclipEpoch=0;freezeOffered=false;syncOffered=false;syncNoclipOffered=false;lastAck=0;}
 private static void release(){
  // Conditional restore preserves observable changes made by another owner while this lease held.
  physics.release(Minecraft.getInstance().player);
  owned=null;applied=false;
 }
 // Called only by the exact vanilla Player.tick noPhysics field write; value is already evaluated.
 private static boolean physical(){return pending!=null&&!ClientActorControlMode.inputOnly(pending.trajectory().mode());}
 private static void spectatorRelease(LocalPlayer local){owned=null;applied=false;pending=null;physics.releaseForPhysicsWrite(local);}
 public static boolean vanillaNoPhysicsWrite(Player actor,boolean spectator){
  var mc=Minecraft.getInstance();if(actor!=mc.player)return spectator;
  if(spectator){if(physical())spectatorRelease(mc.player);return true;}
  var selected=pending;var local=mc.player;var level=mc.level;var selectedOwned=owned;long selectedEpoch=epoch,selectedExpires=expires;
  if(!physical()||!applied||selectedOwned!=actor||!ClientBridge.active()||selected.epoch()!=ClientBridge.epoch()||ClientBridge.now()>=selectedExpires||level==null||!local.isAlive()||local.isRemoved()||!level.dimension().identifier().toString().equals(selected.trajectory().origin().world()))return false;
  // A different observed value belongs to another writer. Never reclaim it here.
  boolean stillOwned=physics.owns(local);
  if(!stillOwned||!ClientBridge.active()||selected.epoch()!=ClientBridge.epoch()||ClientBridge.now()>=selectedExpires)return false;
  if(pending!=selected||mc.player!=local||mc.level!=level||owned!=selectedOwned||!applied||epoch!=selectedEpoch||expires!=selectedExpires)return false;
  return local.noPhysics;
 }
 public static void receive(byte[] bytes){if(!ClientBridge.active())return;try{var msg=ActorControlWire.decode(bytes);
  if(msg instanceof ActorControlWire.Features f&&f.epoch()==ClientBridge.epoch()&&f.version()==ActorControlWire.INPUT_FREEZE_OFFER){if(epoch!=f.epoch()){reset();epoch=f.epoch();}if(!freezeOffered||freezeEpoch!=f.epoch()){freezeEpoch=f.epoch();freezeOffered=true;try{ClientBridge.send(new Wire.ActorControlData(ActorControlWire.encode(new ActorControlWire.Features(f.epoch(),ActorControlWire.INPUT_FREEZE_ACK))));}catch(RuntimeException|Error failure){if(freezeEpoch==f.epoch())freezeOffered=false;throw failure;}}}
  else if(msg instanceof ActorControlWire.Features f&&f.epoch()==ClientBridge.epoch()&&f.version()==ActorControlWire.PEER_SYNC_OFFER){if(epoch!=f.epoch()){reset();epoch=f.epoch();}if(!syncOffered||syncEpoch!=f.epoch()){syncEpoch=f.epoch();syncOffered=true;try{ClientBridge.send(new Wire.ActorControlData(ActorControlWire.encode(new ActorControlWire.Features(f.epoch(),ActorControlWire.PEER_SYNC_ACK))));}catch(RuntimeException|Error failure){if(syncEpoch==f.epoch())syncOffered=false;throw failure;}}}
  else if(msg instanceof ActorControlWire.Features f&&f.epoch()==ClientBridge.epoch()&&f.version()==ActorControlWire.PEER_SYNC_NOCLIP_OFFER){if(epoch!=f.epoch()){reset();epoch=f.epoch();}if(!syncNoclipOffered||syncNoclipEpoch!=f.epoch()){syncNoclipEpoch=f.epoch();syncNoclipOffered=true;try{ClientBridge.send(new Wire.ActorControlData(ActorControlWire.encode(new ActorControlWire.Features(f.epoch(),ActorControlWire.PEER_SYNC_NOCLIP_ACK))));}catch(RuntimeException|Error failure){if(syncNoclipEpoch==f.epoch())syncNoclipOffered=false;throw failure;}}}
  else if(msg instanceof ActorControlWire.Set set){if(set.epoch()!=ClientBridge.epoch())return;if(epoch!=set.epoch()){reset();epoch=set.epoch();}if(set.trajectory().mode()==ActorControl.RootMode.INPUT_FREEZE&&(!freezeOffered||freezeEpoch!=set.epoch())||set.trajectory().mode()==ActorControl.RootMode.PEER_SYNC&&(!syncOffered||syncEpoch!=set.epoch())||set.trajectory().mode()==ActorControl.RootMode.PEER_SYNC_NOCLIP&&(!syncNoclipOffered||syncNoclipEpoch!=set.epoch()))return;if(set.sequence()<=sequence)return;sequence=set.sequence();boolean same=pending!=null&&pending.token().equals(set.token())&&pending.scene().equals(set.scene())&&pending.trajectory().mode()==set.trajectory().mode();if(!same)release();pending=set;expires=ClientBridge.now()+set.lease();}
  else if(msg instanceof ActorControlWire.Stop stop){if(stop.epoch()!=ClientBridge.epoch())return;if(epoch!=stop.epoch()){reset();epoch=stop.epoch();}if(stop.sequence()<=sequence)return;sequence=stop.sequence();if(pending!=null&&pending.token().equals(stop.token())){release();pending=null;}}
 }catch(IllegalArgumentException invalid){}}
 public static boolean inputLocked(){return valid()&&applied&&pending.trajectory().mode()!=ActorControl.RootMode.INPUT_SCALE;}
 public static float inputScale(){return valid()&&applied&&pending.trajectory().mode()==ActorControl.RootMode.INPUT_SCALE?pending.trajectory().inputScale():1;}
 private static boolean valid(){var mc=Minecraft.getInstance();if(pending==null)return false;if(mc.player!=null&&physical()&&mc.player.isSpectator()){spectatorRelease(mc.player);return false;}if(!ClientBridge.active()||pending.epoch()!=ClientBridge.epoch()||ClientBridge.now()>=expires||mc.player==null||mc.level==null||!mc.player.isAlive()||mc.player.isRemoved()||!mc.level.dimension().identifier().toString().equals(pending.trajectory().origin().world())||owned!=null&&owned!=mc.player){release();pending=null;return false;}return true;}
 public static void tick(){
  if(!valid())return;var mc=Minecraft.getInstance();var self=mc.player;
  boolean inputOnly=ClientActorControlMode.inputOnly(pending.trajectory().mode());
  if(applied&&!inputOnly&&!physics.owns(self)){release();pending=null;return;}
  var sample=ClientAnimations.controlSample(self,pending.actor(),pending.trajectory().reference());
  if(sample==null){if(applied&&lastAck==pending.sequence()){release();pending=null;}else if(applied&&!inputOnly){self.setDeltaMovement(Vec3.ZERO);self.fallDistance=0;}return;}
  // A changed override signals another owner; stop rather than reasserting control forever.
  if(applied&&!inputOnly&&!physics.owns(self)){release();pending=null;return;}
  try {
   if(inputOnly){if(pending.trajectory().mode()==ActorControl.RootMode.PEER_SYNC){var point=ClientAvatarPeerControl.peerServerPosition(pending.actor(),pending.scene());if(point==null){if(applied){release();pending=null;}return;}self.setPos(point.x(),point.y(),point.z());}if(physics.active())physics.release(self);owned=self;applied=true;self.setSprinting(false);mc.options.keySprint.setDown(false);
    if(ClientActorControlMode.zeroVelocity(pending.trajectory().mode())){self.setDeltaMovement(Vec3.ZERO);self.fallDistance=0;}
    if(ClientActorControlMode.fixView(pending.trajectory().mode())){float yaw=pending.trajectory().origin().yaw();self.setYRot(yaw);self.yHeadRot=yaw;self.yBodyRot=yaw;self.setXRot(0);mc.options.keyAttack.setDown(false);mc.options.keyUse.setDown(false);}
    ack();return;}
   if(pending.trajectory().mode()==ActorControl.RootMode.PEER_SYNC_NOCLIP){var point=ClientAvatarPeerControl.peerServerPosition(pending.actor(),pending.scene());if(point==null){if(applied){release();pending=null;}return;}if(!applied){owned=self;physics.begin(self,true,true);applied=true;}self.noPhysics=true;self.setNoGravity(true);self.setDeltaMovement(Vec3.ZERO);self.fallDistance=0;self.setSprinting(false);mc.options.keySprint.setDown(false);self.setPos(point.x(),point.y(),point.z());ack();return;}
   var channels=sample.scalars();var trajectory=pending.trajectory();var origin=trajectory.origin();double x,y,z;float yaw;
   if(trajectory.mode()==ActorControl.RootMode.PROFILE_ROOT){var composed=ClientAnimations.controlAvatarPose(self);var root=ClientAvatarRoot.resolve(composed.channels(),composed.bones());if(root==null)return;x=root.worldX();y=root.worldY();z=root.worldZ();yaw=root.yaw();}
   else {double mx=required(channels,"root-motion.x"),my=required(channels,"root-motion.y"),mz=required(channels,"root-motion.z"),angle=Math.toRadians(origin.yaw());x=origin.x()+mx*Math.cos(angle)-mz*Math.sin(angle);y=origin.y()+my;z=origin.z()+mz*Math.cos(angle)+mx*Math.sin(angle);yaw=origin.yaw()+(float)required(channels,"root-motion.yaw");}
   if(!Double.isFinite(x+y+z)||!Float.isFinite(yaw)||Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))>30000000)throw new IllegalArgumentException("Actor root bounds");
   if(!applied){owned=self;physics.begin(self,true,true);applied=true;}
   self.noPhysics=true;self.setNoGravity(true);self.setDeltaMovement(Vec3.ZERO);self.fallDistance=0;self.setPos(x,y,z);self.setYRot(yaw);self.yHeadRot=yaw;self.yBodyRot=yaw;
   ack();
  }catch(IllegalArgumentException invalid){release();pending=null;}
 }
 private static void ack(){if(lastAck!=pending.sequence()){lastAck=pending.sequence();ClientBridge.send(new Wire.ActorControlData(ActorControlWire.encode(new ActorControlWire.Ready(pending.epoch(),pending.sequence(),pending.token(),pending.scene()))));}}
 private static long lastAck;
 private static double required(java.util.Map<String,Double> map,String key){Double d=map.get(key);if(d==null||!Double.isFinite(d))throw new IllegalArgumentException("Missing actor root scalar "+key);return d;}
 /** Query only: does not invoke valid(), tick(), release(), resolve() or send ACK. */
 static ActorControl.Reference relativeLeaderSource(java.util.UUID actor,java.util.UUID scene){
  var mc=Minecraft.getInstance();var p=pending;
  if(p==null||!applied||owned==null||owned!=mc.player||!ClientBridge.active()||p.epoch()!=ClientBridge.epoch()||ClientBridge.now()>=expires||mc.level==null||!owned.isAlive()||owned.isRemoved()||owned.isSpectator()
    ||!p.actor().equals(actor)||!p.scene().equals(scene)||p.trajectory().mode()!=ActorControl.RootMode.INPUT_SCALE||!mc.level.dimension().identifier().toString().equals(p.trajectory().origin().world()))return null;
  var ref=p.trajectory().reference();return ClientAnimations.relativeSourceResolved(actor,ref)?ref:null;
 }
}
