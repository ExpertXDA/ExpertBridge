package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BackendUiRelayTest {
 UUID player=UUID.randomUUID(),view=UUID.randomUUID();AtomicLong clock=new AtomicLong();List<Wire.Packet> client=new ArrayList<>(),backend=new ArrayList<>();
 BackendUiRelay relay=new BackendUiRelay(clock::get,(p,b)->client.add(Wire.decode(b)),(p,b)->backend.add(Wire.decode(b)));
 Wire.UiChunk chunk(long epoch){var doc=new UiDocument(new ActionId("demo:window"),UiDocument.SCHEMA,UiDocument.Node.leaf("text",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,20,10),"Hello"));return new Wire.UiChunk(epoch,view,1,0,1,UiWire.encode(new UiWire.Snapshot(view,epoch,1,doc)));}
 void connect(){relay.session(player,"one",7,true);relay.fromClient(player,new Wire.UiFeatures(7,UiDocument.SCHEMA));}
 @Test void currentBackendOwnsItsViewsAndDirectionsAreRestricted(){connect();assertFalse(relay.fromBackend(player,"two",chunk(7)));assertFalse(relay.fromBackend(player,"one",chunk(6)));assertTrue(relay.fromBackend(player,"one",chunk(7)));int before=backend.size();relay.fromClient(player,new Wire.UiAction(7,UUID.randomUUID(),1,0,"key",""));assertEquals(before,backend.size());var action=new Wire.UiAction(7,view,1,0,"key","");assertTrue(relay.fromClient(player,action));assertEquals(action,backend.getLast());assertTrue(relay.fromClient(player,chunk(7)));assertEquals(action,backend.getLast());assertFalse(relay.fromBackend(player,"one",action));assertFalse(relay.fromClient(player,new Wire.Input(7,0,new ActionId("demo:key"),EventType.PRESS)));}
 @Test void closedOrOldBackendCannotReopenTheWindow(){connect();var frame=chunk(7);relay.fromBackend(player,"one",frame);relay.fromClient(player,new Wire.UiClose(7,view));assertFalse(relay.fromBackend(player,"one",frame));relay.session(player,"two",8,true);relay.fromClient(player,new Wire.UiFeatures(8,UiDocument.SCHEMA));assertFalse(relay.fromBackend(player,"one",frame));assertFalse(relay.fromBackend(player,"two",frame));assertTrue(relay.fromBackend(player,"two",chunk(8)));relay.fromClient(player,new Wire.UiFeatures(8,0));assertFalse(relay.fromBackend(player,"two",chunk(8)));assertInstanceOf(Wire.UiClose.class,client.getLast());}
 @Test void oversizedBackendStreamClosesBothSidesWithoutPartialCommit(){connect();for(int part=0;part<22;part++)relay.fromBackend(player,"one",new Wire.UiChunk(7,view,1,part,22,new byte[24576]));assertInstanceOf(Wire.UiClose.class,client.getLast());assertInstanceOf(Wire.UiClose.class,backend.getLast());assertFalse(relay.fromBackend(player,"one",chunk(7)));}
 @Test void resetAndThousandClosuresKeepLateSnapshotsDead(){var guard=new UiSessionGuard();for(int i=0;i<1000;i++){UUID id=UUID.randomUUID();assertTrue(guard.observe(id));guard.close(id);assertFalse(guard.observe(id));}assertTrue(guard.observe(view));guard.reset();assertFalse(guard.observe(view));guard.disconnect();assertTrue(guard.observe(view));}
 @Test void requestRateLimitDoesNotBlockEmergencyDisable(){connect();relay.fromBackend(player,"one",chunk(7));for(int i=0;i<300;i++)relay.fromClient(player,new Wire.UiReady(7,view,1));relay.fromClient(player,new Wire.UiFeatures(7,0));assertEquals(new Wire.UiFeatures(7,0),backend.getLast());assertInstanceOf(Wire.UiClose.class,client.getLast());}
}
