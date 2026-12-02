package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class UiBackpressureTest {
 private UiDocument large(){var nodes=new ArrayList<UiDocument.Node>();for(int i=0;i<900;i++)nodes.add(UiDocument.Node.leaf("row"+i,UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,100,18),"x".repeat(500)));return new UiDocument(new ActionId("demo:large"),UiDocument.SCHEMA,new UiDocument.Node("root",UiDocument.Kind.PANEL,new UiDocument.Bounds(0,0,200,100),"",null,true,nodes));}
 @Test void boundedBurstAndRefillCompleteLargeSnapshotBeforeAssemblyTimeout(){long[] now={0};var sent=new ArrayList<byte[]>();UUID player=UUID.randomUUID();var service=new ServerUis(p->true,(p,b)->sent.add(b),()->now[0],e->{throw e;});service.negotiate(player,1);var owner=service.register("demo");owner.open(player,large());assertTrue(sent.isEmpty());service.tick();assertTrue(sent.stream().mapToInt(b->b.length).sum()<=256*1024);var assembly=new UiAssembly();var completed=new ArrayList<UiWire.Snapshot>();int read=0;
  for(int second=0;second<=8;second++){now[0]=second*1000L;service.tick();while(read<sent.size()){byte[] frame=sent.get(read++);assertTrue(frame.length<=Wire.MAX_BYTES);var packet=(Wire.UiChunk)Wire.decode(frame);assembly.accept(packet,now[0]).ifPresent(completed::add);}}
  assertEquals(1,completed.size());assertEquals(large(),completed.getFirst().document());
 }
 @Test void closingCancelsQueuedTreeAndControlReplyIsNotTrappedBehindBulk(){long[] now={0};var sent=new ArrayList<Wire.Packet>();UUID player=UUID.randomUUID();var service=new ServerUis(p->true,(p,b)->sent.add(Wire.decode(b)),()->now[0],e->{throw e;});service.negotiate(player,1);var owner=service.register("demo");UUID id=owner.open(player,large());service.receive(player,new Wire.UiAction(1,id,1,0,"unknown",""));assertInstanceOf(Wire.UiResult.class,sent.getLast());owner.close(player,id);service.tick();assertTrue(sent.stream().noneMatch(p->p instanceof Wire.UiChunk));assertInstanceOf(Wire.UiClose.class,sent.getLast());}
 @Test void queueRejectsThirdIndependentGroupBeforeInstallingIt(){UUID player=UUID.randomUUID();var service=new ServerUis(p->true,(p,b)->{},()->0L,e->{throw e;});service.negotiate(player,1);var owner=service.register("demo");for(int i=0;i<3;i++){var doc=new UiDocument(new ActionId("demo:hud"+i),UiDocument.SCHEMA,UiDocument.Node.leaf("text",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,100,10),"hello"),UiDocument.Surface.HUD);assertEquals(i<2,owner.hud(player,doc));}}
}
