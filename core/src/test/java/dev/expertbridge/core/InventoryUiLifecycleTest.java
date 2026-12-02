package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InventoryUiLifecycleTest {
 final UUID player=UUID.randomUUID();final AtomicLong clock=new AtomicLong();final List<Wire.Packet> sent=new ArrayList<>();
 final ServerUis service=new ServerUis(p->true,(p,b)->sent.add(Wire.decode(b)),clock::get,e->{throw e;});
 UiDocument document(String namespace,boolean enabled){return new UiDocument(new ActionId(namespace+":bag"),UiDocument.SCHEMA,new UiDocument.Node("slot",UiDocument.Kind.READ_ONLY_SLOT,new UiDocument.Bounds(0,0,18,18),"",null,enabled,List.of()),UiDocument.Surface.PLAYER_INVENTORY);}
 List<UiWire.Snapshot> drain(){service.tick();var assembly=new UiAssembly();var result=new ArrayList<UiWire.Snapshot>();for(var packet:sent)if(packet instanceof Wire.UiChunk chunk)assembly.accept(chunk,clock.get()).ifPresent(result::add);sent.clear();return result;}
 void ready(UiWire.Snapshot snapshot){service.receive(player,new Wire.UiReady(7,snapshot.session(),snapshot.revision()));}
 @Test void grantsSurviveScreenCloseAndOldInstanceCannotCloseOrMutateNewOne(){
  service.negotiate(player,7);var one=service.register("one");var two=service.register("two");var closed=new ArrayList<Uis.Closed>();one.onClose(closed::add);two.onClose(closed::add);
  assertTrue(one.inventory(player,document("one",true)));assertTrue(two.inventory(player,document("two",true)));assertTrue(drain().isEmpty());
  UUID first=UUID.randomUUID();service.receive(player,new Wire.UiInventoryOpen(7,first));var old=drain();assertEquals(2,old.size());for(var view:old){assertEquals(first,view.screenContext());ready(view);}
  service.receive(player,new Wire.UiInventoryClose(7,first));assertEquals(2,closed.size());assertTrue(drain().isEmpty());
  UUID second=UUID.randomUUID();service.receive(player,new Wire.UiInventoryOpen(7,second));var current=drain();assertEquals(2,current.size());assertTrue(current.stream().allMatch(s->s.screenContext().equals(second)&&old.stream().noneMatch(o->o.session().equals(s.session()))));current.forEach(this::ready);
  service.receive(player,new Wire.UiInventoryClose(7,first));for(var view:old)service.receive(player,new Wire.UiClose(7,view.session()));assertEquals(2,closed.size());
  var currentOne=current.stream().filter(s->s.document().template().value().startsWith("one:")).findFirst().orElseThrow();assertTrue(one.current(player,currentOne.session(),1));two.close();assertTrue(one.current(player,currentOne.session(),1));assertEquals(3,closed.size());
 }
 @Test void rejectedGroupDoesNotReopenEveryTickAndOtherOwnerKeepsWorking(){
  service.negotiate(player,7);var one=service.register("one");var two=service.register("two");one.inventory(player,document("one",true));two.inventory(player,document("two",true));UUID context=UUID.randomUUID();service.receive(player,new Wire.UiInventoryOpen(7,context));var original=drain();var rejected=original.stream().filter(s->s.document().template().value().startsWith("one:")).findFirst().orElseThrow();service.receive(player,new Wire.UiClose(7,rejected.session()));
  for(int i=0;i<100;i++){clock.addAndGet(50);assertTrue(drain().isEmpty());}assertTrue(one.inventory(player,document("one",true)));assertTrue(drain().isEmpty());
  assertTrue(one.inventory(player,document("one",false)));var replacement=drain();assertEquals(1,replacement.size());assertNotEquals(rejected.session(),replacement.getFirst().session());
 }
 @Test void thirdGrantAndUpdatesAreRetainedUnderQueueBackpressure(){
  service.negotiate(player,7);UUID context=UUID.randomUUID();service.receive(player,new Wire.UiInventoryOpen(7,context));var owners=new ArrayList<Uis.Owner>();for(String namespace:List.of("one","two","three")){var owner=service.register(namespace);owners.add(owner);assertTrue(owner.inventory(player,document(namespace,true)));}
  var first=drain();assertEquals(2,first.size());var delayed=drain();assertEquals(1,delayed.size());assertEquals(new ActionId("three:bag"),delayed.getFirst().document().template());
  var changed=document("three",false);assertTrue(owners.get(2).inventory(player,changed));assertEquals(changed,drain().getFirst().document());
 }
 @Test void thousandScreenCyclesDoNotDuplicateGrantsAndShutdownClosesExactlyOnce(){
  service.negotiate(player,7);var owner=service.register("one");owner.inventory(player,document("one",true));var closed=new ArrayList<Uis.Closed>();owner.onClose(closed::add);var seen=new HashSet<UUID>();
  for(int i=0;i<1000;i++){UUID context=UUID.randomUUID();service.receive(player,new Wire.UiInventoryOpen(7,context));var views=drain();assertEquals(1,views.size());assertTrue(seen.add(views.getFirst().session()));service.receive(player,new Wire.UiInventoryClose(7,context));drain();clock.addAndGet(100);}
  assertEquals(1000,closed.size());owner.close();service.disconnect(player);assertEquals(1000,closed.size());assertTrue(drain().isEmpty());
 }
 @Test void openFloodIsBoundedButForcedCloseStillRuns(){service.negotiate(player,7);var owner=service.register("one");owner.inventory(player,document("one",true));var events=new ArrayList<Uis.Closed>();owner.onClose(events::add);UUID last=null;for(int i=0;i<100;i++){UUID context=UUID.randomUUID();service.receive(player,new Wire.UiInventoryOpen(7,context));if(i<20)last=context;drain();}assertEquals(19,events.size());service.receive(player,new Wire.UiInventoryClose(7,last));assertEquals(20,events.size());clock.set(1000);service.receive(player,new Wire.UiInventoryOpen(7,UUID.randomUUID()));assertEquals(1,drain().size());}
}
