package dev.expertbridge.client;
import dev.expertbridge.api.*;import dev.expertbridge.core.*;
import java.lang.reflect.*;import java.util.*;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;

class PeerProgramReceiveTest {
 @Test void actualReceiveRequiresNegotiationAndPreservesExactProgramUntilStop()throws Exception{
  Field allowed=ClientBridge.class.getDeclaredField("allowed");allowed.setAccessible(true);boolean oldAllowed=allowed.getBoolean(null);var oldState=ClientBridge.state;
  Field epochField=ClientBridge.class.getDeclaredField("epoch");epochField.setAccessible(true);long oldEpoch=epochField.getLong(null);
  Method asset=ClientAvatars.class.getDeclaredMethod("asset",AvatarWire.Asset.class);asset.setAccessible(true);Method bind=ClientAvatars.class.getDeclaredMethod("bind",AvatarWire.Bind.class);bind.setAccessible(true);
  Field field=ClientAvatarPeerControl.class.getDeclaredField("live");field.setAccessible(true);
  try{epochField.setLong(null,7);ClientAvatars.reset();allowed.setBoolean(null,true);ClientBridge.state=ClientState.ACTIVE;long epoch=ClientBridge.epoch();
   var profile=new Avatars.Profile("test",Avatars.Mode.REPLACE,Set.of(),List.of(),new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D),Avatars.RootAnchor.CENTER,0,"",1));byte[] bytes=AvatarProfiles.encode(profile);String hash=AvatarProfiles.hash(bytes);asset.invoke(null,new AvatarWire.Asset(epoch,hash,bytes.length,0,bytes));
   var placement=new Avatars.Placement("test:world",0,0,0,0,1);var a=new Avatars.Binding(UUID.randomUUID(),UUID.randomUUID(),hash,1,placement);var b=new Avatars.Binding(UUID.randomUUID(),UUID.randomUUID(),hash,1,placement);bind.invoke(null,new AvatarWire.Bind(epoch,a,10000));bind.invoke(null,new AvatarWire.Bind(epoch,b,10000));
   var p=new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(5))));var pair=new PeerPoseProgram.Pair(p,p);var point=new AvatarConstraints.Point(0,0,0);UUID token=UUID.randomUUID();var g=new AvatarConstraints.Grant(token,UUID.randomUUID(),new ActionId("test:program"),new AvatarContacts.BindingRef(a),new AvatarContacts.BindingRef(b),AvatarConstraints.Kind.PROGRAMMABLE,point,0,1,10000,new AvatarConstraints.State(0,0,0,0,point));
   @SuppressWarnings("unchecked") Map<UUID,Object> live=(Map<UUID,Object>)field.get(null);
   ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.ProgramSet(epoch,g,pair)));assertTrue(live.isEmpty());
   for(int old:List.of(16,18)){ClientAvatars.receive(AvatarWire.encode(new AvatarWire.Features(epoch,new Avatars.Support(old,Set.of()))));ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.ProgramSet(epoch,g,pair)));assertTrue(live.isEmpty(),"prototype offer cannot admit new programs");}
   ClientAvatars.receive(AvatarWire.encode(new AvatarWire.Features(epoch,new Avatars.Support(AvatarWire.PEER_PROGRAM_OFFER_VERSION,Set.of()))));
   ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.Set(epoch,g)));assertTrue(live.isEmpty(),"ordinary Set cannot create a program-less session");
   ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.ProgramSet(epoch,g,pair)));assertTrue(live.containsKey(token));
   var next=new AvatarConstraints.Grant(token,g.scene(),g.owner(),g.leader(),g.follower(),g.kind(),g.from(),g.fromYaw(),2,10000,g.state());ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.Set(epoch,next)));assertTrue(live.containsKey(token));
   Field program=live.get(token).getClass().getDeclaredField("program");program.setAccessible(true);assertEquals(pair,program.get(live.get(token)));
   var changed=new PeerPoseProgram(List.of(),List.of(new PeerPoseProgram.Output("bone.head.rx",WorldVisuals.Expr.constant(9))));var third=new AvatarConstraints.Grant(token,g.scene(),g.owner(),g.leader(),g.follower(),g.kind(),g.from(),g.fromYaw(),3,10000,g.state());ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.ProgramSet(epoch,third,new PeerPoseProgram.Pair(changed,changed))));assertEquals(pair,program.get(live.get(token)));Field grant=live.get(token).getClass().getDeclaredField("grant");grant.setAccessible(true);assertEquals(2,((AvatarConstraints.Grant)grant.get(live.get(token))).revision());ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.Set(epoch,third)));assertEquals(3,((AvatarConstraints.Grant)grant.get(live.get(token))).revision());
   var fourth=new AvatarConstraints.Grant(token,g.scene(),g.owner(),g.leader(),g.follower(),g.kind(),g.from(),g.fromYaw(),4,10000,g.state());
   var roots=new PairedPresentationSnapshot.PointPair(point,0,point,0);var sources=new RelativePresentationSources(UUID.randomUUID(),new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID()),new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID()));
   var relative=new AvatarConstraintWire.RelativeSet(epoch,fourth,new RelativePresentationPolicy(100,500,.75),new PairedPresentationSnapshot(roots,100),sources);
   ClientAvatars.receive(AvatarWire.encode(new AvatarWire.Features(epoch,new Avatars.Support(AvatarConstraintWire.RELATIVE_OFFER_VERSION,Set.of()))));
   ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(relative));assertEquals(3,((AvatarConstraints.Grant)grant.get(live.get(token))).revision(),"legacy relative offer alone cannot admit program relative data");
   ClientAvatars.receive(AvatarWire.encode(new AvatarWire.Features(epoch,new Avatars.Support(AvatarWire.RELATIVE_PROGRAM_OFFER_VERSION,Set.of()))));
   ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(relative));assertEquals(4,((AvatarConstraints.Grant)grant.get(live.get(token))).revision());assertEquals(pair,program.get(live.get(token)));
   ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.Stop(epoch,token)));ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(relative));ClientAvatarPeerControl.receive(AvatarConstraintWire.encode(new AvatarConstraintWire.ProgramSet(epoch,third,pair)));assertFalse(live.containsKey(token));
  }finally{ClientAvatars.reset();epochField.setLong(null,oldEpoch);ClientAvatars.reset();allowed.setBoolean(null,oldAllowed);ClientBridge.state=oldState;}
 }
}
