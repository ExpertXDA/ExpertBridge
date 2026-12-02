package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiEntityPreviewTest {
 private UiDocument document(UiEntityPreview scene,int schema) {
  return new UiDocument(new ActionId("demo:scene"),schema,UiNodes.node("root",UiDocument.Kind.COLUMN).size(680,280)
      .add(UiNodes.node("inspect",UiDocument.Kind.BUTTON).action(new ActionId("demo:inspect")).build(),
          UiNodes.node("actor",UiDocument.Kind.ENTITY_PREVIEW).size(170,230).entityPreview(scene).build()).build());
 }
 @Test void nativeSceneRoundTripIsReadOnlyAndRequiresNegotiatedSchema() {
  var scene=new UiEntityPreview(Optional.of(UUID.randomUUID()),UiEntityPreview.State.RITUAL,5,List.of("inspect"),0xff9f7aed,24,true,EnumSet.allOf(UiEntityPreview.Prop.class));
  var doc=document(scene,20);UiSupport.validate(doc);assertEquals(20,doc.minimumSchema());
  var value=new UiWire.Snapshot(UUID.randomUUID(),2,1,doc);byte[] bytes=UiWire.encode(value);
  assertEquals(value,UiWire.decode(bytes));
  for(int i=0;i<bytes.length;i++){final int length=i;assertThrows(IllegalArgumentException.class,()->UiWire.decode(Arrays.copyOf(bytes,length)));}
  assertThrows(IllegalArgumentException.class,()->document(scene,19));
  assertFalse(UiSupport.interactive(UiDocument.Kind.ENTITY_PREVIEW));
  assertFalse(UiSupport.actionValue(doc.index().get("actor"),""));
  assertFalse(UiSupport.components(UiDocument.Surface.WINDOW,19).contains(UiDocument.Kind.ENTITY_PREVIEW));
  assertFalse(UiSupport.components(UiDocument.Surface.HUD).contains(UiDocument.Kind.ENTITY_PREVIEW));
 }
 @Test void missingAnchorsAndUnboundedScenesAreRejected() {
  assertThrows(IllegalArgumentException.class,()->UiSupport.validate(document(UiEntityPreview.self(List.of("missing"),0xff9f7aed),20)));
  assertThrows(IllegalArgumentException.class,()->UiEntityPreview.self(Collections.nCopies(33,"inspect"),0xff9f7aed));
  assertThrows(IllegalArgumentException.class,()->UiEntityPreview.self(List.of("inspect","inspect"),0xff9f7aed));
  assertThrows(IllegalArgumentException.class,()->UiEntityPreview.self(List.of("bad:key"),0xff9f7aed));
  assertThrows(IllegalArgumentException.class,()->new UiEntityPreview(Optional.empty(),UiEntityPreview.State.IDLE,0,List.of(),0xff9f7aed,100,true,Set.of()));
  var children=new ArrayList<UiDocument.Node>();for(int i=0;i<5;i++)children.add(UiNodes.node("actor"+i,UiDocument.Kind.ENTITY_PREVIEW).entityPreview(UiEntityPreview.self(List.of(),0xff9f7aed)).build());
  var root=new UiDocument.Node("root",UiDocument.Kind.COLUMN,new UiDocument.Bounds(0,0,680,280),"",null,true,children);
  assertThrows(IllegalArgumentException.class,()->UiSupport.validate(new UiDocument(new ActionId("demo:scene"),20,root)));
 }
 @Test void interruptedReactionDoesNotRestartOnSnapshotRefreshAndReducedMotionIsStill() {
  var state=new UiEntityMotion();var idle=UiEntityPreview.self(List.of(),0xff9f7aed);
  state.sample(idle,0,0,1000,false);
  var frame=state.sample(idle,1,-1,1100,false);assertTrue(frame.headYaw()>0&&frame.headYaw()<32);assertTrue(frame.pitch()<0);assertTrue(frame.bodyYaw()<frame.headYaw());
  var accept=new UiEntityPreview(Optional.empty(),UiEntityPreview.State.ACCEPT,6,List.of(),0xff9f7aed,30,true,Set.of());
  assertEquals(0,state.sample(accept,0,0,1200,false).gesture());
  assertTrue(state.sample(accept,0,0,1600,false).gesture()>.9);
  var reject=new UiEntityPreview(Optional.empty(),UiEntityPreview.State.REJECT,7,List.of(),0xff9f7aed,30,true,Set.of());
  assertEquals(0,state.sample(reject,0,0,1601,false).gesture());
  assertEquals(UiEntityPreview.State.RETURN_IDLE,state.sample(reject,0,0,3000,false).state());
  var still=state.sample(accept,1,1,4000,true);assertEquals(0,still.headYaw());assertEquals(0,still.bodyYaw());assertEquals(0,still.gesture());assertEquals(0,still.phase());
 }
 @Test void smallScreenOmitsOnlyDecorativeSceneAndInsetsSurviveReflow() {
  var row=UiNodes.node("body",UiDocument.Kind.ROW).size(680,230).add(
      UiNodes.node("actor",UiDocument.Kind.ENTITY_PREVIEW).size(180,230).entityPreview(UiEntityPreview.self(List.of(),0xff9f7aed)).build(),
      UiNodes.node("info",UiDocument.Kind.COLUMN).size(500,80).insets(12,10,12,10,9).add(UiDocument.Node.leaf("label",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,480,12),"Стабильность")).build()).build();
  var doc=new UiDocument(new ActionId("demo:scene"),20,UiNodes.node("root",UiDocument.Kind.COLUMN).size(680,280).add(UiNodes.node("view",UiDocument.Kind.SCROLL).size(680,230).add(row).build()).build());
  var snapshot=new UiWire.Snapshot(UUID.randomUUID(),1,1,doc);assertEquals(snapshot,UiWire.decode(UiWire.encode(snapshot)));
  var small=UiResponsiveLayout.window(doc.root(),360,260,(text,width)->10);var body=small.children().getFirst().children().getFirst();
  assertEquals(List.of("info"),body.children().stream().map(UiDocument.Node::key).toList());
  var info=body.children().getFirst();assertEquals(30,info.bounds().height());assertEquals(info.bounds().width()-24,info.children().getFirst().bounds().width());
  assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),19,doc.root()));
 }
 @Test void rootInsetsOptIntoReflowAndKeepDeclaredInnerWidthAndGaps(){
  var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(600,300).insets(12,10,12,10,9)
      .add(UiDocument.Node.leaf("one",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,580,12),"Первая"),
           UiDocument.Node.leaf("two",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,580,12),"Вторая")).build();
  assertTrue(UiResponsiveLayout.adaptive(root));
  var measured=UiResponsiveLayout.window(root,400,300,(text,width)->10);
  assertEquals(384,measured.bounds().width());
  assertEquals(360,measured.children().getFirst().bounds().width());
  assertEquals(new UiInsets(12,10,12,10,9),measured.control());
 }

 @Test void decorativeSceneFitsScrollHeightAndCollapsesBeforeEssentialContent(){
  var body=UiNodes.node("body",UiDocument.Kind.ROW).size(680,600).add(
      UiNodes.node("actor",UiDocument.Kind.ENTITY_PREVIEW).size(140,220).entityPreview(UiEntityPreview.self(List.of(),0xff9f7aed)).build(),
      UiNodes.node("data",UiDocument.Kind.COLUMN).size(540,600).add(UiDocument.Node.leaf("info",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,540,600),"Настоящие параметры")).build()).build();
  var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(680,700).add(
      UiDocument.Node.leaf("caption",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,680,12),"Описание"),
      UiNodes.node("view",UiDocument.Kind.SCROLL).size(680,600).add(body).build(),
      UiDocument.Node.leaf("footer",UiDocument.Kind.TEXT,new UiDocument.Bounds(0,0,680,12),"Навигация")).build();
  var normal=UiResponsiveLayout.window(root,640,200,(text,width)->text.equals("Настоящие параметры")?420:12);
  var scroll=normal.children().get(1);var row=scroll.children().getFirst();
  assertTrue(row.children().getFirst().bounds().height()<=scroll.bounds().height());
  assertTrue(row.bounds().height()>scroll.bounds().height());
  var tiny=UiResponsiveLayout.window(root,640,120,(text,width)->12);
  assertEquals(List.of("data"),tiny.children().get(1).children().getFirst().children().stream().map(UiDocument.Node::key).toList());
 }

}
