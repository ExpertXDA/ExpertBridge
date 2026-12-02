package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UiMeshTest {
 private UiMesh.Scene scene(){return new UiMesh.Scene(List.of(new UiMesh.Part("part",List.of(new UiMesh.Vertex(0,1,0),new UiMesh.Vertex(-1,-1,0),new UiMesh.Vertex(1,-1,0)),List.of(new UiMesh.Face(0,1,2,0xffe0baff)),new UiMesh.Vertex(0,0,0),new UiMesh.Vertex(0,.2f,0),.02f,0)),0,0,.8f);}
 @Test void wireRoundTripAndCapabilityBoundary(){
  var node=UiNodes.node("shape",UiDocument.Kind.MESH).size(120,120).mesh(scene()).build();
  var doc=new UiDocument(new ActionId("consumer:scene"),21,node);UiSupport.validate(doc);
  var snapshot=new UiWire.Snapshot(UUID.randomUUID(),1,1,doc);assertEquals(snapshot,UiWire.decode(UiWire.encode(snapshot)));
  assertEquals(21,doc.minimumSchema());assertFalse(UiSupport.components(UiDocument.Surface.WINDOW,20).contains(UiDocument.Kind.MESH));
  assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),20,node));assertFalse(UiSupport.interactive(node.kind()));
 }
 @Test void malformedAndExcessiveGeometryRejectedBeforePresentation(){
  assertThrows(IllegalArgumentException.class,()->new UiMesh.Vertex(Float.NaN,0,0));
  var p=scene().parts().getFirst();assertThrows(IllegalArgumentException.class,()->new UiMesh.Part("part",p.vertices(),List.of(new UiMesh.Face(0,1,3,0xffffffff)),p.angles(),p.velocity(),0,0));
  assertThrows(IllegalArgumentException.class,()->new UiMesh.Scene(Collections.nCopies(9,p),0,0,1));
  var large=new UiMesh.Part("large",p.vertices(),Collections.nCopies(256,p.faces().getFirst()),p.angles(),p.velocity(),0,0);
  var parts=new ArrayList<UiMesh.Part>();for(int i=0;i<5;i++)parts.add(new UiMesh.Part("part"+i,large.vertices(),large.faces(),large.angles(),large.velocity(),0,0));
  assertThrows(IllegalArgumentException.class,()->new UiMesh.Scene(parts,0,0,1));
 }
}
