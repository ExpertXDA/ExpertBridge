package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
final class ContextInputTest {
 private static ActionId id(String s){return new ActionId("test:"+s);}
 private final List<String> events=new ArrayList<>();
 private final ContextInput engine=new ContextInput((id,t)->events.add(id+" "+t));
 private void setup(){engine.configure(List.of(new InputContext(id("context"),Set.of(id("a"),id("b")),Set.of(id("left"),id("one")),id("b"),id("up"),id("down"),id("cocoon"),Map.of(id("left"),id("cancel")))),Map.of(id("a"),List.of(82),id("b"),List.of(342),id("left"),List.of(-1),id("one"),List.of(49),id("cocoon"),List.of(86)));}
 @Test void immediateModeAndPressOwnership(){setup();assertTrue(engine.key(82,1,false));assertTrue(events.contains("test:a PRESS"));assertTrue(engine.key(-1,1,false));engine.key(82,0,false);assertTrue(engine.key(-1,2,false));assertTrue(engine.key(-1,0,false));assertFalse(engine.key(-1,1,false));assertEquals(1,events.stream().filter(s->s.equals("test:left PRESS")).count());}
 @Test void twoModesAndModifier(){setup();engine.key(82,1,false);engine.key(342,1,false);assertFalse(engine.key(-1,1,false));engine.key(-1,0,false);engine.key(342,0,false);engine.key(340,1,false);assertTrue(engine.key(-1,1,false));assertTrue(events.contains("test:cancel PRESS"));assertFalse(events.contains("test:left PRESS"));}
 @Test void chatOnlyKeepsAnExistingHold(){setup();engine.key(86,1,false);engine.key(82,1,false);engine.screen(true,false,true);assertEquals(Set.of(id("cocoon")),engine.held());assertFalse(engine.key(67,1,true));assertFalse(events.contains("test:one PRESS"));assertTrue(engine.key(86,0,true));assertTrue(engine.held().isEmpty());assertFalse(engine.key(86,1,true));assertTrue(engine.held().isEmpty());}
 @Test void focusAndResetRequirePhysicalRelease(){setup();engine.key(82,1,false);engine.screen(false,false,false);assertTrue(engine.held().isEmpty());assertFalse(engine.key(82,1,false));engine.key(82,0,false);engine.screen(false,false,true);assertTrue(engine.key(82,1,false));}
 @Test void scrollIsFiniteBoundedAndOnlyInOneMode(){setup();assertFalse(engine.scroll(1,1000));engine.key(342,1,false);assertTrue(engine.scroll(10000,1000));assertEquals(12,events.stream().filter(s->s.equals("test:up PRESS")).count());engine.scroll(10000,1001);assertEquals(12,events.stream().filter(s->s.equals("test:up PRESS")).count());assertFalse(engine.scroll(Double.NaN,1002));engine.key(82,1,false);assertFalse(engine.scroll(1,1100));}
 @Test void contextWireRoundTrip(){setup();var context=new InputContext(id("context"),Set.of(id("a")),Set.of(id("one")),id("a"),id("up"),id("down"),id("cocoon"),Map.of());var packet=new Wire.Contexts(55,List.of(context));assertEquals(packet,Wire.decode(Wire.encode(packet)));}
}
