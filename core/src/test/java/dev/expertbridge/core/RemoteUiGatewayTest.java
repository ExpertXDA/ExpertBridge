package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RemoteUiGatewayTest {
 @Test void authenticatedBackendWindowWaitsForCapabilitiesAndRejectsReplayWrongTokenAndOldEpoch(){
  UUID player=UUID.randomUUID(),token=UUID.randomUUID();String secret=Base64.getEncoder().encodeToString(new byte[32]);var wire=new InternalWire(secret,"one");var sent=new ArrayList<InternalWire.Frame>();var remote=new RemoteApi("one",secret,(p,b)->sent.add(wire.decode(b)),e->{throw e;});remote.join(player);var challenge=sent.getFirst().token();byte[] nonce=ByteBuffer.allocate(16).putLong(challenge.getMostSignificantBits()).putLong(challenge.getLeastSignificantBits()).array();remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.SYNC,player,token,0,nonce)));
  var owner=remote.uis().register("demo");var document=new UiDocument(new ActionId("demo:window"),UiDocument.SCHEMA,UiNodes.node("button",UiDocument.Kind.BUTTON).action(new ActionId("demo:run")).build());assertThrows(IllegalStateException.class,()->owner.open(player,document));
  byte[] active=ByteBuffer.allocate(11).put((byte)ClientState.ACTIVE.ordinal()).putLong(7).put((byte)0).put((byte)0).array();remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.STATE,player,token,1,active)));assertFalse(remote.uis().supported(player));
  send(remote,wire,player,UUID.randomUUID(),2,new Wire.UiFeatures(7,UiDocument.SCHEMA));assertFalse(remote.uis().supported(player));send(remote,wire,player,token,3,new Wire.UiFeatures(7,UiDocument.SCHEMA));assertTrue(remote.uis().supported(player));UUID session=owner.open(player,document);remote.tick();assertTrue(sent.stream().anyMatch(f->f.kind()==InternalWire.UI&&Wire.decode(f.payload()) instanceof Wire.UiChunk));
  var actions=new ArrayList<Uis.Action>();var closed=new ArrayList<Uis.Closed>();owner.onAction(actions::add);owner.onClose(closed::add);send(remote,wire,player,token,4,new Wire.UiReady(7,session,1));var request=new Wire.UiAction(7,session,1,0,"button","");send(remote,wire,player,token,5,request);send(remote,wire,player,token,6,request);assertEquals(1,actions.size());send(remote,wire,player,token,7,new Wire.UiAction(6,session,1,1,"button",""));assertEquals(1,actions.size());
  byte[] denied=ByteBuffer.allocate(11).put((byte)ClientState.DENIED.ordinal()).putLong(7).put((byte)0).put((byte)0).array();remote.receive(player,wire.encode(new InternalWire.Frame(InternalWire.STATE,player,token,8,denied)));assertEquals(1,closed.size());assertEquals(Uis.CloseReason.CONSENT_REVOKED,closed.getFirst().reason());assertFalse(remote.uis().supported(player));
 }
 void send(RemoteApi api,InternalWire wire,UUID player,UUID token,long seq,Wire.Packet packet){api.receive(player,wire.encode(new InternalWire.Frame(InternalWire.UI,player,token,seq,Wire.encode(packet))));}
}
