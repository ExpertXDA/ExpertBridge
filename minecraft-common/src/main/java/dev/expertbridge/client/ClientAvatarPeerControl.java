package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import dev.expertbridge.avatar.peer.*;
import dev.expertbridge.avatar.model.BoneTransform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.model.geom.builders.*;
import java.util.*;
/** One bounded peer-state cache. Geometry uses the existing animation sample and avatar frame. */
public final class ClientAvatarPeerControl {
 private static final Map<UUID,Live> live=new HashMap<>();private static final StoppedTokenFence stopped=new StoppedTokenFence(128,30000);
 private static final PlayerModel wide=new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE,false),64,64).bakeRoot(),false),slim=new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE,true),64,64).bakeRoot(),true);
 private record ProgramFrame(long generation,AbstractClientPlayer firstActor,AbstractClientPlayer secondActor,RelativePairSampler.Frame relative,Vec3d first,Vec3d second,float firstYaw,float secondYaw,boolean firstSlim,boolean secondSlim,double age,double distance,float speed){}
 private static final class Live {AvatarConstraints.Grant grant;PeerPoseProgram.Pair program;PeerPoseProgram.Advanced advanced;PeerPoseProgram.Rooted rooted;ProgramFrame programFrame;long expires;double at;Vec3d from,to;float oldYaw;double oldDistance;
  float weight(double now){return(float)Math.max(0,Math.min(1,(now-at)/2));}Vec3d position(double now){return from.lerp(to,weight(now));}float yaw(double now){return TogetherMath.lerpAngleDegrees(weight(now),oldYaw,grant.state().heading());}double distance(double now){return oldDistance+(grant.state().distance()-oldDistance)*weight(now);}}
 public record Result(ClientAvatarRoot.Root root,Map<String,BoneTransform> pose){}
 private ClientAvatarPeerControl(){}
 public static void reset(){live.clear();stopped.clear();ClientRelativePeerPresentation.reset();}
 private static double now(float partial){return ClientBridge.now()/50D;}
 private static Vec3d vec(AvatarConstraints.Point p){return new Vec3d(p.x(),p.y(),p.z());}
 private static boolean valid(Live l){var g=l.grant;return ClientBridge.active()&&ClientBridge.now()<l.expires&&ClientAvatars.contactBinding(g.leader().token(),g.leader().actor(),g.leader().hash(),g.leader().revision())&&ClientAvatars.contactBinding(g.follower().token(),g.follower().actor(),g.follower().hash(),g.follower().revision());}
 public static void receive(byte[] bytes){if(!ClientBridge.active())return;try{var m=AvatarConstraintWire.decode(bytes);
  if(m instanceof AvatarConstraintWire.Stop s&&s.epoch()==ClientBridge.epoch()){live.remove(s.token());ClientRelativePeerPresentation.stopped(s.token());stopped.stop(s.token(),ClientBridge.now());}
  else if(m instanceof AvatarConstraintWire.RelativeClear s&&s.epoch()==ClientBridge.epoch()&&ClientRelativePeerPresentation.supported(s.epoch())){
   Live current=live.get(s.token());if(!stopped.rejects(s.token(),current!=null,ClientBridge.now())&&(current==null||s.revision()>=current.grant.revision()))ClientRelativePeerPresentation.withdraw(s.token(),s.revision());
  }
  else if(m instanceof AvatarConstraintWire.RootedSet s&&s.epoch()==ClientBridge.epoch()&&ClientAvatars.rootedPoseSupported(s.epoch()))install(s.epoch(),s.grant(),null,null,null,s.program());
  else if(m instanceof AvatarConstraintWire.AdvancedSet s&&s.epoch()==ClientBridge.epoch()&&ClientAvatars.advancedPoseSupported(s.epoch()))install(s.epoch(),s.grant(),null,null,s.program(),null);
  else if(m instanceof AvatarConstraintWire.ProgramSet s&&s.epoch()==ClientBridge.epoch()&&ClientAvatars.poseProgramSupported(s.epoch()))install(s.epoch(),s.grant(),null,s.program(),null,null);
  else if(m instanceof AvatarConstraintWire.Set s&&s.epoch()==ClientBridge.epoch())install(s.epoch(),s.grant(),null,null,null,null);
  else if(m instanceof AvatarConstraintWire.RelativeSet s&&s.epoch()==ClientBridge.epoch()&&ClientRelativePeerPresentation.supported(s.epoch())&&(s.grant().kind()!=AvatarConstraints.Kind.PROGRAMMABLE||ClientAvatars.relativeProgramSupported(s.epoch())))install(s.epoch(),s.grant(),s,null,null,null);
 }catch(IllegalArgumentException invalid){}}
 private static void install(long epoch,AvatarConstraints.Grant g,AvatarConstraintWire.RelativeSet relative,PeerPoseProgram.Pair program,PeerPoseProgram.Advanced advanced,PeerPoseProgram.Rooted rooted){
  Live prior=live.get(g.token());if(stopped.rejects(g.token(),prior!=null,ClientBridge.now()))return;if(prior==null&&live.size()>=32)return;
  if(prior!=null&&(g.revision()<=prior.grant.revision()||!sameIdentity(prior.grant,g)))return;
  if(g.kind()==AvatarConstraints.Kind.PROGRAMMABLE){if(program!=null&&!ClientAvatars.poseProgramSupported(epoch)||advanced!=null&&!ClientAvatars.advancedPoseSupported(epoch)||rooted!=null&&!ClientAvatars.rootedPoseSupported(epoch)||prior==null&&program==null&&advanced==null&&rooted==null||prior!=null&&program!=null&&!program.equals(prior.program)||prior!=null&&advanced!=null&&!advanced.equals(prior.advanced)||prior!=null&&rooted!=null&&!rooted.equals(prior.rooted)||relative!=null&&prior!=null&&prior.rooted!=null)return;}else if(program!=null||advanced!=null||rooted!=null)return;
  double t=now(0);Live next=new Live();
  if(prior==null){next.from=g.state().elapsed()<12?vec(g.from()):vec(g.state().follower());next.oldYaw=g.state().heading();next.oldDistance=g.state().distance();}
  else{next.from=prior.position(t);next.oldYaw=prior.yaw(t);next.oldDistance=prior.distance(t);next.programFrame=prior.programFrame;}
  next.to=vec(g.state().follower());next.at=t;next.grant=g;next.program=program!=null?program:prior==null?null:prior.program;next.advanced=advanced!=null?advanced:prior==null?null:prior.advanced;next.rooted=rooted!=null?rooted:prior==null?null:prior.rooted;next.expires=ClientBridge.now()+g.leaseMillis();if(!valid(next))return;
  live.put(g.token(),next);
  if(relative==null)ClientRelativePeerPresentation.remove(g.token());else ClientRelativePeerPresentation.received(relative);
  ClientBridge.send(new Wire.AvatarConstraintData(AvatarConstraintWire.encode(new AvatarConstraintWire.Ready(epoch,g.token(),g.revision()))));
 }
 private static boolean sameIdentity(AvatarConstraints.Grant a,AvatarConstraints.Grant b){return a.scene().equals(b.scene())&&a.owner().equals(b.owner())&&a.leader().equals(b.leader())&&a.follower().equals(b.follower())&&a.kind()==b.kind()&&a.from().equals(b.from())&&a.fromYaw()==b.fromYaw();}
 public static void tick(){live.values().removeIf(l->!valid(l));ClientRelativePeerPresentation.retain(live.keySet());stopped.expire(ClientBridge.now());}
 private static Live find(UUID id){for(Live l:live.values())if(valid(l)&&(l.grant.leader().actor().equals(id)||l.grant.follower().actor().equals(id)))return l;return null;}
 private static AbstractClientPlayer player(UUID id){var mc=Minecraft.getInstance();if(mc.level==null)return null;var p=mc.level.getPlayerByUUID(id);if(p instanceof AbstractClientPlayer actor)return actor;return matches(mc.player,id)?mc.player:null;}
 private static Vec3d rendered(AbstractClientPlayer p,float partial){return new Vec3d(p.xOld+(p.getX()-p.xOld)*partial,p.yOld+(p.getY()-p.yOld)*partial,p.zOld+(p.getZ()-p.zOld)*partial);}
 private static ProgramFrame programFrame(Live l,AbstractClientPlayer first,AbstractClientPlayer second,double age,float partial,RelativePairSampler.Frame relative){
  if(first==null||second==null)return null;long generation=ClientAvatarRuntime.frameGeneration();ProgramFrame cached=l.programFrame;
  if(cached!=null&&cached.generation()==generation&&cached.firstActor()==first&&cached.secondActor()==second&&Objects.equals(cached.relative(),relative))return cached;
  double sample=now(partial);float heading=l.yaw(sample);Vec3d firstPosition=rendered(first,partial),secondPosition=rendered(second,partial);float secondHeading=heading;
  if(relative!=null){var a=relative.leader();var b=relative.follower();firstPosition=new Vec3d(a.x(),a.y(),a.z());secondPosition=new Vec3d(b.x(),b.y(),b.z());heading=relative.leaderHeading();secondHeading=relative.followerHeading();}
  if(l.rooted!=null){if(first==Minecraft.getInstance().player)heading=first.getViewYRot(partial);var anchor=new AvatarConstraints.Point(firstPosition.x,firstPosition.y,firstPosition.z);var root=PeerRootExpressions.evaluate(l.rooted.secondRoot(),new PeerRootExpressions.Sample(age,l.grant.from(),l.grant.fromYaw(),anchor,heading));secondPosition=new Vec3d(firstPosition.x+root.x(),firstPosition.y+root.y(),firstPosition.z+root.z());secondHeading=root.yaw();}
  var next=new ProgramFrame(generation,first,second,relative,firstPosition,secondPosition,heading,secondHeading,ClientAvatarArmStyle.slim(l.grant.leader().actor(),first.getSkin()),ClientAvatarArmStyle.slim(l.grant.follower().actor(),second.getSkin()),age,l.distance(sample),l.grant.state().speed());l.programFrame=next;return next;
 }
 private static float heading(Live l,AbstractClientPlayer actor,boolean leader,double age,float partial){return l.yaw(now(partial));}
 private static Vec3d position(Live l,AbstractClientPlayer p,boolean leader,double age,float partial){return rendered(p,partial);}
 static boolean matches(AbstractClientPlayer p,UUID id){if(p==null)return false;if(p.getUUID().equals(id))return true;var mc=Minecraft.getInstance();if(p!=mc.player)return false;var connection=mc.getConnection();var info=connection==null?null:connection.getPlayerInfoIgnoreCase(p.getGameProfile().name());return PlayerVisualIdentity.matchesLocal(p.getUUID(),p.getGameProfile().name(),info==null?null:info.getProfile().id(),id);}
 private static Live findActor(LivingEntity actor){Live direct=find(actor.getUUID());if(direct!=null)return direct;if(actor instanceof AbstractClientPlayer p)for(Live l:live.values())if(valid(l)&&(matches(p,l.grant.leader().actor())||matches(p,l.grant.follower().actor())))return l;return null;}
 /** Exact latest server sample for the owned follower and scene; not the interpolated presentation. */
 static AvatarConstraints.Point peerServerPosition(UUID actor,UUID scene){var mc=Minecraft.getInstance();if(mc==null||mc.player==null||!matches(mc.player,actor))return null;Live l=findActor(mc.player);if(l==null)return null;var g=l.grant;if(!ClientAvatars.contactBindingInWorld(g.leader().token(),g.leader().actor(),g.leader().hash(),g.leader().revision())||!ClientAvatars.contactBindingInWorld(g.follower().token(),g.follower().actor(),g.follower().hash(),g.follower().revision()))return null;return PeerSyncPosition.select(g,actor,scene);}
 public static Result apply(LivingEntity entity,AvatarRenderState state,float partial,Map<String,Double> channels,Map<String,BoneTransform> fallback,ClientAvatarRoot.Root root){Live l=findActor(entity);if(l==null||!(entity instanceof AbstractClientPlayer p))return null;Double age=channels.get("constraint.age");if(age==null||!Double.isFinite(age))return null;
  boolean owner=matches(p,l.grant.leader().actor());boolean narrow=ClientAvatarArmStyle.slim(owner?l.grant.leader().actor():l.grant.follower().actor(),state.skin);var baseChoice=ClientPeerPoseBase.select(channels,l.grant.kind()==AvatarConstraints.Kind.PROGRAMMABLE,ClientAvatars.authoredPeerBaseSupported(ClientBridge.epoch()));if(baseChoice==ClientPeerPoseBase.Choice.REJECT)return null;boolean authored=baseChoice==ClientPeerPoseBase.Choice.AUTHORED;float yaw=heading(l,p,owner,age,partial);Vec3d pos=position(l,p,owner,age,partial);
  var leaderActor=player(l.grant.leader().actor());var followerActor=player(l.grant.follower().actor());
  RelativePairSampler.Frame relative=null;
  if(leaderActor!=null&&followerActor!=null)relative=ClientRelativePeerPresentation.frame(l.grant,leaderActor,followerActor,rendered(leaderActor,partial),heading(l,leaderActor,true,age,partial),l.position(now(partial)),heading(l,followerActor,false,age,partial));
  if(relative!=null){var v=owner?relative.leader():relative.follower();pos=new Vec3d(v.x(),v.y(),v.z());yaw=owner?relative.leaderHeading():relative.followerHeading();}

  final boolean nativeNarrow=narrow;Map<String,BoneTransform> base=ClientPeerPoseBase.prepare(baseChoice,()->nativePose(state,nativeNarrow),fallback,TogetherMath.wrapDegrees(p.getViewYRot(partial)-yaw));BoneTransform head=base.get("head");
  Map<String,BoneTransform> pose;
  {if(l.program==null&&l.advanced==null&&l.rooted==null)return null;try{var frame=programFrame(l,leaderActor,followerActor,age,partial,relative);if(frame==null)return null;pos=owner?frame.first():frame.second();yaw=owner?frame.firstYaw():frame.secondYaw();narrow=owner?frame.firstSlim():frame.secondSlim();if(!authored)head.ry=TogetherMath.wrapDegrees(p.getViewYRot(partial)-yaw);base.put("head",head);var current=new AvatarConstraints.State(frame.age(),yaw,frame.distance(),frame.speed(),l.grant.state().follower());var extended=l.rooted!=null?l.rooted.pose():l.advanced;pose=extended!=null?ClientPeerPoseProgram.applyAdvanced(base,extended,owner,narrow,current):ClientPeerPoseProgram.apply(base,owner?l.program.first():l.program.second(),current);
   var link=extended!=null?extended.link():l.program.link();if(link!=null){var target=ClientPeerArmLink.target(frame.first(),frame.firstYaw(),frame.firstSlim(),frame.second(),frame.secondYaw(),frame.secondSlim(),link);float t=(float)Math.max(0,Math.min(1,frame.age()/link.fadeTicks()));float blend=t*t*(3-2*t);pose=ClientPeerArmLink.apply(pose,pos,yaw,narrow,owner?link.first():link.second(),target,blend);}
  }catch(IllegalArgumentException invalid){live.remove(l.grant.token(),l);stopped.stop(l.grant.token(),ClientBridge.now());ClientRelativePeerPresentation.stopped(l.grant.token());return null;}}
  return new Result(new ClientAvatarRoot.Root(pos.x,pos.y,pos.z,yaw,root.scale()),pose);
 }
 private static Map<String,BoneTransform> nativePose(AvatarRenderState state,boolean narrow){PlayerModel model=narrow?slim:wide;model.setupAnim(state);Map<String,BoneTransform> result=new HashMap<>();part(result,"head",model.head);part(result,"body",model.body);part(result,"right_arm",model.rightArm);part(result,"left_arm",model.leftArm);part(result,"right_leg",model.rightLeg);part(result,"left_leg",model.leftLeg);return result;}
 private static void part(Map<String,BoneTransform> pose,String id,net.minecraft.client.model.geom.ModelPart p){BoneTransform t=new BoneTransform();float degrees=180f/(float)Math.PI;t.rx=p.xRot*degrees;t.ry=p.yRot*degrees;t.rz=p.zRot*degrees;pose.put(id,t);}
}
