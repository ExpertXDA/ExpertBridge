package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UiWireTest {
 @Test void snapshotRoundTripAndEveryTruncation(){var doc=new UiDocument(new ActionId("demo:window"),UiDocument.SCHEMA,UiDocument.Node.leaf("label",UiDocument.Kind.TEXT,new UiDocument.Bounds(2,4,90,20),"Привет / Hello"));var snapshot=new UiWire.Snapshot(UUID.randomUUID(),42,1,doc);byte[] bytes=UiWire.encode(snapshot);assertEquals(snapshot,UiWire.decode(bytes));for(int i=0;i<bytes.length;i++){byte[] cut=Arrays.copyOf(bytes,i);assertThrows(IllegalArgumentException.class,()->UiWire.decode(cut));}assertThrows(IllegalArgumentException.class,()->UiWire.decode(Arrays.copyOf(bytes,bytes.length+1)));assertThrows(IllegalArgumentException.class,()->UiWire.decode(new byte[UiWire.MAX_BYTES+1]));}
}
