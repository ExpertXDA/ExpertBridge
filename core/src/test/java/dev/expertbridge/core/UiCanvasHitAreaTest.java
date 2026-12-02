package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class UiCanvasHitAreaTest {
  @Test void fittedInteractiveCanvasIsCenteredInsideItsScrollViewportAtEveryAspectRatio() {
    for(var dimensions:List.of(new int[]{220,220},new int[]{300,200}))
    for(int width:List.of(320,427,854,1920))for(int height:List.of(240,480,1080)) {
      int cw=dimensions[0],ch=dimensions[1];
      var canvas=UiNodes.node("grid",UiDocument.Kind.CANVAS).size(cw,ch)
          .canvas(new UiCanvas.Scene(List.of()))
          .add(UiNodes.node("hit",UiDocument.Kind.BUTTON).at(.1*cw-10,.9*ch-9)
              .size(20,18).text("A").action(new ActionId("example:point")).build()).build();
      var header=UiNodes.node("heading",UiDocument.Kind.CARD).size(680,32).text("Plot")
          .card(new UiCard("","",0xffccaadd,false,new UiCanvas.Scene(List.of()))).build();
      var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(680,280)
          .add(header,UiNodes.node("viewport",UiDocument.Kind.SCROLL).size(680,220).add(canvas).build()).build();
      var layout=UiResponsiveLayout.window(root,width,height,(text,w)->10);
      var viewport=find(layout,"viewport");var placed=find(layout,"grid");var hit=find(layout,"hit");
      double left=placed.bounds().x(),right=viewport.bounds().width()-4-left-placed.bounds().width();
      assertTrue(left>=0&&right>=0);
      assertEquals(left,right,.01,"Unbalanced canvas margins at "+width+"x"+height);
      assertEquals(cw/(double)ch,placed.bounds().width()/placed.bounds().height(),.02);
      assertTrue(placed.bounds().height()<=viewport.bounds().height());
      assertEquals(.1*placed.bounds().width(),hit.bounds().x()+hit.bounds().width()/2,.6);
      assertEquals(.9*placed.bounds().height(),hit.bounds().y()+hit.bounds().height()/2,.6);
      assertEquals(20,hit.bounds().width());assertEquals(18,hit.bounds().height());
      assertEquals(new ActionId("example:point"),hit.action());
    }
  }
  @Test void canvasPointChildrenRequireExplicitNewSchemaAndRoundTripAsOrdinaryActions() {
    var canvas=UiNodes.node("grid",UiDocument.Kind.CANVAS).size(220,220).canvas(new UiCanvas.Scene(List.of()))
        .add(UiNodes.node("point",UiDocument.Kind.BUTTON).at(10,10).size(20,18).text("1")
            .action(new ActionId("example:point")).build()).build();
    assertThrows(IllegalArgumentException.class,()->new UiDocument(new ActionId("example:grid"),22,canvas));
    var document=new UiDocument(new ActionId("example:grid"),23,canvas);
    assertEquals(23,document.minimumSchema());UiSupport.validate(document);
    var packet=new UiWire.Snapshot(UUID.randomUUID(),1,1,document);
    assertEquals(packet,UiWire.decode(UiWire.encode(packet)));
    assertThrows(IllegalArgumentException.class,()->UiNodes.node("bad",UiDocument.Kind.CANVAS).canvas(new UiCanvas.Scene(List.of()))
        .add(UiNodes.node("input",UiDocument.Kind.TEXT_FIELD).size(20,18).action(new ActionId("example:input")).build()).build());
  }
  private UiDocument.Node find(UiDocument.Node node,String key) {
    if(node.key().equals(key))return node;
    for(var child:node.children()){var found=find(child,key);if(found!=null)return found;}
    return null;
  }
  @Test void normalizedMarksAndNativePointHitAreasStayAlignedAcrossResponsiveWidths() {
    var canvas=UiNodes.node("grid",UiDocument.Kind.CANVAS).size(220,220)
        .canvas(new UiCanvas.Scene(List.of(new UiCanvas.Mark("point",UiCanvas.Shape.DOT,List.of(new UiCanvas.Point(.91,.09)),.02,.008,0xffeeaadd,UiCanvas.Motion.STILL))))
        .add(UiNodes.node("hit",UiDocument.Kind.BUTTON).at(.91*220-10,.09*220-9).size(20,18)
            .text("1").action(new ActionId("example:point")).build())
        .add(UiNodes.node("edges",UiDocument.Kind.CANVAS).size(220,220)
            .canvas(new UiCanvas.Scene(List.of(new UiCanvas.Mark("edge",UiCanvas.Shape.LINE,
                List.of(new UiCanvas.Point(.09,.09),new UiCanvas.Point(.91,.09)),0,.008,0xffeeaadd,UiCanvas.Motion.STILL)))).build()).build();
    var root=UiNodes.node("root",UiDocument.Kind.COLUMN).size(680,280).insets(12,8,12,8,4).add(canvas).build();
    for(int width:List.of(200,320,427,480,854,1920)){
      var layout=UiResponsiveLayout.window(root,width,480,(text,w)->10);
      var placed=find(layout,"grid");var hit=find(layout,"hit");var edges=find(layout,"edges");
      assertEquals(placed.bounds().width(),placed.bounds().height(),1);
      assertEquals(.91*placed.bounds().width(),hit.bounds().x()+hit.bounds().width()/2,.6);
      assertEquals(.09*placed.bounds().height(),hit.bounds().y()+hit.bounds().height()/2,.6);
      assertEquals(20,hit.bounds().width());assertEquals(18,hit.bounds().height());
      assertEquals(placed.bounds().width(),edges.bounds().width(),1);
      assertEquals(placed.bounds().height(),edges.bounds().height(),1);
      assertEquals(new ActionId("example:point"),hit.action());
    }
  }
}
