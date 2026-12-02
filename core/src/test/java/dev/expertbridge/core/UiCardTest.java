package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UiCardTest {
 private UiCanvas.Scene art(){return new UiCanvas.Scene(List.of(new UiCanvas.Mark("ring",UiCanvas.Shape.RING,List.of(new UiCanvas.Point(.5,.5)),.4,.01,0xff77eeee,UiCanvas.Motion.STILL)));}
 private UiDocument.Node card(String key){return UiNodes.node(key,UiDocument.Kind.CARD).size(170,126).text("Independent consumer").card(new UiCard("Bounded art","Choice",0xff77eeee,false,art())).action(new ActionId("demo:choose")).build();}
 @Test void negotiatesRoundTripsAndKeepsTheEmptyIntentContract(){
  var doc=new UiDocument(new ActionId("demo:illustrated"),19,card("choice"));UiSupport.validate(doc);assertEquals(19,doc.minimumSchema());
  var snapshot=new UiWire.Snapshot(UUID.randomUUID(),4,7,doc);byte[] bytes=UiWire.encode(snapshot);assertEquals(snapshot,UiWire.decode(bytes));
  for(int i=0;i<bytes.length;i++){byte[] truncated=Arrays.copyOf(bytes,i);assertThrows(IllegalArgumentException.class,()->UiWire.decode(truncated));}
  assertFalse(UiSupport.components(UiDocument.Surface.WINDOW,18).contains(UiDocument.Kind.CARD));
  assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),18,doc.root()));
  assertThrows(IllegalArgumentException.class,()->UiSupport.validate(new UiDocument(doc.template(),19,doc.root(),UiDocument.Surface.HUD)));
  assertTrue(UiSupport.actionValue(doc.root(),""));assertFalse(UiSupport.actionValue(doc.root(),"invented"));
  assertThrows(IllegalArgumentException.class,()->new UiCard("x".repeat(97),"",0xffeeeeee,false,art()));
 }
 @Test void artSharesTheDocumentBudgetAndTheSmallViewportKeepsItsActions(){
  var children=new ArrayList<UiDocument.Node>();for(int i=0;i<65;i++)children.add(card("card"+i));
  var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(520,240).add(children.toArray(UiDocument.Node[]::new)).build();
  assertThrows(IllegalArgumentException.class,()->UiSupport.validate(new UiDocument(new ActionId("demo:budget"),19,root)));
  var row=UiNodes.node("row",UiDocument.Kind.ROW).size(520,126).add(card("a"),card("b"),card("c")).build();
  var model=UiNodes.node("root",UiDocument.Kind.COLUMN).size(520,240).add(UiNodes.node("viewport",UiDocument.Kind.SCROLL).size(520,140).add(row).build(),UiNodes.node("back",UiDocument.Kind.BUTTON).size(140,22).action(new ActionId("demo:back")).build()).build();
  for(int width:List.of(320,427,600,960)){var reflow=UiResponsiveLayout.window(model,width,240,(text,w)->9);assertEquals(22,reflow.children().getLast().bounds().height());var choices=reflow.children().getFirst().children().getFirst();assertTrue(choices.children().stream().mapToDouble(n->n.bounds().width()).sum()+8<=choices.bounds().width());assertEquals(3,choices.children().size());assertEquals(model.children().getLast().action(),reflow.children().getLast().action());}
 }
 @Test void compactCollectionKeepsTheAuthoredCardHeight(){
  var tile=UiNodes.node("compact",UiDocument.Kind.CARD).size(224,60).text("Seal").card(new UiCard("Ignis Telum","record",0xff77eeee,false,art())).action(new ActionId("demo:choose")).build();
  var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(680,240).add(UiNodes.node("viewport",UiDocument.Kind.SCROLL).size(680,180).add(tile).build()).build();
  for(int width:List.of(320,427,960)){
   var result=UiResponsiveLayout.window(root,width,240,(text,w)->9);
   assertEquals(60,result.children().getFirst().children().getFirst().bounds().height());
  }
 }

 @Test void narrowCompactCollectionsStackWithoutHidingAnyRegisteredChoice(){
  var columns=new ArrayList<UiDocument.Node>();
  for(int i=0;i<3;i++)columns.add(UiNodes.node("column"+i,UiDocument.Kind.COLUMN).size(224,100)
   .add(UiNodes.node("tile"+i,UiDocument.Kind.CARD).size(224,60).text("Long archive name").card(new UiCard("formula","record",0xff77eeee,false,art())).action(new ActionId("demo:select"+i)).build(),
    UiNodes.node("delete"+i,UiDocument.Kind.BUTTON).size(224,22).action(new ActionId("demo:delete"+i)).build()).build());
  var row=UiNodes.node("collection",UiDocument.Kind.ROW).size(680,100).add(columns.toArray(UiDocument.Node[]::new)).build();
  var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(680,240).add(UiNodes.node("viewport",UiDocument.Kind.SCROLL).size(680,180).add(row).build()).build();
  var narrow=UiResponsiveLayout.window(root,320,240,(text,w)->9).children().getFirst().children().getFirst();
  assertEquals(UiDocument.Kind.COLUMN,narrow.kind());assertEquals(3,narrow.children().size());
  assertTrue(narrow.children().stream().allMatch(n->n.bounds().width()>=260));
  var wide=UiResponsiveLayout.window(root,960,540,(text,w)->9).children().getFirst().children().getFirst();
  assertEquals(UiDocument.Kind.ROW,wide.kind());assertEquals(3,wide.children().size());
 }

 @Test void illustratedAdaptiveWorkspaceLeavesRoomForItsStickyFooter(){
  var first=UiNodes.node("list",UiDocument.Kind.SCROLL).size(340,118).add(card("choice")).build();
  var second=UiNodes.node("detail",UiDocument.Kind.SCROLL).size(340,118).add(UiNodes.node("description",UiDocument.Kind.TEXT).size(330,400).text("Full description").build()).build();
  var panes=UiNodes.node("panes",UiDocument.Kind.ADAPTIVE).size(680,118).adaptive("detail","list",600,900).add(first,second).build();
  var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(680,300).add(UiNodes.node("heading",UiDocument.Kind.TEXT).size(680,12).text("Collection").build(),
   panes,UiNodes.node("back",UiDocument.Kind.BUTTON).size(200,22).action(new ActionId("demo:back")).build()).build();
  for(int width:List.of(320,427,640,960)){
   var placed=UiResponsiveLayout.window(root,width,240,(text,w)->9);
   assertEquals(180,placed.bounds().height());
   assertTrue(placed.children().stream().mapToDouble(n->n.bounds().height()).sum()+8<=180);
   assertEquals(width<600?1:2,placed.children().get(1).children().size());
   assertEquals(22,placed.children().getLast().bounds().height());
  }
 }

}
