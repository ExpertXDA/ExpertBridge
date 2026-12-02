package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiEffectsTest {
    private UiEffects.Button style() {return new UiEffects.Button(false,"destination","fallback",Optional.empty());}
    private Map<String,UiActionVisuals.Point> anchors() {return Map.of("source",new UiActionVisuals.Point(0,0),"destination",new UiActionVisuals.Point(100,0),"fallback",new UiActionVisuals.Point(50,0),"accepted",new UiActionVisuals.Point(200,0));}
    private UiDocument doc() {
        return new UiDocument(new ActionId("demo:effects"),18,UiNodes.node("root",UiDocument.Kind.COLUMN).add(
            UiNodes.node("destination",UiDocument.Kind.TEXT).text("Target").build(),
            UiNodes.node("fallback",UiDocument.Kind.TEXT).text("Fallback").build(),
            UiNodes.node("source",UiDocument.Kind.BUTTON).text("Move visual").action(new ActionId("demo:click")).actionVisual(false,"destination","fallback",new UiEffects.Reply(4,UiEffects.Outcome.ACCEPTED,"destination","Accepted")).build(),
            UiNodes.node("value",UiDocument.Kind.METRIC).text("Confirmed").metric(18,2,"HP",180).build()).build());
    }
    @Test void codecAndCapabilityLimitsRejectUnknownControlsAndReferences() {
        var doc=doc();UiSupport.validate(doc);var snapshot=new UiWire.Snapshot(UUID.randomUUID(),2,3,doc);
        assertEquals(snapshot,UiWire.decode(UiWire.encode(snapshot)));
        assertEquals(18,doc.minimumSchema());
        assertThrows(IllegalArgumentException.class,()->UiWire.encode(snapshot,17));
        assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),17,doc.root()));
        assertFalse(UiSupport.components(UiDocument.Surface.WINDOW,17).contains(UiDocument.Kind.METRIC));
        assertThrows(IllegalArgumentException.class,()->UiSupport.validate(new UiDocument(doc.template(),18,doc.root(),UiDocument.Surface.HUD)));
        var broken=UiNodes.node("root",UiDocument.Kind.COLUMN).add(UiNodes.node("source",UiDocument.Kind.BUTTON).action(new ActionId("demo:x")).actionVisual(false,"missing","",null).build()).build();
        assertThrows(IllegalArgumentException.class,()->UiSupport.validate(new UiDocument(doc.template(),18,broken)));
        assertThrows(IllegalArgumentException.class,()->new UiMetric(Double.NaN,2,"",180));
        assertThrows(IllegalArgumentException.class,()->new UiMetric(1,9,"",180));
        assertThrows(IllegalArgumentException.class,()->new UiEffects.Reply(-1,UiEffects.Outcome.ACCEPTED,"",""));
    }
    @Test void waitingAnimationCannotAcknowledgeAnOperationAndRepliesMatchTheExactSequence() {
        var fx=new UiActionVisuals();assertTrue(fx.begin("source",4,"Known word",style(),anchors(),0));
        var halfway=fx.frames(anchors(),90,false).getFirst();assertEquals(50,halfway.position().x(),1e-9);assertEquals(-12,halfway.position().y(),1e-9);
        assertEquals(UiActionVisuals.Phase.PENDING,fx.frames(anchors(),1500,false).getFirst().phase());
        assertEquals(0,fx.stats().accepted());
        assertFalse(fx.reply("source",new UiEffects.Reply(3,UiEffects.Outcome.ACCEPTED,"accepted","old"),anchors(),180,false));
        var reply=new UiEffects.Reply(4,UiEffects.Outcome.ACCEPTED,"accepted","done");
        assertTrue(fx.reply("source",reply,anchors(),180,false));assertFalse(fx.reply("source",reply,anchors(),181,false));
        var accepted=fx.frames(anchors(),270,false).getFirst();assertEquals(150,accepted.position().x(),1e-9);assertEquals(.5,accepted.opacity(),1e-9);
        fx.transport(4,true,anchors(),271,false);assertEquals(1,fx.stats().accepted());assertEquals(0,fx.stats().delivered());
        assertTrue(fx.frames(anchors(),401,false).isEmpty());
    }
    @Test void rejectionReturnsToTheCurrentSourceAndReducedMotionDoesNotReplayMovement() {
        var fx=new UiActionVisuals();fx.begin("source",7,"Word",style(),anchors(),0);
        assertTrue(fx.reply("source",new UiEffects.Reply(7,UiEffects.Outcome.REJECTED,"","Denied"),anchors(),90,false));
        var rejected=fx.frames(anchors(),180,false).getFirst();assertEquals(25,rejected.position().x(),1e-9);assertEquals(-6,rejected.position().y(),1e-9);
        assertEquals("Denied",rejected.message());assertEquals(1,fx.stats().rejected());
        assertTrue(fx.frames(anchors(),311,false).isEmpty());
        fx.begin("source",8,"Word",style(),anchors(),500);
        assertEquals(fx.frames(anchors(),501,true).getFirst().position(),fx.frames(anchors(),560,true).getFirst().position());
        fx.transport(8,true,anchors(),600,true);assertEquals(0,fx.stats().accepted());assertEquals(UiActionVisuals.Phase.DELIVERED,fx.frames(anchors(),681,true).getFirst().phase());
    }
    @Test void missingHiddenTargetUsesFallbackAndTheVisualBudgetIsBounded() {
        var fx=new UiActionVisuals();var anchors=new HashMap<String,UiActionVisuals.Point>();anchors.put("fallback",new UiActionVisuals.Point(50,10));
        for(int i=0;i<100;i++){String key="source"+i;anchors.put(key,new UiActionVisuals.Point(0,0));fx.begin(key,i,"word",style(),anchors,0);}
        assertEquals(16,fx.stats().active());assertEquals(new UiActionVisuals.Point(50,10),fx.frames(anchors,180,false).getFirst().position());
        fx.retain(Set.of("source99"));assertEquals(1,fx.stats().active());assertTrue(fx.frames(anchors,6001,false).isEmpty());fx.clear();
    }
    @Test void deliveryRetainsTheExactSequenceUntilAnAsynchronousBusinessReplyOrTheBoundedDeadline() {
        var fx=new UiActionVisuals();fx.begin("source",41,"Save",style(),anchors(),0);
        fx.transport(41,true,anchors(),100,false);
        var waiting=fx.frames(anchors(),2500,false).getFirst();
        assertEquals(UiActionVisuals.Phase.DELIVERED,waiting.phase());assertEquals(1,waiting.opacity());
        assertEquals(0,fx.stats().accepted());assertEquals(0,fx.stats().rejected());
        assertFalse(fx.reply("source",new UiEffects.Reply(40,UiEffects.Outcome.ACCEPTED,"accepted","old"),anchors(),2600,false));
        assertTrue(fx.reply("source",new UiEffects.Reply(41,UiEffects.Outcome.ACCEPTED,"accepted","Committed"),anchors(),2700,false));
        assertEquals(UiActionVisuals.Phase.ACCEPTED,fx.frames(anchors(),2790,false).getFirst().phase());
        assertEquals(1,fx.stats().accepted());assertTrue(fx.frames(anchors(),2921,false).isEmpty());
        fx.begin("source",42,"Save",style(),anchors(),3000);fx.transport(42,true,anchors(),3100,false);
        assertEquals(UiActionVisuals.Phase.DELIVERED,fx.frames(anchors(),8999,false).getFirst().phase());
        assertTrue(fx.frames(anchors(),9001,false).isEmpty());assertEquals(1,fx.stats().accepted());
    }
    @Test void numbersCoalesceFromTheCurrentValueAndNeverChangeTheConfirmedLabel() {
        var numbers=new UiScalarTransitions();numbers.target("value",8,0,180);numbers.target("value",18,0,200);
        assertEquals(13,numbers.sample("value",100),1e-9);numbers.target("value",18,100,200);assertEquals(13,numbers.sample("value",100),1e-9);
        numbers.target("value",28,100,200);assertEquals(20.5,numbers.sample("value",200),1e-9);
        var metric=new UiMetric(28,2,"HP",200);assertEquals("Confirmed: 28.00 HP",metric.label("Confirmed"));assertEquals("20.50 → 28.00",metric.transition(numbers.sample("value",200)));
        numbers.target("value",28,210,0);assertEquals(28,numbers.sample("value",210));assertFalse(numbers.moving("value",210));
        numbers.retain(Set.of());numbers.target("extreme",-Double.MAX_VALUE,0,200);numbers.target("extreme",Double.MAX_VALUE,0,200);assertEquals(0,numbers.sample("extreme",100),1e-9);numbers.clear();
    }
    @Test void aRemovedSourceCanReceiveItsOwnReplyWithoutBecomingAnActiveComponent() {
        var receipt=new UiEffects.Receipt("removed.source",new UiEffects.Reply(9,UiEffects.Outcome.ACCEPTED,"target","Removed"));
        var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(400,200).add(
            UiNodes.node("target",UiDocument.Kind.TEXT).text("Destination").build(),
            UiNodes.node("replies",UiDocument.Kind.ACTION_FEEDBACK).actionReplies(List.of(receipt)).build()).build();
        var doc=new UiDocument(new ActionId("demo:removed"),18,root);UiSupport.validate(doc);
        assertFalse(doc.index().containsKey("removed.source"));assertEquals(0,doc.index().get("replies").bounds().height());
        var snapshot=new UiWire.Snapshot(UUID.randomUUID(),1,2,doc);assertEquals(snapshot,UiWire.decode(UiWire.encode(snapshot)));
        var fx=new UiActionVisuals();var points=Map.of("removed.source",new UiActionVisuals.Point(0,0),"target",new UiActionVisuals.Point(100,0));
        fx.begin("removed.source",9,"Known item",new UiEffects.Button(false,"target","",Optional.empty()),points,0);
        assertTrue(fx.reply(receipt.source(),receipt.reply(),Map.of("target",points.get("target")),90,false));
        assertEquals(UiActionVisuals.Phase.ACCEPTED,fx.frames(points,180,false).getFirst().phase());
    }
    @Test void aTransportFailureCannotInventARejectedBusinessOutcome() {
        var fx=new UiActionVisuals();fx.begin("source",12,"word",style(),anchors(),0);
        fx.transport(12,false,anchors(),100,false);
        assertEquals(UiActionVisuals.Phase.UNRESOLVED,fx.frames(anchors(),110,false).getFirst().phase());
        assertEquals(0,fx.stats().rejected());assertEquals(1,fx.stats().unresolved());
        assertTrue(fx.reply("source",new UiEffects.Reply(12,UiEffects.Outcome.ACCEPTED,"accepted","Committed"),anchors(),120,false));
        assertEquals(1,fx.stats().accepted());
    }
    @Test void updatingASourceCaptionClearsPreviouslyVisibleSensitiveTextWithoutRestartingMotion() {
        var fx=new UiActionVisuals();fx.begin("source",1,"Previously known",style(),anchors(),0);
        var before=fx.frames(anchors(),90,false).getFirst();fx.caption("source","???");
        var after=fx.frames(anchors(),90,false).getFirst();assertEquals("???",after.label());assertEquals(before.position(),after.position());assertEquals(1,fx.stats().begun());
        fx.retain(Set.of());assertTrue(fx.frames(anchors(),100,false).isEmpty());
    }
    @Test void insertedFeedbackAndChangedNumericWrappingCannotAnimateOldHitboxesAcrossNewContent() {
        var a=UiNodes.node("a",UiDocument.Kind.TEXT).size(100,12).text("First").build();
        var b=UiNodes.node("b",UiDocument.Kind.TEXT).size(100,12).text("Second").build();
        var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(100,60).add(a,b).build();
        var before=new UiDocument(new ActionId("demo:layout"),18,root).index();
        var reordered=UiNodes.node("root",UiDocument.Kind.COLUMN).size(100,60).add(b,a).build();
        assertTrue(UiTransitions.canAnimateLayout(before,new UiDocument(new ActionId("demo:layout"),18,reordered).index()));
        var expanded=new HashMap<>(before);
        expanded.put("feedback",UiNodes.node("feedback",UiDocument.Kind.TEXT).text("A new result wraps over two lines").build());
        assertFalse(UiTransitions.canAnimateLayout(before,expanded));
        expanded=new HashMap<>(before);expanded.put("a",UiNodes.node("a",UiDocument.Kind.TEXT).size(100,12).text("A much longer replacement").build());
        assertFalse(UiTransitions.canAnimateLayout(before,expanded));
        var number=UiNodes.node("n",UiDocument.Kind.METRIC).size(100,24).text("Total").metric(9,0,"",180).build();
        var changed=UiNodes.node("n",UiDocument.Kind.METRIC).size(100,24).text("Total").metric(999999,0,"",180).build();
        assertFalse(UiTransitions.canAnimateLayout(Map.of("n",number),Map.of("n",changed)));
    }
}
