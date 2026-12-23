package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiResponsiveLayoutTest {
    @Test void compactVideoUsesAvailableHeightAndKeepsFooterActionsFullyVisible() {
        var videoChannel = new UiLiveVideo(UUID.randomUUID());
        var watch = UiNodes.node("watch", UiDocument.Kind.BUTTON).at(110, 5).size(46, 14)
                .action(new ActionId("demo:watch")).build();
        var roster = UiNodes.node("roster", UiDocument.Kind.SCROLL).at(8, 22).size(202, 58).build();
        var rosterGroup = UiNodes.node("roster-group", UiDocument.Kind.PANEL).size(218, 216).add(roster).build();
        var video = UiNodes.node("video", UiDocument.Kind.LIVE_VIDEO).at(8, 82).size(202, 92)
                .liveVideo(videoChannel).build();
        var share = UiNodes.node("share", UiDocument.Kind.LIVE_VIDEO).at(8, 178).size(202, 18)
                .tooltip(UiLiveVideo.SHARE_BUTTON).liveVideo(videoChannel).build();
        var end = UiNodes.node("end", UiDocument.Kind.BUTTON).size(74, 15)
                .action(new ActionId("demo:end")).build();
        var footer = UiNodes.node("footer", UiDocument.Kind.ROW).at(8, 197).size(202, 16).add(end).build();
        var root = UiNodes.node("root", UiDocument.Kind.PANEL).size(218, 216)
                .tooltip(UiDocument.COMPACT_WINDOW).add(watch, rosterGroup, video, share, footer).build();

        assertSame(root, UiResponsiveLayout.fitCompactWindow(root, 239));
        var fitted = UiResponsiveLayout.fitCompactWindow(root, 199);
        assertEquals(199, fitted.bounds().height());
        assertSame(watch, fitted.children().getFirst());
        assertSame(roster, fitted.children().get(1).children().getFirst());
        assertEquals(new UiDocument.Bounds(8, 82, 202, 75), fitted.children().get(2).bounds());
        assertEquals(new UiDocument.Bounds(8, 161, 202, 18), fitted.children().get(3).bounds());
        assertEquals(new UiDocument.Bounds(8, 180, 202, 16), fitted.children().getLast().bounds());
        assertSame(end, fitted.children().getLast().children().getFirst());
        assertEquals(92, video.bounds().height());

        var veryShort = UiResponsiveLayout.fitCompactWindow(root, 130);
        assertEquals(40, veryShort.children().get(2).bounds().height());
        assertEquals(164, veryShort.bounds().height());
    }

    @Test void compactVideoDoesNotCutThroughOverlaidControls() {
        var video = UiNodes.node("video", UiDocument.Kind.LIVE_VIDEO).at(8, 10).size(100, 92)
                .liveVideo(new UiLiveVideo(UUID.randomUUID())).build();
        var overlay = UiNodes.node("overlay", UiDocument.Kind.BUTTON).at(8, 80).size(80, 16)
                .action(new ActionId("demo:overlay")).build();
        var root = UiNodes.node("root", UiDocument.Kind.PANEL).size(120, 125)
                .tooltip(UiDocument.COMPACT_WINDOW).add(video, overlay).build();
        assertSame(root, UiResponsiveLayout.fitCompactWindow(root, 100));
    }

    @Test void viewportWindowGivesEmptyHistoryTheSameSpaceAsPopulatedHistory() {
        var history = UiNodes.node("history", UiDocument.Kind.MEASURED_LIST).size(402, 25)
                .action(new ActionId("demo:history"))
                .measuredList(new MeasuredList(1, "", "", 16, 25, true, List.of())).build();
        var composer = UiNodes.node("composer", UiDocument.Kind.TEXT_FIELD).size(400, 20)
                .action(new ActionId("demo:send")).build();
        var thread = UiNodes.node("thread", UiDocument.Kind.COLUMN).size(402, 75).tooltip(UiDocument.GROW)
                .add(history, composer).build();
        var nav = UiNodes.node("sidebar", UiDocument.Kind.COLUMN).size(174, 75).build();
        var workspace = UiNodes.node("workspace", UiDocument.Kind.ROW).size(580, 75).tooltip(UiDocument.GROW)
                .add(nav, thread).build();
        var root = UiNodes.node("root", UiDocument.Kind.COLUMN).size(580, 75)
                .tooltip(UiDocument.VIEWPORT_WINDOW).add(workspace).build();
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(new ActionId("demo:window"), 36, root));
        for (int[] viewport : new int[][] {{320, 220}, {854, 480}, {1146, 456}}) {
            var window = UiResponsiveLayout.window(root, viewport[0], viewport[1], (text, width) -> 9);
            assertEquals(viewport[0] - 32, window.bounds().width());
            assertEquals(viewport[1] - 48, window.bounds().height());
            var row = window.children().getFirst();
            var expanded = row.children().getLast();
            assertEquals(window.bounds().height(), expanded.bounds().height());
            assertEquals(expanded.bounds().height() - 24, expanded.children().getFirst().bounds().height());
            assertEquals(20, expanded.children().getLast().bounds().height());
        }
    }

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
