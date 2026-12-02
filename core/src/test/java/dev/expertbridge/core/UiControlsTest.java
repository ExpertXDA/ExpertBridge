package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UiControlsTest {
 UiDocument.Node slider(){return UiNodes.node("volume",UiDocument.Kind.SLIDER).number(0.5,0,1,0.1).text("Громкость").tooltip("Изменение после отпускания").action(new ActionId("demo:volume")).build();}
 @Test void typedPropertiesRoundTripWithEveryTruncation(){var doc=new UiDocument(new ActionId("demo:settings"),UiDocument.SCHEMA,slider());var snapshot=new UiWire.Snapshot(UUID.randomUUID(),7,1,doc);byte[] wire=UiWire.encode(snapshot);assertEquals(snapshot,UiWire.decode(wire));for(int i=0;i<wire.length;i++){byte[] cut=Arrays.copyOf(wire,i);assertThrows(IllegalArgumentException.class,()->UiWire.decode(cut));}}
 @Test void numericRangeRejectsNaNUnalignedAndOversizedValues(){var node=slider();for(String invalid:List.of("NaN","Infinity","-0.1","1.1","0.55","1e200","","0.5000000001junk"))assertFalse(UiSupport.actionValue(node,invalid),invalid);assertTrue(UiSupport.actionValue(node,"0.3"));assertThrows(IllegalArgumentException.class,()->new UiDocument.Numeric(0.5,0,1,-0.1));assertThrows(IllegalArgumentException.class,()->new UiDocument.Numeric(0.5,0,1,1e-12));assertThrows(IllegalArgumentException.class,()->UiNodes.node("bad",UiDocument.Kind.SLIDER).build());assertThrows(IllegalArgumentException.class,()->UiNodes.node("bad",UiDocument.Kind.TEXT).checked(true).build());}
 @Test void serverRejectsInvalidValueBeforeCallingPluginAndReportsCapabilities(){UUID player=UUID.randomUUID();var replies=new ArrayList<Wire.Packet>();var service=new ServerUis(p->true,(p,b)->replies.add(Wire.decode(b)),()->0L,e->{throw e;});assertTrue(service.capabilities(player).isEmpty());service.negotiate(player,7);var owner=service.register("demo");var doc=new UiDocument(new ActionId("demo:settings"),UiDocument.SCHEMA,slider());assertTrue(service.capabilities(player).orElseThrow().supports(doc));UUID session=owner.open(player,doc);service.receive(player,new Wire.UiReady(7,session,1));var received=new ArrayList<Uis.Action>();owner.onAction(received::add);service.receive(player,new Wire.UiAction(7,session,1,0,"volume","0.55"));assertTrue(received.isEmpty());assertEquals(Uis.Outcome.INVALID,((Wire.UiResult)replies.getLast()).outcome());service.receive(player,new Wire.UiAction(7,session,1,1,"volume","0.7"));assertEquals(1,received.size());}
 @Test void builderReuseCannotMutateBuiltNodeAndCapabilitiesAreImmutable(){var builder=UiNodes.node("root",UiDocument.Kind.COLUMN).add(slider());var before=builder.build();builder.add(UiDocument.Node.leaf("label",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,20,10),"other"));assertEquals(1,before.children().size());var set=new HashSet<>(Set.of(UiDocument.Kind.TEXT));var map=new EnumMap<UiDocument.Surface,Set<UiDocument.Kind>>(UiDocument.Surface.class);map.put(UiDocument.Surface.WINDOW,set);var caps=new UiCapabilities(UiDocument.SCHEMA,map,1,1,1,1024);set.clear();assertTrue(caps.components().get(UiDocument.Surface.WINDOW).contains(UiDocument.Kind.TEXT));assertThrows(UnsupportedOperationException.class,()->caps.components().clear());}

 @Test void continuousNumericRequiresSchema27AndCannotDowngrade(){
  var node=UiNodes.node("continuous",UiDocument.Kind.SLIDER).number(.123456789,0,1,0).action(new ActionId("demo:continuous")).build();
  var numeric=(UiDocument.Numeric)node.control();assertTrue(numeric.accepts(.987654321));assertEquals(.987654321,numeric.snap(.987654321));assertFalse(numeric.accepts(Double.NaN));
  var doc=new UiDocument(new ActionId("demo:settings"),27,node);UiSupport.validate(doc);assertEquals(27,doc.minimumSchema());
  assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),26,node));
  var old=new UiCapabilities(26,Map.of(UiDocument.Surface.WINDOW,UiSupport.components(UiDocument.Surface.WINDOW,26)),1024,64,64,524288);assertFalse(old.supports(doc));
  var snapshot=new UiWire.Snapshot(UUID.randomUUID(),1,1,doc);assertEquals(snapshot,UiWire.decode(UiWire.encode(snapshot)));
  assertThrows(IllegalArgumentException.class,()->UiWire.encode(snapshot,26));
 }
}
