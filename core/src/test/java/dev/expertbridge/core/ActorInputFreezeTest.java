package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActorInputFreezeTest {
 @Test void freezeNeedsExplicitCurrentOfferAndPreservesStagedAcknowledgements(){
  UUID player=UUID.randomUUID(),scene=UUID.randomUUID();var owner=new ActionId("test:freeze");var ref=new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID());var origin=new ActorControl.Origin("test:world",0,0,0,0);var desired=new ActorControl.Trajectory(ref,origin,ActorControl.RootMode.INPUT_FREEZE,0);
  var sent=new ArrayList<ActorControlWire.Message>();var service=new ServerActorControl(id->true,(id,bytes)->sent.add(ActorControlWire.decode(((Wire.ActorControlData)Wire.decode(bytes)).payload())),()->0,(v,o,r)->true);
  assertEquals(10,ActorControl.VERSION);assertEquals(0,ActorControl.RootMode.OFFSET.ordinal());assertEquals(1,ActorControl.RootMode.PROFILE_ROOT.ordinal());assertEquals(2,ActorControl.RootMode.INPUT_SCALE.ordinal());assertEquals(3,ActorControl.RootMode.SERVER_FOLLOW.ordinal());assertEquals(4,ActorControl.RootMode.INPUT_FREEZE.ordinal());assertEquals(5,ActorControl.RootMode.PEER_SYNC.ordinal());assertEquals(6,ActorControl.RootMode.PEER_SYNC_NOCLIP.ordinal());
  service.negotiate(player,7,ActorControl.VERSION);assertTrue(service.supported(player));
  assertTrue(service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(7,ActorControlWire.INPUT_FREEZE_ACK)));assertFalse(service.inputFreezeSupported(player));
  assertThrows(UnsupportedOperationException.class,()->service.prepare(player,owner,scene,desired,0,1000));assertTrue(sent.isEmpty());
  service.offerInputFreeze(player,7);assertEquals(new ActorControlWire.Features(7,ActorControlWire.INPUT_FREEZE_OFFER),sent.getLast());
  service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(6,ActorControlWire.INPUT_FREEZE_ACK));assertFalse(service.inputFreezeSupported(player));
  service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(7,ActorControlWire.INPUT_FREEZE_ACK));assertTrue(service.inputFreezeSupported(player));
  UUID token=service.prepare(player,owner,scene,desired,0,1000);var staged=assertInstanceOf(ActorControlWire.Set.class,sent.getLast());assertEquals(ActorControl.RootMode.INPUT_SCALE,staged.trajectory().mode());assertFalse(service.preparationReady(player,token));
  service.acknowledge(player,new ActorControlWire.Ready(7,staged.sequence(),token,scene));assertTrue(service.preparationReady(player,token));assertTrue(service.activatePrepared(player,token,1000));
  var applied=assertInstanceOf(ActorControlWire.Set.class,sent.getLast());assertEquals(ActorControl.RootMode.INPUT_FREEZE,applied.trajectory().mode());assertFalse(service.ready(player,token));service.acknowledge(player,new ActorControlWire.Ready(7,applied.sequence(),token,scene));assertTrue(service.ready(player,token));
  service.disconnect(player);service.negotiate(player,8,ActorControl.VERSION);assertFalse(service.inputFreezeSupported(player));assertThrows(UnsupportedOperationException.class,()->service.start(player,owner,scene,desired,1000));
 }
 @Test void reentrantOfferFailureCannotRestoreAStaleCapability(){
  UUID player=UUID.randomUUID();ServerActorControl[] holder=new ServerActorControl[1];holder[0]=new ServerActorControl(id->true,(id,bytes)->{holder[0].disconnect(player);holder[0].negotiate(player,8,ActorControl.VERSION);throw new IllegalStateException("transport");},()->0,(v,o,r)->true);
  holder[0].negotiate(player,7,ActorControl.VERSION);assertThrows(IllegalStateException.class,()->holder[0].offerInputFreeze(player,7));assertFalse(holder[0].inputFreezeSupported(player));
  holder[0].consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(7,ActorControlWire.INPUT_FREEZE_ACK));assertFalse(holder[0].inputFreezeSupported(player));
 }
 @Test void exactPeerSyncIsIndependentlyNegotiatedAndNotGrantedByFreeze(){
  UUID player=UUID.randomUUID(),scene=UUID.randomUUID();var owner=new ActionId("test:sync");var ref=new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID());var trajectory=new ActorControl.Trajectory(ref,new ActorControl.Origin("test:world",0,0,0,0),ActorControl.RootMode.PEER_SYNC,0);var sent=new ArrayList<ActorControlWire.Message>();
  var service=new ServerActorControl(id->true,(id,bytes)->sent.add(ActorControlWire.decode(((Wire.ActorControlData)Wire.decode(bytes)).payload())),()->0,(v,o,r)->true,(v,o,s)->true);service.negotiate(player,7,ActorControl.VERSION);
  service.offerInputFreeze(player,7);service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(7,ActorControlWire.INPUT_FREEZE_ACK));assertTrue(service.inputFreezeSupported(player));assertFalse(service.peerSyncSupported(player));
  assertTrue(service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(7,ActorControlWire.PEER_SYNC_ACK)));assertFalse(service.peerSyncSupported(player));assertThrows(UnsupportedOperationException.class,()->service.prepare(player,owner,scene,trajectory,0,1000));
  service.offerPeerSync(player,7);service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(6,ActorControlWire.PEER_SYNC_ACK));assertFalse(service.peerSyncSupported(player));service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(7,ActorControlWire.PEER_SYNC_ACK));assertTrue(service.peerSyncSupported(player));
  UUID token=service.prepare(player,owner,scene,trajectory,0,1000);var first=(ActorControlWire.Set)sent.getLast();assertEquals(ActorControl.RootMode.INPUT_SCALE,first.trajectory().mode());service.acknowledge(player,new ActorControlWire.Ready(7,first.sequence(),token,scene));assertTrue(service.activatePrepared(player,token,1000));var actual=(ActorControlWire.Set)sent.getLast();assertEquals(ActorControl.RootMode.PEER_SYNC,actual.trajectory().mode());assertFalse(service.ready(player,token));service.acknowledge(player,new ActorControlWire.Ready(7,actual.sequence(),token,scene));assertTrue(service.ready(player,token));
  service.disconnect(player);service.negotiate(player,8,ActorControl.VERSION);assertFalse(service.peerSyncSupported(player));
 }
 @Test void noclipSyncRequiresItsOwnOfferAndCurrentPeerAuthority(){
  UUID player=UUID.randomUUID(),scene=UUID.randomUUID();var owner=new ActionId("test:noclip");var reference=new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID());var trajectory=new ActorControl.Trajectory(reference,new ActorControl.Origin("test:world",0,0,0,0),ActorControl.RootMode.PEER_SYNC_NOCLIP,0);boolean[] consent={true};var sent=new ArrayList<ActorControlWire.Message>();
  var service=new ServerActorControl(id->true,(id,bytes)->sent.add(ActorControlWire.decode(((Wire.ActorControlData)Wire.decode(bytes)).payload())),()->0,(v,o,r)->true,(v,o,s)->consent[0]);service.negotiate(player,7,ActorControl.VERSION);
  service.offerPeerSync(player,7);service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(7,ActorControlWire.PEER_SYNC_ACK));assertTrue(service.peerSyncSupported(player));assertFalse(service.peerSyncNoclipSupported(player));
  assertThrows(UnsupportedOperationException.class,()->service.prepare(player,owner,scene,trajectory,0,1000));service.offerPeerSyncNoclip(player,7);service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(6,ActorControlWire.PEER_SYNC_NOCLIP_ACK));assertFalse(service.peerSyncNoclipSupported(player));service.consumeInputFreezeFeatures(player,7,new ActorControlWire.Features(7,ActorControlWire.PEER_SYNC_NOCLIP_ACK));assertTrue(service.peerSyncNoclipSupported(player));
  UUID token=service.prepare(player,owner,scene,trajectory,0,1000);var staged=(ActorControlWire.Set)sent.getLast();service.acknowledge(player,new ActorControlWire.Ready(7,staged.sequence(),token,scene));assertTrue(service.activatePrepared(player,token,1000));var actual=(ActorControlWire.Set)sent.getLast();assertEquals(ActorControl.RootMode.PEER_SYNC_NOCLIP,actual.trajectory().mode());service.acknowledge(player,new ActorControlWire.Ready(7,actual.sequence(),token,scene));assertTrue(service.ready(player,token));
  consent[0]=false;service.tick();assertInstanceOf(ActorControlWire.Stop.class,sent.getLast());assertFalse(service.ready(player,token));service.disconnect(player);service.negotiate(player,8,ActorControl.VERSION);assertFalse(service.peerSyncNoclipSupported(player));
 }
}
