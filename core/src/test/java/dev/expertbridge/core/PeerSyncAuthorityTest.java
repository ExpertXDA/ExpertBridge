package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeerSyncAuthorityTest {
 @Test void noclipSyncAlsoRequiresActualOwnedPeerAndStopsOnRevocation(){
  UUID viewer=UUID.randomUUID(),scene=UUID.randomUUID();var owner=new ActionId("test:noclip");var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),viewer,"b".repeat(64),1);var point=new AvatarConstraints.Point(0,0,0);boolean[] consent={true};
  var peer=new ServerAvatarConstraints(v->true,(v,p)->{},()->0,e->{throw e;},(v,t,id,o,h,r)->true);PeerProgramFixture.negotiate(peer,viewer,7);PeerProgramFixture.start(peer,viewer,owner,scene,a,b,point,0,new AvatarConstraints.State(0,0,0,0,point),1000,()->consent[0]);
  var sent=new ArrayList<ActorControlWire.Message>();var actor=new ServerActorControl(v->true,(v,p)->sent.add(ActorControlWire.decode(((Wire.ActorControlData)Wire.decode(p)).payload())),()->0,(v,o,r)->true,peer::ownsFollower);actor.negotiate(viewer,7,ActorControl.VERSION);actor.offerPeerSyncNoclip(viewer,7);actor.consumeInputFreezeFeatures(viewer,7,new ActorControlWire.Features(7,ActorControlWire.PEER_SYNC_NOCLIP_ACK));
  var trajectory=new ActorControl.Trajectory(new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID()),new ActorControl.Origin("test:world",0,0,0,0),ActorControl.RootMode.PEER_SYNC_NOCLIP,0);assertThrows(IllegalStateException.class,()->actor.start(viewer,new ActionId("test:other"),scene,trajectory,1000));UUID token=actor.start(viewer,owner,scene,trajectory,1000);var set=(ActorControlWire.Set)sent.getLast();actor.acknowledge(viewer,new ActorControlWire.Ready(7,set.sequence(),token,scene));assertTrue(actor.ready(viewer,token));
  consent[0]=false;assertFalse(actor.ready(viewer,token));actor.tick();assertInstanceOf(ActorControlWire.Stop.class,sent.getLast());
 }
 @Test void actorSyncRequiresCurrentPeerOwnerSceneAndFollowerAndStopsOnRevocation(){
  UUID viewer=UUID.randomUUID(),leader=UUID.randomUUID(),scene=UUID.randomUUID();var owner=new ActionId("test:owner");var other=new ActionId("test:other");
  var one=new AvatarContacts.BindingRef(UUID.randomUUID(),leader,"a".repeat(64),1);var two=new AvatarContacts.BindingRef(UUID.randomUUID(),viewer,"b".repeat(64),1);var point=new AvatarConstraints.Point(0,0,0);var peer=new ServerAvatarConstraints(v->true,(v,p)->{},()->0,e->{throw e;},(v,t,a,o,h,r)->true);PeerProgramFixture.negotiate(peer,viewer,7);
  UUID token=PeerProgramFixture.start(peer,viewer,owner,scene,one,two,point,0,new AvatarConstraints.State(0,0,0,0,point),1000,()->true);
  var sent=new ArrayList<ActorControlWire.Message>();var actor=new ServerActorControl(v->true,(v,p)->sent.add(ActorControlWire.decode(((Wire.ActorControlData)Wire.decode(p)).payload())),()->0,(v,o,r)->true,peer::ownsFollower);actor.negotiate(viewer,7,ActorControl.VERSION);actor.offerPeerSync(viewer,7);actor.consumeInputFreezeFeatures(viewer,7,new ActorControlWire.Features(7,ActorControlWire.PEER_SYNC_ACK));
  var reference=new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID());var trajectory=new ActorControl.Trajectory(reference,new ActorControl.Origin("test:world",0,0,0,0),ActorControl.RootMode.PEER_SYNC,0);
  assertThrows(IllegalStateException.class,()->actor.start(viewer,other,scene,trajectory,1000));assertThrows(IllegalStateException.class,()->actor.start(viewer,owner,UUID.randomUUID(),trajectory,1000));
  UUID control=actor.start(viewer,owner,scene,trajectory,1000);var set=(ActorControlWire.Set)sent.getLast();actor.acknowledge(viewer,new ActorControlWire.Ready(7,set.sequence(),control,scene));assertTrue(actor.ready(viewer,control));
  peer.stop(viewer,token);assertFalse(actor.ready(viewer,control));actor.tick();assertInstanceOf(ActorControlWire.Stop.class,sent.getLast());assertFalse(actor.update(viewer,control,trajectory,1000));
 }
 @Test void revokedConsentStopsTheControlEvenBeforeThePeerIsExplicitlyStopped(){
  UUID viewer=UUID.randomUUID(),scene=UUID.randomUUID();var owner=new ActionId("test:owner");var a=new AvatarContacts.BindingRef(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),viewer,"b".repeat(64),1);var point=new AvatarConstraints.Point(0,0,0);boolean[] consent={true};
  var peer=new ServerAvatarConstraints(v->true,(v,p)->{},()->0,e->{throw e;},(v,t,id,o,h,r)->true);PeerProgramFixture.negotiate(peer,viewer,7);PeerProgramFixture.start(peer,viewer,owner,scene,a,b,point,0,new AvatarConstraints.State(0,0,0,0,point),1000,()->consent[0]);
  var sent=new ArrayList<ActorControlWire.Message>();var actor=new ServerActorControl(v->true,(v,p)->sent.add(ActorControlWire.decode(((Wire.ActorControlData)Wire.decode(p)).payload())),()->0,(v,o,r)->true,peer::ownsFollower);actor.negotiate(viewer,7,ActorControl.VERSION);actor.offerPeerSync(viewer,7);actor.consumeInputFreezeFeatures(viewer,7,new ActorControlWire.Features(7,ActorControlWire.PEER_SYNC_ACK));
  var trajectory=new ActorControl.Trajectory(new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID()),new ActorControl.Origin("test:world",0,0,0,0),ActorControl.RootMode.PEER_SYNC,0);UUID control=actor.start(viewer,owner,scene,trajectory,1000);var set=(ActorControlWire.Set)sent.getLast();actor.acknowledge(viewer,new ActorControlWire.Ready(7,set.sequence(),control,scene));assertTrue(actor.ready(viewer,control));
  consent[0]=false;assertFalse(actor.ready(viewer,control));actor.tick();assertInstanceOf(ActorControlWire.Stop.class,sent.getLast());assertFalse(actor.update(viewer,control,trajectory,1000));
 }
}
