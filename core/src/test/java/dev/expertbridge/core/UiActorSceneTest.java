package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UiActorSceneTest {
 private UiMesh.Scene mesh(){return new UiMesh.Scene(List.of(new UiMesh.Part("heart",List.of(new UiMesh.Vertex(0,1,0),new UiMesh.Vertex(-1,-1,0),new UiMesh.Vertex(1,-1,0)),List.of(new UiMesh.Face(0,1,2,0xffb878cb)),new UiMesh.Vertex(0,0,0),new UiMesh.Vertex(0,.1f,0),0,0)),0,0,.8f);}
 @Test void composedSceneAndProfileRoundTripWithSchemaBoundary(){
  var actor=UiNodes.node("actor",UiDocument.Kind.ACTOR_SCENE).actorScene(new UiActorScene(UiEntityPreview.self(List.of(),0xffb878cb),mesh(),UiActorScene.Pose.HANDS_FORWARD)).build();
  var portrait=UiNodes.node("portrait",UiDocument.Kind.PLAYER_PORTRAIT).playerPortrait(new UiPlayerPortrait(UUID.randomUUID(),"ExpertX_DA")).build();
  var doc=new UiDocument(new ActionId("consumer:party"),22,UiNodes.node("root",UiDocument.Kind.ROW).add(actor,portrait).build());UiSupport.validate(doc);
  var packet=new UiWire.Snapshot(UUID.randomUUID(),1,1,doc);assertEquals(packet,UiWire.decode(UiWire.encode(packet)));
  assertEquals(22,doc.minimumSchema());assertFalse(UiSupport.components(UiDocument.Surface.WINDOW,21).contains(UiDocument.Kind.ACTOR_SCENE));
  assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),21,doc.root()));
 }
 @Test void budgetsAndNoMixedLegacyProps(){
  assertThrows(IllegalArgumentException.class,()->new UiPlayerPortrait(UUID.randomUUID(),"../../skin"));
  assertThrows(IllegalArgumentException.class,()->new UiPlayerPortrait(UUID.randomUUID(),"Player","http://host/skin",""));
  var nodes=new ArrayList<UiDocument.Node>();for(int i=0;i<25;i++)nodes.add(UiNodes.node("p"+i,UiDocument.Kind.PLAYER_PORTRAIT).playerPortrait(new UiPlayerPortrait(UUID.randomUUID(),"Player")).build());
  var doc=new UiDocument(new ActionId("consumer:many"),22,UiNodes.node("root",UiDocument.Kind.ROW).add(nodes.toArray(UiDocument.Node[]::new)).build());assertThrows(IllegalArgumentException.class,()->UiSupport.validate(doc));
 }
 @Test void composedActorKeepsIllustratedChromeAndResponsiveScenePolicy(){
  var preview=UiEntityPreview.self(List.of(),0xffb878cb);
  for(int width:List.of(320,480,854)){
   var actor=UiNodes.node("actor",UiDocument.Kind.ACTOR_SCENE).size(220,220).actorScene(new UiActorScene(preview,mesh(),UiActorScene.Pose.HANDS_FORWARD)).build();
   var old=UiNodes.node("actor",UiDocument.Kind.ENTITY_PREVIEW).size(220,220).entityPreview(preview).build();
   var text=UiNodes.node("info",UiDocument.Kind.TEXT).size(340,80).text("Readable knowledge").build();
   var composed=UiNodes.node("root",UiDocument.Kind.COLUMN).size(800,300).add(UiNodes.node("scroll",UiDocument.Kind.SCROLL).size(800,220).add(UiNodes.node("scene",UiDocument.Kind.ROW).size(800,220).add(actor,text).build()).build()).build();
   var legacy=UiNodes.node("root",UiDocument.Kind.COLUMN).size(800,300).add(UiNodes.node("scroll",UiDocument.Kind.SCROLL).size(800,220).add(UiNodes.node("scene",UiDocument.Kind.ROW).size(800,220).add(old,text).build()).build()).build();
   assertTrue(UiResponsiveLayout.illustrated(composed));var a=UiResponsiveLayout.window(composed,width,480,(s,w)->10);var b=UiResponsiveLayout.window(legacy,width,480,(s,w)->10);
   assertEquals(b.bounds(),a.bounds());var ar=a.children().getFirst().children().getFirst();var br=b.children().getFirst().children().getFirst();assertEquals(br.bounds(),ar.bounds());assertEquals(br.children().size(),ar.children().size());
   for(int i=0;i<ar.children().size();i++)assertEquals(br.children().get(i).bounds(),ar.children().get(i).bounds());
  }
 }
}
