package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiLiveUpdateTest {
 @Test void declaredLiveButtonLabelsKeepAnUnchangedSiblingActionReady() {
  var player = UUID.randomUUID();
  var service = new ServerUis(id -> true, (id, bytes) -> {}, () -> 0, error -> { throw error; });
  service.negotiate(player, 1);
  var owner = service.register("demo");
  var session = owner.open(player, labeledButtons("10", "mana", true));
  service.receive(player, new Wire.UiReady(1, session, 1));
  var actions = new ArrayList<Uis.Action>();
  owner.onAction(actions::add);

  assertTrue(owner.updateLive(player, session, labeledButtons("11", "mana", true), Set.of("mana")));
  service.receive(player, new Wire.UiAction(1, session, 1, 0, "rewards", ""));

  assertEquals(1, actions.size());
  assertEquals("rewards", actions.getFirst().key());
  assertEquals(2, actions.getFirst().revision());
 }

 @Test void liveLabelsDoNotRelaxUnmarkedUpdatesOrActionChanges() {
  var player = UUID.randomUUID();
  var service = new ServerUis(id -> true, (id, bytes) -> {}, () -> 0, error -> { throw error; });
  service.negotiate(player, 1);
  var owner = service.register("demo");
  var session = owner.open(player, labeledButtons("10", "mana", true));
  service.receive(player, new Wire.UiReady(1, session, 1));
  var actions = new ArrayList<Uis.Action>();
  owner.onAction(actions::add);

  assertTrue(owner.updateLive(player, session, labeledButtons("11", "mana", true)));
  service.receive(player, new Wire.UiAction(1, session, 1, 0, "rewards", ""));
  assertTrue(actions.isEmpty());

  service.receive(player, new Wire.UiReady(1, session, 2));
  assertTrue(owner.updateLive(player, session, labeledButtons("12", "different", true), Set.of("mana")));
  service.receive(player, new Wire.UiAction(1, session, 2, 1, "rewards", ""));
  assertTrue(actions.isEmpty());

  service.receive(player, new Wire.UiReady(1, session, 3));
  assertTrue(owner.updateLive(player, session, labeledButtons("13", "different", false), Set.of("mana")));
  service.receive(player, new Wire.UiAction(1, session, 3, 2, "rewards", ""));
  assertTrue(actions.isEmpty());

  service.receive(player, new Wire.UiReady(1, session, 4));
  service.receive(player, new Wire.UiAction(1, session, 4, 3, "rewards", ""));
  assertEquals(1, actions.size());

  assertTrue(owner.updateLive(player, session, labeledButtons("13", "different", false, true), Set.of("mana")));
  service.receive(player, new Wire.UiAction(1, session, 4, 4, "rewards", ""));
  assertEquals(1, actions.size());
 }

 private UiDocument labeledButtons(String value, String action, boolean enabled) {
  return labeledButtons(value, action, enabled, false);
 }

 private UiDocument labeledButtons(String value, String action, boolean enabled, boolean selected) {
  return new UiDocument(new ActionId("demo:live"), UiDocument.SCHEMA,
    UiNodes.node("root", UiDocument.Kind.COLUMN).size(240, 80)
      .add(UiNodes.node("mana", UiDocument.Kind.BUTTON).text(value).tooltip("Mana: " + value)
        .enabled(enabled).action(new ActionId("demo:" + action)).buttonState(selected).build())
      .add(UiNodes.node("rewards", UiDocument.Kind.BUTTON).text("Rewards").action(new ActionId("demo:rewards")).build())
      .build());
 }

 @Test void changingAWindowShortcutInvalidatesActionsFromItsPreviousRevision() {
  UUID player = UUID.randomUUID();
  var service = new ServerUis(id -> true, (id, bytes) -> {}, () -> 0, error -> { throw error; });
  service.negotiate(player, 1);
  var owner = service.register("demo");
  var document = doc("10", "Edit", true);
  var original = document.withShortcuts(List.of(new UiShortcut("edit", 'E', UiShortcut.Modifier.CONTROL)));
  UUID session = owner.open(player, original);
  service.receive(player, new Wire.UiReady(1, session, 1));
  var events = new ArrayList<Uis.Action>();
  owner.onAction(events::add);
  var changed = document.withShortcuts(List.of(new UiShortcut("edit", 'F', UiShortcut.Modifier.ALT)));
  assertTrue(owner.updateLive(player, session, changed));
  service.receive(player, new Wire.UiAction(1, session, 1, 0, "edit", ""));
  assertTrue(events.isEmpty());
  service.receive(player, new Wire.UiReady(1, session, 2));
  service.receive(player, new Wire.UiAction(1, session, 2, 1, "edit", ""));
  assertEquals(1, events.size());
  assertEquals(2, events.getFirst().revision());
 }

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
