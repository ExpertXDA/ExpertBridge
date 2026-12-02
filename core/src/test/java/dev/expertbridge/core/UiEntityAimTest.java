package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiEntityAimTest {
 private UiDocument document(String target,int schema){
  var aim=new UiEntityAim(UiEntityPreview.self(List.of(),0xffb878cb),target,UiEntityAim.Arm.OFF_HAND,180);
  return new UiDocument(new ActionId("example:aim"),schema,UiNodes.node("root",UiDocument.Kind.ROW)
      .add(UiNodes.node("actor",UiDocument.Kind.ENTITY_PREVIEW).entityAim(aim).build(),
          UiNodes.node("point",UiDocument.Kind.BUTTON).text("Point").action(new ActionId("example:point")).build()).build());
 }
 @Test void directedActorRoundTripsWithoutChangingTheOldPreviewWire(){
  var doc=document("point",24);UiSupport.validate(doc);assertEquals(24,doc.minimumSchema());
  var packet=new UiWire.Snapshot(UUID.randomUUID(),1,1,doc);byte[] bytes=UiWire.encode(packet);
  assertEquals(packet,UiWire.decode(bytes));
  for(int i=0;i<bytes.length;i++){final int length=i;assertThrows(IllegalArgumentException.class,()->UiWire.decode(Arrays.copyOf(bytes,length)));}
  assertThrows(IllegalArgumentException.class,()->document("point",23));
  assertThrows(IllegalArgumentException.class,()->UiWire.encode(packet,23));
  var oldCaps=new UiCapabilities(23,Map.of(UiDocument.Surface.WINDOW,UiSupport.components(UiDocument.Surface.WINDOW,23)),1024,256,128,512*1024);
  assertFalse(oldCaps.supports(doc));
  var old=new UiDocument(new ActionId("example:old"),20,UiNodes.node("actor",UiDocument.Kind.ENTITY_PREVIEW)
      .entityPreview(UiEntityPreview.self(List.of(),0xffb878cb)).build());
  var previous=new UiWire.Snapshot(UUID.randomUUID(),1,1,old);
  assertEquals(previous,UiWire.decode(UiWire.encode(previous)));assertEquals(20,old.minimumSchema());
 }
 @Test void targetsBudgetsAndReadOnlySurfaceAreEnforced(){
  assertThrows(IllegalArgumentException.class,()->UiSupport.validate(document("missing",24)));
  assertThrows(IllegalArgumentException.class,()->UiSupport.validate(document("actor",24)));
  UiSupport.validate(document("",24));
  assertThrows(IllegalArgumentException.class,()->new UiEntityAim(UiEntityPreview.self(List.of(),0xffb878cb),"../point",UiEntityAim.Arm.MAIN_HAND,180));
  assertThrows(IllegalArgumentException.class,()->new UiEntityAim(UiEntityPreview.self(List.of(),0xffb878cb),"point",UiEntityAim.Arm.MAIN_HAND,501));
  assertFalse(UiSupport.actionValue(document("point",24).index().get("actor"),""));
  var nodes=new ArrayList<UiDocument.Node>();
  for(int i=0;i<5;i++)nodes.add(UiNodes.node("actor"+i,UiDocument.Kind.ENTITY_PREVIEW)
      .entityAim(new UiEntityAim(UiEntityPreview.self(List.of(),0xffb878cb),"",UiEntityAim.Arm.MAIN_HAND,0)).build());
  var many=new UiDocument(new ActionId("example:many"),24,UiNodes.node("root",UiDocument.Kind.ROW).add(nodes.toArray(UiDocument.Node[]::new)).build());
  assertThrows(IllegalArgumentException.class,()->UiSupport.validate(many));
 }
 @Test void retargetIsSmoothBoundedAndClearsWithoutServerFrameUpdates(){
  var motion=new UiAimMotion();var initial=motion.sample(.8,-.7,true,0,180,false);
  assertEquals(0,initial.weight());var a=motion.sample(.8,-.7,true,50,180,false);
  assertTrue(a.weight()>0&&a.weight()<1);assertTrue(a.pitch()<0&&a.yaw()<0);
  var b=motion.sample(-.8,.7,true,100,180,false);
  assertTrue(b.yaw()>a.yaw());assertTrue(b.pitch()>a.pitch());
  for(int time=150;time<=1000;time+=50)b=motion.sample(-.8,.7,true,time,180,false);
  assertTrue(b.weight()>.99&&b.yaw()>0&&b.pitch()<0);
  for(int time=1050;time<=2000;time+=50)b=motion.sample(0,0,false,time,180,false);
  assertEquals(0,b.pitch(),.001);assertEquals(0,b.yaw(),.001);assertEquals(0,b.weight(),.001);
 }
 @Test void reducedMotionHasOneMeaningfulStaticPoseAndRejectsNonfiniteInput(){
  var motion=new UiAimMotion();var first=motion.sample(.8,-.7,true,0,180,true);
  assertEquals(1,first.weight());assertTrue(first.pitch()<0&&first.yaw()<0);
  assertEquals(first,motion.sample(.8,-.7,true,10000,180,true));
  assertEquals(new UiAimMotion.Frame(0,0,0),motion.sample(0,0,false,10001,180,true));
  assertThrows(IllegalArgumentException.class,()->motion.sample(Double.NaN,0,true,1,180,false));
 }
 @Test void distantTargetsPreserveProjectedSlopeInsteadOfClippingAxesIndependently(){
  var value=new UiAimMotion().sample(30,15,true,0,240,true);
  double horizontal=Math.sin(value.yaw())*Math.sin(value.pitch());
  double vertical=Math.cos(value.pitch());
  assertEquals(.5,vertical/horizontal,.000001);
 }
}
