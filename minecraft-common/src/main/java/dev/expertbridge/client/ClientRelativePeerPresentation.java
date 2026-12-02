package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import dev.expertbridge.avatar.peer.Vec3d;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import java.util.*;

/** HELD local-leader relative presentation. No entity, camera, input, physics or timeline writes. */
final class ClientRelativePeerPresentation {
 private static final boolean LAB=Boolean.getBoolean("expertbridge.lab");
 private static final class Slot {
  final Object world;final RelativePairSampler.Identity identity;final RelativePresentationPolicy policy;final RelativePresentationSources sources;final RelativePairSampler sampler;
  final long notBeforeFrame;long revision;boolean armed;
  Slot(Object w,RelativePairSampler.Identity id,RelativePresentationPolicy p,RelativePresentationSources s){world=w;identity=id;policy=p;sources=s;sampler=new RelativePairSampler(p.settleMillis(),p.maxAgeMillis(),p.maxRootOffsetMeters());notBeforeFrame=ClientAvatarRuntime.frameGeneration()+1;}
 }
 private static final Map<UUID,Slot> slots=new HashMap<>();
 private static final Map<UUID,String> status=new LinkedHashMap<>();
 private static final RelativePresentationRevocations revocations=new RelativePresentationRevocations(128);
 private static final RelativePresentationClock presentationClock=new RelativePresentationClock();
 private static long offeredEpoch;
 private ClientRelativePeerPresentation(){}
 static boolean supported(long epoch){return epoch>0&&epoch==offeredEpoch&&ClientBridge.active()&&epoch==ClientBridge.epoch();}
 static void offered(long epoch){
  if(epoch<=0||!ClientBridge.active()||epoch!=ClientBridge.epoch()||offeredEpoch==epoch)return;
  offeredEpoch=epoch;
  try{ClientBridge.send(new Wire.AvatarConstraintData(AvatarConstraintWire.encode(new AvatarConstraintWire.RelativeFeatures(epoch))));}
  catch(RuntimeException|Error failure){if(offeredEpoch==epoch)offeredEpoch=0;throw failure;}
 }
 static void reset(){for(Slot s:slots.values())s.sampler.invalidate();slots.clear();status.clear();revocations.reset();presentationClock.reset();offeredEpoch=0;}
 static void remove(UUID token){Slot s=slots.remove(token);if(s!=null)s.sampler.invalidate();mark(token,"STRICT_WITHDRAWN");}
 static void stopped(UUID token){remove(token);revocations.stopped(token);}
 static void withdraw(UUID token,long revision){
  revocations.withdraw(token,revision);Slot s=slots.get(token);
  if(s!=null&&s.revision<=revision)remove(token);
  if(revocations.overflowed()){for(UUID id:List.copyOf(slots.keySet()))remove(id);mark(token,"STRICT_REVOCATION_BUDGET");}
 }
 private static long presentationNow(UUID token){
  long elapsed=presentationClock.sample(ClientBridge.now());
  if(elapsed<0){for(UUID id:List.copyOf(slots.keySet()))remove(id);mark(token,"STRICT_PRESENTATION_CLOCK");}
  // Keep capability/physical receive admission intact: future RelativeSets still install strict state and emit Ready.
  return elapsed;
 }
 static void retain(Set<UUID> tokens){for(UUID token:List.copyOf(slots.keySet()))if(!tokens.contains(token))remove(token);}
 static String status(UUID token){return status.getOrDefault(token,"STRICT");}
 private static void mark(UUID token,String reason){if(!status.containsKey(token)&&status.size()>=32)status.remove(status.keySet().iterator().next());String previous=status.put(token,reason);if(LAB&&!Objects.equals(previous,reason))com.mojang.logging.LogUtils.getLogger().info("PEER_PRESENTATION_STATUS {}",reason);}
 private static RelativePairSampler.Binding binding(AvatarContacts.BindingRef r){return new RelativePairSampler.Binding(r.token(),r.actor(),r.hash(),r.revision());}
 private static RelativePairSampler.Identity identity(AvatarConstraints.Grant g){return new RelativePairSampler.Identity(ClientBridge.epoch(),g.scene(),g.token(),binding(g.leader()),binding(g.follower()));}
 private static RelativePairSampler.V vec(AvatarConstraints.Point p){return new RelativePairSampler.V(p.x(),p.y(),p.z());}
 private static RelativePairSampler.V vec(Vec3d p){return new RelativePairSampler.V(p.x,p.y,p.z);}
 static void received(AvatarConstraintWire.RelativeSet message){
  var mc=Minecraft.getInstance();var g=message.grant();
  if(!supported(message.epoch())||mc==null||mc.level==null||g.kind()!=AvatarConstraints.Kind.PROGRAMMABLE||!ClientAvatars.relativeProgramSupported(message.epoch())){remove(g.token());return;}
  if(!revocations.allows(g.token(),g.revision())){remove(g.token());mark(g.token(),"STRICT_PRESENTATION_WITHDRAWN");return;}
  long received=presentationNow(g.token());if(received<0)return;
  var id=identity(g);Slot s=slots.get(g.token());
  if(s!=null&&(s.world!=mc.level||!s.identity.equals(id)||!s.policy.equals(message.policy())||!s.sources.equals(message.sources()))){remove(g.token());mark(g.token(),"STRICT_CHANGED_ASSOCIATION");return;}
  if(s==null){if(slots.size()>=32)return;s=new Slot(mc.level,id,message.policy(),message.sources());slots.put(g.token(),s);}
  if(g.revision()<=s.revision)return;
  if(!s.armed){s.sampler.begin(id,mc.level);s.armed=true;}
  var roots=message.snapshot().roots();
  if(!s.sampler.accept(new RelativePairSampler.Sample(id,g.revision(),received,message.snapshot().sampledAtMillis(),vec(roots.leader()),vec(roots.follower())),mc.level)){remove(g.token());mark(g.token(),"STRICT_REJECTED_SAMPLE");return;}
  s.revision=g.revision();revocations.newerAccepted(g.token(),g.revision());mark(g.token(),"RELATIVE_PENDING_FRAME");
 }
 private static RelativePairSampler.Frame deny(AvatarConstraints.Grant g,Slot s,String reason){s.sampler.invalidate();s.armed=false;mark(g.token(),reason);return null;}
 static RelativePairSampler.Frame frame(AvatarConstraints.Grant g,AbstractClientPlayer leader,AbstractClientPlayer follower,Vec3d leaderRoot,float leaderYaw,Vec3d strictFollower,float followerYaw){
  Slot s=slots.get(g.token());if(s==null)return null;var mc=Minecraft.getInstance();long frame=ClientAvatarRuntime.frameGeneration();
  if(!supported(ClientBridge.epoch())||mc.level==null||s.world!=mc.level||!s.identity.equals(identity(g)))return deny(g,s,"STRICT_WORLD_IDENTITY");
  if(!ClientAvatarPeerControl.matches(mc.player,g.leader().actor())||leader!=mc.player||follower==mc.player||mc.getCameraEntity()!=mc.player||leader.isSpectator()||!leader.isAlive()||leader.isRemoved()||!follower.isAlive()||follower.isRemoved()||leader.level()!=mc.level||follower.level()!=mc.level)return deny(g,s,"STRICT_NOT_LOCAL_LEADER");
  if(!ClientAvatars.relativeBindingVisible(g.leader()))return deny(g,s,"STRICT_LEADER_BINDING");
  if(!ClientAvatars.relativeBindingVisible(g.follower()))return deny(g,s,"STRICT_FOLLOWER_BINDING");
  if(!ClientSceneButtons.capturesPeer(g))return deny(g,s,"STRICT_BUTTON_CAPTURE");
  var localSource=ClientActorControl.relativeLeaderSource(g.leader().actor(),g.scene());
  if(!s.sources.leader().equals(localSource)||!ClientAnimations.relativeSourceResolved(g.follower().actor(),s.sources.follower()))return deny(g,s,"STRICT_SOURCE_ASSOCIATION");
  if(ClientAvatarContactInput.relativeConflict(g.leader().actor(),g.follower().actor())||ClientAvatarFreeTouchInput.relativeConflict(g.leader().actor(),g.follower().actor()))return deny(g,s,"STRICT_CONTACT_CONFLICT");
  // The shared authoritative hold age is one pair admission value. Per-role sample ages can differ within a frame.
  double age=g.state().elapsed();
  if(!Double.isFinite(age)||age<12)return deny(g,s,"STRICT_ENTRY_TRANSITION");
  if(frame<s.notBeforeFrame||!s.armed){mark(g.token(),"RELATIVE_PENDING_NEW_SAMPLE");return null;}
  long now=presentationNow(g.token());if(now<0)return null;
  var gate=new RelativePairSampler.Gate(true,true,true,true,false,false,false,g.leader().actor(),age);
  var result=s.sampler.frame(frame,now,mc.level,s.identity,gate,vec(leaderRoot),leaderYaw,vec(strictFollower),followerYaw,(strict,proposed)->clearLoadedBlocks(follower,strict,proposed));
  if(slots.get(g.token())!=s||mc.level!=s.world||!supported(ClientBridge.epoch()))return null;
  mark(g.token(),result==null?"STRICT_STALE_CAP_OR_COLLISION":"RELATIVE_APPLIED");return result;
 }
 /** Conservative swept block bounds; physical entity collision/aim and server authority remain untouched. */
 private static boolean clearLoadedBlocks(AbstractClientPlayer follower,RelativePairSampler.V strict,RelativePairSampler.V proposed){
  var level=Minecraft.getInstance().level;if(level==null||follower.level()!=level)return false;
  var start=follower.getBoundingBox().move(strict.x()-follower.getX(),strict.y()-follower.getY(),strict.z()-follower.getZ()).deflate(1e-5);
  var end=start.move(proposed.x()-strict.x(),proposed.y()-strict.y(),proposed.z()-strict.z());var sweep=start.minmax(end);
  if(!level.getWorldBorder().isWithinBounds(sweep))return false;
  int minX=((int)Math.floor(sweep.minX))>>4,maxX=((int)Math.floor(sweep.maxX))>>4,minZ=((int)Math.floor(sweep.minZ))>>4,maxZ=((int)Math.floor(sweep.maxZ))>>4;
  if(maxX-minX>2||maxZ-minZ>2)return false;
  for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++)if(!level.hasChunkAt(new BlockPos(x<<4,(int)Math.floor(sweep.minY),z<<4)))return false;
  for(var shape:level.getBlockCollisions(follower,sweep))if(!shape.isEmpty())return false;
  return true;
 }
}
