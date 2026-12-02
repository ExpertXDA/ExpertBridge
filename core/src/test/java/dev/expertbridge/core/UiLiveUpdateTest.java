package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiLiveUpdateTest {
 private UiDocument doc(String value,String caption,boolean parentEnabled) {
  return new UiDocument(new ActionId("demo:live"),UiDocument.SCHEMA,
   UiNodes.node("root",UiDocument.Kind.COLUMN).size(240,80).enabled(parentEnabled).add(
    UiNodes.node("mana",UiDocument.Kind.TEXT).text(value).build(),
    UiNodes.node("edit",UiDocument.Kind.BUTTON).text(caption).action(new ActionId("demo:edit")).build()).build());
 }
 @Test void optInReadOnlyRefreshPreservesReadyControlsBeforeLatestAck() {
  UUID player=UUID.randomUUID();var service=new ServerUis(p->true,(p,b)->{},()->0,e->{throw e;});
  service.negotiate(player,1);var owner=service.register("demo");UUID session=owner.open(player,doc("10","Edit",true));
  service.receive(player,new Wire.UiReady(1,session,1));var actions=new ArrayList<Uis.Action>();owner.onAction(actions::add);
  assertTrue(owner.updateLive(player,session,doc("11","Edit",true)));
  service.receive(player,new Wire.UiAction(1,session,1,0,"edit",""));
  assertEquals(1,actions.size());assertEquals(2,actions.getFirst().revision());
  assertTrue(owner.current(player,session,actions.getFirst().revision()));
 }
 @Test void ordinaryUpdateStillExpiresEveryOldAction() {
  UUID p=UUID.randomUUID();var s=new ServerUis(id->true,(id,b)->{},()->0,e->{throw e;});s.negotiate(p,1);var o=s.register("demo");UUID id=o.open(p,doc("10","Edit",true));s.receive(p,new Wire.UiReady(1,id,1));
  var events=new ArrayList<Uis.Action>();o.onAction(events::add);o.update(p,id,doc("11","Edit",true));s.receive(p,new Wire.UiReady(1,id,2));s.receive(p,new Wire.UiAction(1,id,1,0,"edit",""));assertTrue(events.isEmpty());
 }
 @Test void changedControlOrAncestorRequiresNewAcknowledgement() {
  for(boolean parent:List.of(true,false)) {
   UUID p=UUID.randomUUID();var s=new ServerUis(id->true,(id,b)->{},()->0,e->{throw e;});s.negotiate(p,1);var o=s.register("demo");UUID id=o.open(p,doc("10","Edit",true));s.receive(p,new Wire.UiReady(1,id,1));
   var events=new ArrayList<Uis.Action>();o.onAction(events::add);o.updateLive(p,id,doc("11",parent?"Changed":"Edit",parent));
   s.receive(p,new Wire.UiAction(1,id,1,0,"edit",""));assertTrue(events.isEmpty());
   s.receive(p,new Wire.UiReady(1,id,2));s.receive(p,new Wire.UiAction(1,id,2,1,"edit",""));assertEquals(parent?1:0,events.size());
  }
 }
 @Test void disabledThenReenabledNeverResurrectsOldIntent() {
  UUID p=UUID.randomUUID();var s=new ServerUis(id->true,(id,b)->{},()->0,e->{throw e;});s.negotiate(p,1);var o=s.register("demo");UUID id=o.open(p,doc("10","Edit",true));s.receive(p,new Wire.UiReady(1,id,1));
  var events=new ArrayList<Uis.Action>();o.onAction(events::add);o.updateLive(p,id,doc("11","Edit",false));o.updateLive(p,id,doc("12","Edit",true));s.receive(p,new Wire.UiReady(1,id,3));s.receive(p,new Wire.UiAction(1,id,1,0,"edit",""));assertTrue(events.isEmpty());
 }
}
