package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ItemTransfersTest {
 final ItemTransfers engine=new ItemTransfers(new ItemTransfers.Codec(){
  public int count(ItemStores.Item i){return i.bytes()[0];}public int maximum(ItemStores.Item i){return i.bytes()[1];}
  public boolean similar(ItemStores.Item a,ItemStores.Item b){return a.format().equals(b.format())&&Arrays.equals(Arrays.copyOfRange(a.bytes(),1,a.bytes().length),Arrays.copyOfRange(b.bytes(),1,b.bytes().length));}
  public ItemStores.Item withCount(ItemStores.Item i,int n){byte[] b=i.bytes();b[0]=(byte)n;return new ItemStores.Item(i.format(),b);}
 });
 ItemStores.Item item(int n,int max,int metadata){return new ItemStores.Item(new ActionId("test:full"),new byte[]{(byte)n,(byte)max,(byte)metadata});}
 ItemTransfers.Slot slot(String name,ItemStores.Item item,int limit,boolean readOnly,Predicate<ItemStores.Item> accepts){return new ItemTransfers.Slot(new ItemStores.Cell(new ActionId("test:bag"),name),Optional.ofNullable(item),limit,readOnly,accepts);}
 ItemTransfers.Slot slot(String name,ItemStores.Item item){return slot(name,item,64,false,i->true);}
 int amount(Optional<ItemStores.Item> i){return i.map(v->(int)v.bytes()[0]).orElse(0);}
 @Test void splitRoundsUpAndSingleInsertPreservesAllComponents(){var original=item(13,64,99);var split=engine.click(slot("one",original),Optional.empty(),true);assertEquals(7,amount(split.cursorAfter()));assertEquals(6,amount(split.changes().getFirst().after()));assertEquals(99,split.cursorAfter().get().bytes()[2]);var put=engine.click(slot("two",null),split.cursorAfter(),true);assertEquals(1,amount(put.changes().getFirst().after()));assertEquals(6,amount(put.cursorAfter()));assertEquals(13,original.bytes()[0]);}
 @Test void filterAndReadOnlyAreCheckedForBothSwapAndInsert(){var onlyOne=slot("one",item(2,64,1),64,false,i->i.bytes()[2]==1);var wrong=item(10,64,2);assertEquals(ItemStores.Result.FILTERED,engine.click(onlyOne,Optional.of(wrong),false).result());assertEquals(ItemStores.Result.FILTERED,engine.click(slot("two",null,64,false,i->false),Optional.of(wrong),true).result());assertEquals(ItemStores.Result.DENIED,engine.click(slot("ro",wrong,64,true,i->true),Optional.empty(),false).result());assertTrue(engine.click(onlyOne,Optional.empty(),false).changed());}
 @Test void fullAndComponentIncompatibleStacksNeverMerge(){var full=engine.click(slot("one",item(16,16,1)),Optional.of(item(3,16,1)),false);assertEquals(ItemStores.Result.FULL,full.result());assertFalse(full.changed());var swap=engine.click(slot("one",item(5,64,1)),Optional.of(item(3,64,2)),true);assertEquals(1,swap.cursorAfter().get().bytes()[2]);assertEquals(2,swap.changes().getFirst().after().get().bytes()[2]);assertEquals(5,amount(swap.cursorAfter()));}
 @Test void shiftMergesBeforeEmptiesSkipsFilteredAndLeavesExactRemainder(){var route=engine.route(slot("source",item(50,64,7)),List.of(slot("empty",null),slot("merge",item(60,64,7)),slot("blocked",null,64,false,i->false),slot("readonly",null,64,true,i->true)),20);assertEquals(List.of("source","merge","empty"),route.changes().stream().map(c->c.cell().slot()).toList());assertEquals(30,amount(route.changes().get(0).after()));assertEquals(64,amount(route.changes().get(1).after()));assertEquals(16,amount(route.changes().get(2).after()));}
 @Test void partialRouteIsOneCompletePlanAndDuplicateCellsAreRejected(){var source=slot("source",item(12,64,7));var route=engine.route(source,List.of(slot("target",item(62,64,7))),12);assertEquals(10,amount(route.changes().get(0).after()));assertEquals(64,amount(route.changes().get(1).after()));assertThrows(IllegalArgumentException.class,()->engine.route(source,List.of(source),12));assertEquals(ItemStores.Result.FULL,engine.route(source,List.of(slot("target",item(64,64,7))),12).result());}

 @Test void directedMoveReportsDenialAndFilterWithoutTouchingTheCursor() {
  var source = slot("source", item(11, 64, 7));
  assertEquals(ItemStores.Result.DENIED,
          engine.move(source, slot("readonly", null, 64, true, i -> true), 8).result());
  assertEquals(ItemStores.Result.FILTERED,
          engine.move(source, slot("filter", null, 64, false, i -> false), 8).result());
  assertEquals(ItemStores.Result.FULL,
          engine.move(source, slot("other", item(2, 64, 8)), 8).result());
  var move = engine.move(source, slot("limited", item(2, 64, 7), 5, false, i -> true), 8);
  assertEquals(ItemStores.Result.APPLIED, move.result());
  assertEquals(List.of(8, 5), move.changes().stream().map(change -> amount(change.after())).toList());
  assertTrue(move.cursorBefore().isEmpty());
  assertTrue(move.cursorAfter().isEmpty());
 }

 @Test void outputAllowsCollectionWithoutAcceptingDepositsOrSwaps() {
  var output = new ItemTransfers.Slot(
          new ItemStores.Cell(new ActionId("test:bag"), "output"),
          Optional.of(item(7, 64, 6)), 64, ItemStores.SlotAccess.OUTPUT_ONLY, ignored -> true);
  var input = slot("input", item(5, 64, 6));
  assertEquals(ItemStores.Result.DENIED, engine.move(input, output, 1).result());
  assertEquals(ItemStores.Result.DENIED, engine.click(output, Optional.of(item(3, 64, 7)), false).result());

  var split = engine.click(output, Optional.empty(), true);
  assertEquals(4, amount(split.cursorAfter()));
  assertEquals(3, amount(split.changes().getFirst().after()));
  var partial = engine.click(output, Optional.of(item(62, 64, 6)), false);
  assertEquals(64, amount(partial.cursorAfter()));
  assertEquals(5, amount(partial.changes().getFirst().after()));
  assertEquals(ItemStores.Result.FULL, engine.click(output, Optional.of(item(64, 64, 6)), true).result());

  assertEquals(ItemStores.Result.APPLIED, engine.move(output, input, 2).result());
  assertEquals(ItemStores.Result.FULL, engine.route(input, List.of(output), 1).result());
  assertEquals(ItemStores.Result.APPLIED, engine.route(output, List.of(input), 2).result());
 }

 @Test void ownerRecipeChecksEveryParticipantBeforeReturningChanges() {
  var input = slot("input", item(5, 64, 3));
  var output = new ItemTransfers.Slot(
          new ItemStores.Cell(new ActionId("test:bag"), "output"),
          Optional.empty(), 4, ItemStores.SlotAccess.OUTPUT_ONLY, i -> i.bytes()[2] == 7);
  var first = new ItemStores.Change(input.cell(), input.item(), Optional.of(item(3, 64, 3)));
  var produce = new ItemStores.Change(output.cell(), output.item(), Optional.of(item(2, 64, 7)));
  var recipe = engine.replace(List.of(first, produce), cell -> cell.equals(input.cell()) ? input : output);
  assertEquals(List.of(first, produce), recipe.changes());

  var stale = new ItemStores.Change(output.cell(), produce.after(), Optional.empty());
  var refused = engine.replace(List.of(first, stale), cell -> cell.equals(input.cell()) ? input : output);
  assertEquals(ItemStores.Result.STATE_CHANGED, refused.result());
  assertFalse(refused.changed());
 }
}
