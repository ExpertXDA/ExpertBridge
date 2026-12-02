package dev.expertbridge.core;
import dev.expertbridge.api.*;import java.util.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class RelativeOfferDirectionTest {
 @Test void actualReceiveRejectsReflectedServerOffersWithoutRevokingAvatarSupport(){
  UUID viewer=UUID.randomUUID();List<Wire.Packet> sent=new ArrayList<>();
  var bridge=new BridgeServer("network","backend","1.0.0",128,100,5000,new BridgeServer.Transport(){public void send(UUID p,byte[] bytes){sent.add(Wire.decode(bytes));}public void warn(UUID p,ClientState state){}},()->1000L,e->{throw e;});
  bridge.register(new ActionDefinition(new ActionId("test:open"),"Test","Open","Open",Set.of(EventType.PRESS),List.of(86),Scope.BACKEND));
  bridge.connect(viewer);bridge.receive(viewer,Wire.encode(new Wire.Hello(1,"1.3.0")));
  long epoch=sent.stream().filter(Wire.Welcome.class::isInstance).map(Wire.Welcome.class::cast).findFirst().orElseThrow().epoch();
  bridge.receive(viewer,Wire.encode(new Wire.Consent(epoch,true)));
  long revision=sent.stream().filter(Wire.Manifest.class::isInstance).map(Wire.Manifest.class::cast).mapToLong(Wire.Manifest::revision).max().orElseThrow();
  bridge.receive(viewer,Wire.encode(new Wire.Ack(epoch,revision)));assertEquals(ClientState.ACTIVE,bridge.state(viewer));
  for(int version:List.of(8,9,10)){send(bridge,viewer,new AvatarWire.Features(epoch,new Avatars.Support(version,Set.of())));assertEquals(Avatars.Support.none(),bridge.avatars().support(viewer));}
  var supported=new Avatars.Support(Avatars.VERSION,Set.of());send(bridge,viewer,new AvatarWire.Features(epoch,supported));assertEquals(supported,bridge.avatars().support(viewer));
  send(bridge,viewer,new AvatarWire.InitialSourceFeatures(epoch));assertTrue(bridge.avatars().initialSourceSupported(viewer));
  for(int version:List.of(8,9,10)){
   int count=sent.size();send(bridge,viewer,new AvatarWire.Features(epoch,new Avatars.Support(version,Set.of())));
   assertEquals(supported,bridge.avatars().support(viewer));assertTrue(bridge.avatars().initialSourceSupported(viewer));assertEquals(count,sent.size());
  }
  // A genuine unsupported CLIENT schema is still rejected normally, not silently accepted.
  send(bridge,viewer,new AvatarWire.Features(epoch,new Avatars.Support(0,Set.of())));assertEquals(Avatars.Support.none(),bridge.avatars().support(viewer));
 }
 static void send(BridgeServer bridge,UUID viewer,AvatarWire.Message message){bridge.receive(viewer,Wire.encode(new Wire.AvatarData(AvatarWire.encode(message))));}
}