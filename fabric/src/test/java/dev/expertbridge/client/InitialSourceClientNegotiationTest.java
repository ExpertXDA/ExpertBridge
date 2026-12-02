package dev.expertbridge.client;
import dev.expertbridge.api.*;import dev.expertbridge.core.*;import java.util.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
/** Real mapped ClientAvatars.receive; explicit network/world endpoints, no native/network proof. */
class InitialSourceClientNegotiationTest {
 long responses(){return AvatarStanceMappedFixture.Bridge.sent.stream().filter(p->p instanceof Wire.AvatarData).map(p->AvatarWire.decode(((Wire.AvatarData)p).payload())).filter(p->p instanceof AvatarWire.InitialSourceFeatures).count();}
 AvatarWire.Features offer(long epoch,int version,Set<Avatars.Capability> caps){return new AvatarWire.Features(epoch,new Avatars.Support(version,caps));}
 long streamResponses(){return AvatarStanceMappedFixture.Bridge.sent.stream().filter(p->p instanceof Wire.AvatarData).map(p->AvatarWire.decode(((Wire.AvatarData)p).payload())).filter(p->p instanceof AvatarWire.Features f&&f.support().version()==AvatarWire.INITIAL_STREAM_ACK_VERSION).count();}
 @Test void streamOfferIsEpochScopedAndAcknowledgedOnlyOnce()throws Exception{
  var f=new AvatarStanceMappedFixture();f.receive(offer(2,AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of()));f.receive(offer(1,AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of(Avatars.Capability.FIRST_PERSON)));assertEquals(0,streamResponses());
  f.receive(offer(1,AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of()));f.receive(offer(1,AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of()));assertEquals(1,streamResponses());
  AvatarStanceMappedFixture.invoke(f.registry,"reset",new Class[]{});AvatarStanceMappedFixture.Bridge.epoch=2;f.receive(offer(1,AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of()));f.receive(offer(2,AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of()));assertEquals(2,streamResponses());
 }
 @Test void noOfferInactiveStaleAndOrdinaryFeaturesNeverRespond()throws Exception{
  var f=new AvatarStanceMappedFixture();assertEquals(0,responses());f.receive(offer(1,7,Set.of()));f.receive(offer(2,8,Set.of()));f.receive(offer(1,8,Set.of(Avatars.Capability.STATIC_QUADS)));f.receive(new AvatarWire.InitialSourceFeatures(1));assertEquals(0,responses());
  AvatarStanceMappedFixture.Bridge.connected=false;f.receive(offer(1,8,Set.of()));assertEquals(0,responses());AvatarStanceMappedFixture.Bridge.connected=true;f.receive(offer(1,8,Set.of()));assertEquals(1,responses());f.receive(offer(1,8,Set.of()));assertEquals(1,responses());
  AvatarStanceMappedFixture.invoke(f.registry,"reset",new Class[]{});AvatarStanceMappedFixture.Bridge.epoch=2;f.receive(offer(1,8,Set.of()));assertEquals(1,responses());f.receive(offer(2,8,Set.of()));assertEquals(2,responses());
 }
 @Test void legacyActualReceiveIgnoresValidOfferWithoutEffects()throws Exception{
  new AvatarStanceMappedFixture();var loader=new AvatarStanceMappedFixture.FixtureLoader();String current="dev/expertbridge/client/ClientAvatars",legacy="dev/expertbridge/client/LegacyClientAvatars46";
  for(var e:new ArrayList<>(loader.originals.entrySet()))if(e.getValue().equals(current)||e.getValue().startsWith(current+"$")){
   if(e.getValue().endsWith("$InitialGate")||e.getValue().endsWith("$InitialFrame"))continue;
   String from=e.getValue().replace(current,legacy);loader.originals.put(e.getKey(),from);loader.map.put(from,e.getKey().replace('.','/'));
  }
  Class<?> registry=loader.loadClass("dev.expertbridge.client.OfflineStanceRegistry");AvatarStanceMappedFixture.invoke(registry,"reset",new Class[]{});int before=AvatarStanceMappedFixture.Bridge.sent.size();
  AvatarStanceMappedFixture.invoke(registry,"receive",new Class[]{byte[].class},AvatarWire.encode(offer(1,8,Set.of())));assertEquals(before,AvatarStanceMappedFixture.Bridge.sent.size());assertTrue(((Map<?,?>)AvatarStanceMappedFixture.field(registry,"bindings").get(null)).isEmpty());
  AvatarStanceMappedFixture.invoke(registry,"receive",new Class[]{byte[].class},AvatarWire.encode(offer(1,AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of())));assertEquals(before,AvatarStanceMappedFixture.Bridge.sent.size());
 }
}
