package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class WheelInputTest {
 ActionDefinition action(String name,int key){return new ActionDefinition(new ActionId("test:"+name),"Wheel",name,"Wheel action",Set.of(EventType.PRESS),List.of(key),Scope.BACKEND);}
 @Test void availableWheelConsumesAndRevokedWheelPreservesHotbar(){var out=new ArrayList<ActionId>();var e=new InputEngine(250,300,(id,t)->out.add(id));var up=action("up",-9);assertFalse(e.scroll(1,1000));e.configure(List.of(new InputEngine.Bound(up,List.of(-9))));assertTrue(e.scroll(1,1000));assertEquals(List.of(up.id()),out);e.configure(List.of());assertFalse(e.scroll(1,1001));assertEquals(1,out.size());}
 @Test void fractionalDirectionFiniteAndRateBoundaries(){var out=new ArrayList<ActionId>();var e=new InputEngine(250,300,(id,t)->out.add(id));var up=action("up",-9);var down=action("down",-10);e.configure(List.of(new InputEngine.Bound(up,List.of(-9)),new InputEngine.Bound(down,List.of(-10))));assertFalse(e.scroll(Double.NaN,1000));assertFalse(e.scroll(Double.POSITIVE_INFINITY,1000));assertTrue(e.scroll(.5,1000));assertTrue(out.isEmpty());e.scroll(.5,1001);assertEquals(List.of(up.id()),out);e.scroll(-1,1002);assertEquals(down.id(),out.getLast());e.scroll(100000,1003);assertEquals(12,out.size());e.scroll(1,1004);assertEquals(12,out.size());e.scroll(1,2000);assertEquals(13,out.size());}
 @Test void modifierWheelRequiresHeldModifier(){var out=new ArrayList<ActionId>();var e=new InputEngine(250,300,(id,t)->out.add(id));var up=action("up",-9);e.configure(List.of(new InputEngine.Bound(up,List.of(342,-9))));assertFalse(e.scroll(1,1000));e.key(342,1,1001);assertTrue(e.scroll(1,1002));assertEquals(1,out.size());e.key(342,0,1003);assertFalse(e.scroll(1,1004));}
 @Test void wheelCapabilityDoesNotBreakOlderClients(){assertFalse(BridgeServer.wheelVersion("1.1.0-dev.4"));assertTrue(BridgeServer.wheelVersion("1.1.0-dev.5"));assertTrue(BridgeServer.wheelVersion("1.1.0-dev.5+build"));assertTrue(BridgeServer.wheelVersion("1.1.0"));assertTrue(BridgeServer.wheelVersion("1.2.0"));assertFalse(BridgeServer.wheelVersion("1.1.0-dev.999999999999999999"));assertFalse(BridgeServer.wheelVersion("bad"));}
}
