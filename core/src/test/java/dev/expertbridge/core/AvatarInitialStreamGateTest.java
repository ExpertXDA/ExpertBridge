package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AvatarInitialStreamGateTest {
 final UUID viewer=UUID.randomUUID(),actor=UUID.randomUUID();final ActionId owner=new ActionId("test:stream");
 final ActorControl.Reference source=new ActorControl.Reference(UUID.randomUUID(),1,UUID.randomUUID());
 final List<AvatarWire.Message> sent=new ArrayList<>();boolean streamOwned=true;
 final ServerAvatars service=new ServerAvatars(v->true,(v,p)->sent.add(AvatarWire.decode(((Wire.AvatarData)Wire.decode(p)).payload())),()->0,new ServerAvatars.SourceAuthority(){
  public boolean owns(UUID v,ActionId o,UUID a,ActorControl.Reference r){return v.equals(viewer)&&o.equals(owner)&&a.equals(actor)&&r.equals(source);}
  public boolean ownsAvatarStream(UUID v,ActionId o,UUID a,ActorControl.Reference r){return streamOwned&&owns(v,o,a,r);}
 });
 Avatars.Support support(){return new Avatars.Support(Avatars.VERSION,EnumSet.allOf(Avatars.Capability.class));}
 AvatarWire.Features feature(long epoch,int v){return new AvatarWire.Features(epoch,new Avatars.Support(v,Set.of()));}
 Avatars.Binding bind(){service.negotiate(viewer,7,support());service.offerInitialSource(viewer,7);service.initialSourceFeatures(viewer,7);String hash=service.registerProfile(owner,new Avatars.Profile("body",Avatars.Mode.REPLACE,Set.of(),List.of(),new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW,1D),Avatars.RootAnchor.CENTER,0,"",1)));return service.bindDormant(viewer,actor,owner,hash,1000,new Avatars.Placement("minecraft:overworld",0,64,0,0,1));}
 @Test void needsBothOfferedCapabilityAndOwnedStream(){
  var b=bind();assertFalse(service.initialStreamSourceSupported(viewer));
  assertTrue(service.consumeInitialStreamFeatures(viewer,7,feature(7,AvatarWire.INITIAL_STREAM_ACK_VERSION)));assertFalse(service.initialStreamSourceSupported(viewer));
  service.offerInitialStream(viewer,7);service.consumeInitialStreamFeatures(viewer,7,feature(6,AvatarWire.INITIAL_STREAM_ACK_VERSION));assertFalse(service.initialStreamSourceSupported(viewer));
  service.consumeInitialStreamFeatures(viewer,7,feature(7,AvatarWire.INITIAL_STREAM_ACK_VERSION));assertTrue(service.initialStreamSourceSupported(viewer));
  streamOwned=false;assertFalse(service.revealInitialStreamSource(viewer,b.token(),source));streamOwned=true;
  assertFalse(service.revealInitialStreamSource(UUID.randomUUID(),b.token(),source));assertTrue(service.revealInitialStreamSource(viewer,b.token(),source));
  var assigned=sent.stream().filter(AvatarWire.GatedBind.class::isInstance).map(AvatarWire.GatedBind.class::cast).reduce((x,y)->y).orElseThrow();assertEquals(source,assigned.source());assertFalse(service.bindingReady(viewer,b.token()));
  service.ready(viewer,new AvatarWire.Ready(7,assigned.binding()));assertTrue(service.bindingReady(viewer,b.token()));
  service.negotiate(viewer,8,support());assertFalse(service.initialStreamSourceSupported(viewer));assertFalse(service.revealInitialStreamSource(viewer,b.token(),source));
 }
 @Test void reservedMessagesNeverRenegotiateOrAdmitNonemptyCapabilities(){
  bind();service.offerInitialStream(viewer,7);assertTrue(service.consumeInitialStreamFeatures(viewer,7,feature(7,AvatarWire.INITIAL_STREAM_OFFER_VERSION)));
  var forged=new AvatarWire.Features(7,new Avatars.Support(AvatarWire.INITIAL_STREAM_ACK_VERSION,Set.of(Avatars.Capability.FIRST_PERSON)));assertTrue(service.consumeInitialStreamFeatures(viewer,7,forged));assertFalse(service.initialStreamSourceSupported(viewer));assertEquals(Avatars.VERSION,service.support(viewer).version());
 }
 @Test void failedOldOfferCannotEraseReentrantNewEpochOffer(){
  ServerAvatars[] ref=new ServerAvatars[1];boolean[] first={true};RuntimeException failure=new RuntimeException("old offer failed");
  ref[0]=new ServerAvatars(v->true,(v,p)->{var m=AvatarWire.decode(((Wire.AvatarData)Wire.decode(p)).payload());if(first[0]&&m instanceof AvatarWire.Features f&&f.support().version()==AvatarWire.INITIAL_STREAM_OFFER_VERSION){first[0]=false;ref[0].negotiate(viewer,8,support());ref[0].offerInitialSource(viewer,8);ref[0].initialSourceFeatures(viewer,8);ref[0].offerInitialStream(viewer,8);ref[0].consumeInitialStreamFeatures(viewer,8,feature(8,AvatarWire.INITIAL_STREAM_ACK_VERSION));throw failure;}},()->0);
  ref[0].negotiate(viewer,7,support());assertSame(failure,assertThrows(RuntimeException.class,()->ref[0].offerInitialStream(viewer,7)));assertTrue(ref[0].initialStreamSourceSupported(viewer));
 }
}
