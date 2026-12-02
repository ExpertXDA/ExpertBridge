package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.lang.reflect.*;
import static org.junit.jupiter.api.Assertions.*;
class HiddenPreviewDocumentSyncTest {
 private static UiPreviewEditor editor(Map<String,Double> params){return new UiPreviewEditor(Optional.empty(),"a".repeat(64),params,List.of(),new UiPreviewEditor.Rect(0,0,1,1),null,0,22,0);}
 private static UiDocument doc(UiPreviewEditor preview,boolean hidden){
  var style=new UiStyledWindow(List.of(),List.of(new UiStyledWindow.Box("preview","0","0",hidden?"0":"100",hidden?"0":"100")),new UiStyledWindow.Slice("test:textures/a.png",16,16,0,0,16,16,0,0,0,0,0),new UiStyledWindow.Slice("test:textures/a.png",16,16,0,0,16,16,0,0,0,0,0),Map.of(),Map.of("axis","preview:hair.axis_y","angle","preview:hair.angle","motion","preview:hair.motion","toggle","preview:hair.enabled"),"",new UiStyledWindow.Palette(0,0,0,0,0,0,0,0));
  var root=UiNodes.node("root",UiDocument.Kind.PANEL).styledWindow(style).add(UiNodes.node("preview",UiDocument.Kind.PREVIEW_EDITOR).previewEditor(preview).action(new ActionId("test:preview_action")).build());
  for(String key:List.of("axis","angle","motion")){String parameter=key.equals("axis")?"hair.axis_y":"hair."+key;root.add(UiNodes.node(key,UiDocument.Kind.SLIDER).number(preview.parameters().get(parameter),key.equals("angle")?-35:0,key.equals("axis")?8:key.equals("angle")?35:25,0).action(new ActionId("test:"+key)).build());}
  root.add(UiNodes.node("toggle",UiDocument.Kind.BUTTON).action(new ActionId("test:toggle")).build());
  var document=new UiDocument(new ActionId("test:preview"),27,root.build());UiSupport.validate(document);return document;
 }
 @SuppressWarnings("unchecked") @Test void hiddenPagesReceiveAuthoritativeChangesAndSameSpecRollback()throws Exception{
  var params=new HashMap<>(Map.of("hair.axis_y",2D,"hair.angle",0D,"hair.motion",8D,"hair.enabled",0D));
  var spec=editor(params);var session=UUID.randomUUID();var controller=new StyledUiController(session,doc(spec,false),(n,v)->{},k->true);
  var field=StyledUiController.class.getDeclaredField("previews");field.setAccessible(true);var previews=(Map<String,RemotePreviewEditor>)field.get(controller);
  // The actual retained adapter normally created on first visible render. No render/GPU needed.
  var adapter=new RemotePreviewEditor(session,"preview",spec);previews.put("preview",adapter);
  var gestureField=RemotePreviewEditor.class.getDeclaredField("gesture");gestureField.setAccessible(true);var gesture=(UiPreviewGesture)gestureField.get(adapter);gesture.beginRotation(0);gesture.rotate(0,10,0);float rotated=gesture.target().yaw();
  for(var change:List.of(Map.entry("hair.axis_y",6D),Map.entry("hair.angle",17D),Map.entry("hair.motion",19D),Map.entry("hair.enabled",1D))){
   params.put(change.getKey(),change.getValue());spec=editor(params);controller.update(doc(spec,true));assertSame(adapter,previews.get("preview"));assertEquals(rotated,gesture.target().yaw());assertFalse(gesture.dragging());assertEquals(change.getValue(),adapter.draft(change.getKey()));
  }
  var activeField=RemotePreviewEditor.class.getDeclaredField("active");activeField.setAccessible(true);activeField.set(adapter,new UiPreviewEditor.Handle("hair.axis_y",new UiPreviewEditor.Rect(0,0,1,1),UiPreviewEditor.Axis.Y,0,8,0,0));
  var initialField=RemotePreviewEditor.class.getDeclaredField("dragInitial");initialField.setAccessible(true);initialField.setDouble(adapter,6D);assertTrue(gesture.beginHandle(0,"hair.axis_y",6,0,8));gesture.handle(0,.875);
  adapter.draft("hair.axis_y",7D);assertEquals(7D,adapter.draft("hair.axis_y"));controller.rejected();assertFalse(gesture.dragging());assertNull(activeField.get(adapter));assertEquals(6D,adapter.draft("hair.axis_y"));
  controller.update(doc(spec,false));for(var e:params.entrySet())assertEquals(e.getValue(),adapter.draft(e.getKey()));
  // Same-spec per-frame update must NOT erase a still-active local slider/handle draft.
  adapter.draft("hair.axis_y",5D);adapter.update(spec);assertEquals(5D,adapter.draft("hair.axis_y"));
  var face=new UiPreviewEditor(spec.actor(),spec.profileHash(),spec.parameters(),spec.handles(),spec.viewport(),spec.canvas(),spec.rotateButton(),-90,1);controller.update(doc(face,true));assertEquals(-90F,gesture.target().yaw());
 }
 public static void main(String[] args)throws Exception{new HiddenPreviewDocumentSyncTest().hiddenPagesReceiveAuthoritativeChangesAndSameSpecRollback();System.out.println("PASS actual StyledUiController + RemotePreviewEditor hidden document sync/rollback; no render/GPU");}
}
