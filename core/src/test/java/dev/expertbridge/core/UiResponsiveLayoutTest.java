package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiResponsiveLayoutTest {
    private UiDocument.Node pane(String key) {
        return UiNodes.node(key,UiDocument.Kind.SCROLL).size(280,118).add(
            UiNodes.node(key+".body",UiDocument.Kind.COLUMN).size(280,100).add(
                UiNodes.node(key+".text",UiDocument.Kind.TEXT).size(272,20).text("Long localized explanation ".repeat(20)).build(),
                UiNodes.node(key+".button",UiDocument.Kind.BUTTON).size(272,20).text("Action").action(new ActionId("demo:"+key)).build()).build()).build();
    }
    private UiDocument document() {
        return new UiDocument(new ActionId("demo:responsive"),17,
            UiNodes.node("root",UiDocument.Kind.COLUMN).size(860,194).add(
                UiNodes.node("title",UiDocument.Kind.TEXT).size(272,12).text("Title").build(),
                UiNodes.node("panes",UiDocument.Kind.ADAPTIVE).size(860,118).adaptive("editor","result",420,680).add(pane("library"),pane("editor"),pane("result")).build(),
                UiNodes.node("back",UiDocument.Kind.BUTTON).size(88,20).action(new ActionId("demo:back")).build()).build());
    }
    @Test void exactBreakpointsSelectTheAuthoritativePrimaryAndSecondary() {
        var pane=document().index().get("panes");
        assertEquals(List.of("editor"),UiResponsiveLayout.visible(pane,419));
        assertEquals(List.of("editor","result"),UiResponsiveLayout.visible(pane,420));
        assertEquals(List.of("editor","result"),UiResponsiveLayout.visible(pane,679));
        assertEquals(List.of("library","editor","result"),UiResponsiveLayout.visible(pane,680));
    }
    @Test void columnsFitWithoutScalingFontsOrMutatingDataAndUseMeasuredContentHeight() {
        var original=document();
        for(int width:List.of(320,419,420,427,679,680,960,1920))for(int height:List.of(240,480,1080)) {
            var layout=UiResponsiveLayout.window(original.root(),width,height,(text,w)->Math.max(9,(text.length()*6+w-1)/w*9));
            var panes=layout.children().get(1);
            assertEquals(UiDocument.Kind.ROW,panes.kind());
            assertTrue(layout.bounds().width()<=width-16);
            assertTrue(panes.children().stream().mapToDouble(n->n.bounds().width()).sum()+4*(panes.children().size()-1)<=panes.bounds().width());
            assertTrue(layout.children().stream().mapToDouble(n->n.bounds().height()).sum()+8<=height-64);
            for(var p:panes.children()) {
                var body=p.children().getFirst();var text=body.children().getFirst();
                assertTrue(body.bounds().height()>=text.bounds().height()+24);
                assertEquals(20,body.children().get(1).bounds().height());
                assertEquals(original.index().get(body.children().get(1).key()).action(),body.children().get(1).action());
            }
        }
        assertEquals(3,original.index().get("panes").children().size());
        assertEquals(860,original.root().bounds().width());
    }
    @Test void schemaCodecSurfaceAndSelectionAreValidated() {
        var doc=document();UiSupport.validate(doc);
        var snapshot=new UiWire.Snapshot(UUID.randomUUID(),1,2,doc);
        assertEquals(snapshot,UiWire.decode(UiWire.encode(snapshot)));
        assertEquals(17,doc.minimumSchema());
        assertThrows(IllegalArgumentException.class,()->UiWire.encode(snapshot,16));
        assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),16,doc.root()));
        assertFalse(UiSupport.components(UiDocument.Surface.WINDOW,16).contains(UiDocument.Kind.ADAPTIVE));
        assertTrue(UiSupport.components(UiDocument.Surface.WINDOW,17).contains(UiDocument.Kind.ADAPTIVE));
        assertThrows(IllegalArgumentException.class,()->UiSupport.validate(new UiDocument(doc.template(),17,doc.root(),UiDocument.Surface.HUD)));
        assertThrows(IllegalArgumentException.class,()->UiNodes.node("bad",UiDocument.Kind.ADAPTIVE).adaptive("missing","result",420,680).add(pane("editor"),pane("result")).build());
        assertThrows(IllegalArgumentException.class,()->new UiDocument.Adaptive("a","a",420,680));
    }
    @Test void existingDocumentsAreNotReflowed() {
        var root=pane("legacy");assertSame(root,UiResponsiveLayout.window(root,320,240,(text,width)->9));
    }
}
