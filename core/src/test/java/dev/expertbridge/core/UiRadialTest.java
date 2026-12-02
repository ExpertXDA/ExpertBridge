package dev.expertbridge.core;

import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class UiRadialTest {
    private UiDocument document(int count) {
        var root = UiNodes.node("wheel", UiDocument.Kind.RADIAL).text("Target")
                .radial(new UiRadial(new ActionId("consumer:open")));
        for (int i = 0; i < count; i++) root.add(UiNodes.node("sector" + i, UiDocument.Kind.BUTTON)
                .text("Sector " + i).action(new ActionId("consumer:select" + i)).build());
        return new UiDocument(new ActionId("consumer:wheel"), 25, root.build());
    }
    @Test void schemaAndWireAreExplicitWithoutFallback() {
        var doc = document(5); UiSupport.validate(doc);
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 1, 1, doc);
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
        var artRoot = UiNodes.node("art", UiDocument.Kind.RADIAL)
                .radial(new UiRadial(new ActionId("consumer:open"),220,.18,.49,15000,
                        new UiRadial.Art("consumer:textures/gui/wheel.png","consumer:handwriting",220)))
                .add(doc.root().children().toArray(UiDocument.Node[]::new)).build();
        var art = new UiWire.Snapshot(UUID.randomUUID(),1,1,new UiDocument(doc.template(),25,artRoot));
        assertEquals(art,UiWire.decode(UiWire.encode(art)));
        assertEquals(25, doc.minimumSchema());
        assertFalse(UiSupport.components(UiDocument.Surface.WINDOW, 24).contains(UiDocument.Kind.RADIAL));
        assertTrue(UiSupport.components(UiDocument.Surface.WINDOW, 25).contains(UiDocument.Kind.RADIAL));
        assertFalse(UiSupport.components(UiDocument.Surface.HUD, 25).contains(UiDocument.Kind.RADIAL));
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(doc.template(), 24, doc.root()));
        assertEquals(29, UiDocument.Kind.PLAYER_PORTRAIT.ordinal());
        assertEquals(30, UiDocument.Kind.RADIAL.ordinal());
        assertTrue(UiSupport.actionValue(doc.root().children().getFirst(), ""));
    }
    @Test void capabilityRejectsOnOldClient() {
        var doc = document(5);
        var old = new UiCapabilities(24, Map.of(UiDocument.Surface.WINDOW,
                UiSupport.components(UiDocument.Surface.WINDOW, 24)),1024,64,64,1048576);
        assertFalse(old.supports(doc));
    }
    @Test void boundedWindowOnlyAndSameOwner() {
        assertThrows(IllegalArgumentException.class, () -> new UiRadial.Art("https://host/image.png", "", 0));
        assertThrows(IllegalArgumentException.class, () -> new UiRadial.Art("consumer:../bad.png", "", 0));
        assertThrows(IllegalArgumentException.class, () -> new UiRadial.Art("consumer:textures/wheel.png", "", 1001));
        assertThrows(IllegalArgumentException.class, () -> document(1));
        assertThrows(IllegalArgumentException.class, () -> document(13));
        assertThrows(IllegalArgumentException.class, () -> new UiRadial(new ActionId("consumer:open"),63,.18,.49,1000));
        assertThrows(IllegalArgumentException.class, () -> new UiRadial(new ActionId("consumer:open"),220,Double.NaN,.49,1000));
        assertThrows(IllegalArgumentException.class, () -> new UiRadial(new ActionId("consumer:open"),220,.49,.18,1000));
        assertThrows(IllegalArgumentException.class, () -> new UiRadial(new ActionId("consumer:open"),220,.18,.51,1000));
        assertThrows(IllegalArgumentException.class, () -> new UiRadial(new ActionId("consumer:open"),220,.18,.49,30001));
        var doc = document(5);
        assertThrows(IllegalArgumentException.class, () -> UiSupport.validate(new UiDocument(doc.template(),25,doc.root(),UiDocument.Surface.HUD)));
        var nested = new UiDocument(doc.template(),25,UiNodes.node("root",UiDocument.Kind.COLUMN).add(doc.root()).build());
        assertThrows(IllegalArgumentException.class, () -> UiSupport.validate(nested));
        var foreign = UiNodes.node("wheel", UiDocument.Kind.RADIAL)
                .radial(new UiRadial(new ActionId("other:open"))).add(doc.root().children().toArray(UiDocument.Node[]::new)).build();
        assertThrows(IllegalArgumentException.class, () -> UiSupport.validate(new UiDocument(doc.template(),25,foreign)));
    }
    @Test void numericGeometryMatchesOriginalFiveSectorWheel() {
        var random = new Random(271828);
        for (int i=0; i<10000; i++) {
            double x=random.nextDouble()*400-200, y=random.nextDouble()*400-200;
            double radius=Math.hypot(x,y);
            int original = radius < 220*.18 || radius > 220*.49 ? -1
                    : Math.floorMod((int)Math.floor((Math.atan2(y,x)+Math.PI/2+Math.PI/5)/(Math.PI*2/5)),5);
            assertEquals(original,UiRadialHold.sector(x,y,0,0,220,5,.18,.49));
        }
    }
    @Test void sectorsDeadzoneOuterEdgeAndNonFiniteCoordinates() {
        for (int count=2; count<=12; count++) for (int i=0;i<count;i++) {
            double angle=-Math.PI/2+i*Math.PI*2/count;
            assertEquals(i,UiRadialHold.sector(33*Math.cos(angle),33*Math.sin(angle),0,0,100,count,.18,.49));
        }
        assertEquals(-1,UiRadialHold.sector(0,0,0,0,100,5,.18,.49));
        assertEquals(0,UiRadialHold.sector(0,-18,0,0,100,5,.18,.49));
        assertEquals(0,UiRadialHold.sector(0,-49,0,0,100,5,.18,.49));
        assertEquals(-1,UiRadialHold.sector(0,-49.001,0,0,100,5,.18,.49));
        assertEquals(-1,UiRadialHold.sector(Double.NaN,0,0,0,100,5,.18,.49));
        assertEquals(-1,UiRadialHold.sector(0,Double.POSITIVE_INFINITY,0,0,100,5,.18,.49));
    }
    @Test void releaseCommitsOnceAndNeverWhileHeld() {
        var hold = new UiRadialHold(0);
        assertEquals(-2,hold.poll(true,2,5,true,true,10,1000));
        assertEquals(2,hold.poll(false,2,5,true,true,20,1000));
        assertEquals(-2,hold.poll(false,3,5,true,true,30,1000));
        assertTrue(hold.finished());
    }
    @Test void cancellationReplacementAndFocusLossNeverCommitLater() {
        var hold = new UiRadialHold(0); hold.cancel();
        assertEquals(-2,hold.poll(false,2,5,true,true,20,1000));
        var invalid = new UiRadialHold(0);
        assertEquals(-1,invalid.poll(false,2,5,true,false,20,1000));
        assertEquals(-2,invalid.poll(false,2,5,true,true,21,1000));
        var timeout = new UiRadialHold(0);
        assertEquals(-1,timeout.poll(false,2,5,true,true,1000,1000));
        assertEquals(-2,timeout.poll(false,2,5,true,true,1001,1000));
    }
    @Test void disabledOrOutsideSectorReleaseCancels() {
        assertEquals(-1,new UiRadialHold(0).poll(false,2,5,false,true,20,1000));
        assertEquals(-1,new UiRadialHold(0).poll(false,-1,5,true,true,20,1000));
        assertEquals(-1,new UiRadialHold(0).poll(false,5,5,true,true,20,1000));
    }
    @Test void modalInputBlocksModesChatHoldCommandsAndScrollUntilPhysicalRelease() {
        var mode=new ActionId("consumer:mode"); var command=new ActionId("consumer:command");
        var chat=new ActionId("consumer:chat"); var up=new ActionId("consumer:up");
        var down=new ActionId("consumer:down"); var events=new ArrayList<EventType>();
        var input=new ContextInput((id,type)->events.add(type));
        input.configure(List.of(new InputContext(new ActionId("consumer:context"),Set.of(mode),
                Set.of(command),mode,up,down,chat,Map.of())),
                Map.of(mode,List.of(82),command,List.of(-1),chat,List.of(86)));
        assertTrue(input.key(82,1,false));
        input.screen(false,true,true); // radial screen opens, releases existing mode once
        assertEquals(List.of(EventType.PRESS,EventType.HOLD_START,EventType.HOLD_END,EventType.RELEASE),events);
        events.clear();
        assertFalse(input.key(86,1,false)); assertFalse(input.key(-1,1,false));
        assertFalse(input.key(82,1,false)); assertFalse(input.scroll(1,100));
        input.screen(false,true,true);
        assertTrue(events.isEmpty()); assertTrue(input.held().isEmpty());
        input.screen(false,false,true); // closing must not synthesize a press
        assertFalse(input.key(86,1,false)); assertFalse(input.key(82,1,false));
        assertTrue(events.isEmpty());
        input.key(82,0,false); assertTrue(input.key(82,1,false));
        assertEquals(List.of(EventType.PRESS,EventType.HOLD_START),events);
        events.clear(); input.screen(false,false,false);
        assertFalse(input.key(86,1,false)); assertFalse(input.scroll(1,200));
    }

}
