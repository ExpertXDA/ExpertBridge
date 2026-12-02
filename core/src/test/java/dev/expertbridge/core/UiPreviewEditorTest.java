package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class UiPreviewEditorTest {
    private UiPreviewEditor editor(){
        var view=new UiPreviewEditor.Rect(0,0,1,.55);var canvas=new UiPreviewEditor.Rect(.1,.65,.8,.35);
        return new UiPreviewEditor(Optional.empty(),"a".repeat(64),Map.of("hair.axis_y",4.0),
                List.of(new UiPreviewEditor.Handle("hair.axis_y",canvas,UiPreviewEditor.Axis.Y,0,8,0,0)),
                view,new UiPreviewEditor.Canvas(canvas,40/64.0,8/64.0,8/64.0,8/64.0,8),0,22,0);
    }
    private UiDocument document(){return new UiDocument(new ActionId("consumer:hair"),26,
            UiNodes.node("preview",UiDocument.Kind.PREVIEW_EDITOR).previewEditor(editor())
                    .action(new ActionId("consumer:axis")).size(160,240).build());}
    @Test void wireSchemaCapabilitiesAndCommitValidation(){
        var doc=document();UiSupport.validate(doc);var snap=new UiWire.Snapshot(UUID.randomUUID(),1,1,doc);
        assertEquals(snap,UiWire.decode(UiWire.encode(snap)));assertEquals(26,doc.minimumSchema());
        assertFalse(UiSupport.components(UiDocument.Surface.WINDOW,25).contains(UiDocument.Kind.PREVIEW_EDITOR));
        assertTrue(UiSupport.components(UiDocument.Surface.WINDOW,26).contains(UiDocument.Kind.PREVIEW_EDITOR));
        assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),25,doc.root()));
        for(String value:List.of("hair.axis_y=0","hair.axis_y=8","hair.axis_y=3.125"))assertTrue(UiSupport.actionValue(doc.root(),value));
        for(String value:List.of("hair.axis_y=NaN","hair.axis_y=Infinity","hair.axis_y=-.01","hair.axis_y=8.01","other=3","hair.axis_y=3=4"))assertFalse(UiSupport.actionValue(doc.root(),value));
        var negotiation=new UiNegotiation();assertEquals(25,negotiation.begin(0,25));
    }
    @Test void malformedBoundsParametersAndBudgetsRejected(){
        assertThrows(IllegalArgumentException.class,()->new UiPreviewEditor.Rect(0,0,Double.NaN,1));
        assertThrows(IllegalArgumentException.class,()->new UiPreviewEditor.Rect(.8,0,.3,1));
        assertThrows(IllegalArgumentException.class,()->new UiPreviewEditor.Handle("bad=key",new UiPreviewEditor.Rect(0,0,1,1),UiPreviewEditor.Axis.Y,0,8,0,0));
        var e=editor();assertThrows(IllegalArgumentException.class,()->new UiPreviewEditor(e.actor(),"../bad",e.parameters(),e.handles(),e.viewport(),e.canvas(),0,22,0));
        assertThrows(IllegalArgumentException.class,()->new UiPreviewEditor(e.actor(),e.profileHash(),Map.of("hair.axis_y",9.0),e.handles(),e.viewport(),e.canvas(),0,22,0));
        assertThrows(IllegalArgumentException.class,()->new UiPreviewEditor(e.actor(),e.profileHash(),e.parameters(),List.of(e.handles().getFirst(),e.handles().getFirst()),e.viewport(),e.canvas(),0,22,0));
        var nodes=new ArrayList<UiDocument.Node>();for(int i=0;i<5;i++)nodes.add(UiNodes.node("p"+i,UiDocument.Kind.PREVIEW_EDITOR).previewEditor(e).action(new ActionId("consumer:set")).build());
        var doc=new UiDocument(new ActionId("consumer:test"),26,UiNodes.node("root",UiDocument.Kind.COLUMN).add(nodes.toArray(UiDocument.Node[]::new)).build());
        assertThrows(IllegalArgumentException.class,()->UiSupport.validate(doc));
    }
    @Test void rotationAndSmoothingMatchRecoveredFloatEquations(){
        var g=new UiPreviewGesture();g.beginRotation(0);var rng=new Random(314159);
        float targetYaw=22,targetPitch=-10,yaw=22,pitch=-10;double previous=0;
        g.sample(0);
        for(int i=1;i<=10000;i++){
            double dx=rng.nextDouble()*8-4,dy=rng.nextDouble()*8-4;
            targetYaw+=(float)dx*.85F;targetPitch=Math.clamp(targetPitch+(float)dy*.7F,-45F,45F);
            assertTrue(g.rotate(0,dx,dy));assertEquals(targetYaw,g.target().yaw());assertEquals(targetPitch,g.target().pitch());
            double time=i*.25,dt=time-previous;previous=time;float blend=(float)(1-Math.pow(.68,dt));
            yaw=yaw+(targetYaw-yaw)*blend;pitch=pitch+(targetPitch-pitch)*blend;
            var sampled=g.sample(time);assertEquals(Float.floatToIntBits(yaw),Float.floatToIntBits(sampled.yaw()));
            assertEquals(Float.floatToIntBits(pitch),Float.floatToIntBits(sampled.pitch()));
        }
    }
    @Test void skinAxisMatchesOriginalAbsoluteMapping(){
        var random=new Random(161803);var g=new UiPreviewGesture();
        for(int i=0;i<10000;i++){
            double y=random.nextDouble()*800-200,top=37,height=173;
            float original=(float)Math.clamp((y-top)*8.0/height,0,8);
            assertTrue(g.beginHandle(0,"hair.axis_y",4,0,8));
            g.handle(0,UiPreviewGesture.normalized(y,top,height));
            assertEquals(Float.floatToIntBits(original),Float.floatToIntBits((float)g.value()));g.cancel();
        }
    }
    @Test void releasesAreBoundToButtonAndCommitOnce(){
        var g=new UiPreviewGesture();assertTrue(g.beginHandle(0,"hair.axis_y",4,0,8));
        assertFalse(g.handle(1,.25));g.handle(0,.25);assertEquals(2,g.value());
        assertTrue(g.release(1).isEmpty());assertTrue(g.dragging());
        assertEquals(new UiPreviewGesture.Commit("hair.axis_y",2),g.release(0).orElseThrow());
        assertTrue(g.release(0).isEmpty());assertFalse(g.dragging());
        g.beginRotation(0);g.rotate(0,10,5);assertTrue(g.release(0).isEmpty());
    }
    @Test void cancelFocusReplacementAndDisposalCannotLateCommit(){
        var g=new UiPreviewGesture();g.beginHandle(0,"hair.axis_y",4,0,8);g.handle(0,.9);g.cancel();
        assertEquals(4,g.value());assertTrue(g.release(0).isEmpty());
        g.beginHandle(0,"hair.axis_y",4,0,8);g.handle(0,.2);g.dispose();
        assertTrue(g.release(0).isEmpty());assertFalse(g.beginRotation(0));assertFalse(g.beginHandle(0,"x",0,0,1));
    }
    @Test void faceUsesShortestYawAndTimeDiscontinuityDoesNotJump(){
        var g=new UiPreviewGesture();g.face(180);assertEquals(180,g.target().yaw());
        g.sample(0);var before=g.view();assertEquals(before,g.sample(100));
        g.face(-90);assertEquals(-90,g.target().yaw());
        g.beginRotation(0);g.rotate(0,0,1000);assertEquals(45,g.target().pitch());
        g.rotate(0,0,-1000);assertEquals(-45,g.target().pitch());
        g.rotate(0,Double.NaN,0);assertFalse(g.dragging());assertTrue(g.release(0).isEmpty());
        assertTrue(Double.isNaN(UiPreviewGesture.normalized(0,0,0)));
    }
    @Test void handleQuantizationAndImmutableParameters(){
        var e=editor();assertThrows(UnsupportedOperationException.class,()->e.parameters().put("hair.axis_y",1.0));
        var h=new UiPreviewEditor.Handle("bones",new UiPreviewEditor.Rect(0,0,1,1),UiPreviewEditor.Axis.X,2,8,1,0);
        assertEquals(5,h.quantize(4.6));
        var q=new UiPreviewEditor(Optional.empty(),e.profileHash(),Map.of("bones",4.0),List.of(h),e.viewport(),null,0,22,0);
        assertTrue(q.accepts("bones=5"));assertFalse(q.accepts("bones=4.6"));
    }
}
