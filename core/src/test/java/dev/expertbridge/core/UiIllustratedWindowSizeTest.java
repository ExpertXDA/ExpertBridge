package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiIllustratedWindowSizeTest {
 private UiDocument.Node document(int preferredHeight,String heading){
  var art=new UiCanvas.Scene(List.of());
  var card=UiNodes.node("choice",UiDocument.Kind.CARD).size(170,126).text("Independent choice")
   .card(new UiCard("Local artwork","",0xffbfabe8,false,art)).action(new ActionId("demo:choose")).build();
  return UiNodes.node("root",UiDocument.Kind.COLUMN).size(520,preferredHeight).insets(12,6,12,6,4).add(
   UiNodes.node("heading",UiDocument.Kind.TEXT).size(496,12).text(heading).build(),
   UiNodes.node("viewport",UiDocument.Kind.SCROLL).size(496,140).add(card).build(),
   UiNodes.node("confirm",UiDocument.Kind.BUTTON).size(180,22).text("Confirm").action(new ActionId("demo:confirm")).build()).build();
 }
 private UiDocument.Node layout(UiDocument.Node root,int width,int height){
  return UiResponsiveLayout.window(root,width,height,(text,w)->Math.max(9,9*((text.length()*6+w-1)/w)));
 }
 private void assertActionsFit(UiDocument.Node root){
  var pad=(UiInsets)root.control();
  double occupied=pad.top()+pad.bottom()+root.children().stream().mapToDouble(n->n.bounds().height()).sum()+pad.gap()*(root.children().size()-1);
  assertTrue(occupied<=root.bounds().height(),"Fixed footer must stay inside the authored window");
  assertEquals(22,root.children().getLast().bounds().height());
  assertEquals(new ActionId("demo:confirm"),root.children().getLast().action());
 }
 @Test void explicitWindowStaysCompactOnTallScreensAndClampsOnSmallScreens(){
  var source=document(240,"Independent SDK");
  for(int width:List.of(320,427,640,1280))for(int height:List.of(240,360,720,1080)){
   var placed=layout(source,width,height);
   assertEquals(Math.min(240,height-60),placed.bounds().height());
   assertActionsFit(placed);
   assertEquals(new ActionId("demo:choose"),placed.children().get(1).children().getFirst().action());
  }
  assertEquals(240,source.bounds().height());
  assertEquals(140,source.children().get(1).bounds().height());
 }
 @Test void wrappedFixedTextCanGrowPreferenceWithoutPushingFooterOutside(){
  var source=document(80,"Long localized confirmation ".repeat(12));
  var placed=layout(source,320,720);
  assertTrue(placed.bounds().height()>80);
  assertTrue(placed.bounds().height()<=660);
  assertTrue(placed.children().get(1).bounds().height()>=16);
  assertActionsFit(placed);
 }
 @Test void unspecifiedHeightKeepsViewportPolicy(){
  for(int height:List.of(240,360,720)){
   var placed=layout(document(1,"Unspecified height"),640,height);
   assertEquals(height-60,placed.bounds().height());
   assertActionsFit(placed);
  }
 }
}
