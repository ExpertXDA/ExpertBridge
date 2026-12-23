package dev.expertbridge.core;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
class ItemJournalTest {
 @TempDir Path directory;
 ItemJournal.Cell a=new ItemJournal.Cell("demo:player:1234","one"),b=new ItemJournal.Cell("demo:player:1234","two");
 byte[] item={1,2,3,0,42};
 ItemJournal.Intent operation(UUID id,ItemJournal.Domain domain,List<ItemJournal.Change> changes){return new ItemJournal.Intent(id,domain,changes,new byte[]{17});}
 void close(ItemJournal store)throws Exception{store.close();assertTrue(store.awaitClose(5,TimeUnit.SECONDS));}
 @Test void atomicInternalTransferSurvivesReopenAndReplay()throws Exception{
  var store=ItemJournal.open(directory).get();UUID seed=UUID.randomUUID();assertEquals(ItemJournal.Outcome.PREPARED,store.prepare(operation(seed,ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(a,new byte[0],item)))).get());store.commit(seed).get();
  UUID move=UUID.randomUUID();var intent=operation(move,ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(a,item,new byte[0]),new ItemJournal.Change(b,new byte[0],item)));
  store.prepare(intent).get();store.commit(move).get();close(store);store=ItemJournal.open(directory).get();assertArrayEquals(new byte[0],store.read(a).get());assertArrayEquals(item,store.read(b).get());assertEquals(ItemJournal.Outcome.ALREADY_COMMITTED,store.prepare(intent).get());assertEquals(ItemJournal.Outcome.ALREADY_COMMITTED,store.commit(move).get());close(store);
 }
 @Test void singleWriteCommitsOnlyOneCompetingTransferAndReturnsOneSnapshot() throws Exception {
  var source = new ItemJournal.Cell("demo:stations/forge", "input");
  var primary = operation(UUID.randomUUID(), ItemJournal.Domain.BRIDGE_ONLY, List.of(
          new ItemJournal.Change(source, item, new byte[0]), new ItemJournal.Change(a, new byte[0], item)));
  var competing = operation(UUID.randomUUID(), ItemJournal.Domain.BRIDGE_ONLY, List.of(
          new ItemJournal.Change(source, item, new byte[0]), new ItemJournal.Change(b, new byte[0], item)));
  var store = ItemJournal.open(directory).get();
  assertEquals(ItemJournal.Outcome.COMMITTED, store.commitInternal(operation(
          UUID.randomUUID(), ItemJournal.Domain.BRIDGE_ONLY,
          List.of(new ItemJournal.Change(source, new byte[0], item)))).get());
  var first = store.commitInternal(primary);
  var second = store.commitInternal(competing);
  assertEquals(ItemJournal.Outcome.COMMITTED, first.get());
  assertEquals(ItemJournal.Outcome.CONFLICT, second.get());
  close(store);
  store = ItemJournal.open(directory).get();
  try {
   var snapshot = store.readCells(List.of(source, a, b)).get();
   assertArrayEquals(new byte[0], snapshot.get(source));
   assertArrayEquals(item, snapshot.get(a));
   assertArrayEquals(new byte[0], snapshot.get(b));
   snapshot.get(a)[0] = 99;
   assertArrayEquals(item, store.read(a).get());
   assertEquals(ItemJournal.Outcome.ALREADY_COMMITTED, store.commitInternal(primary).get());
  } finally {
   close(store);
  }
 }
 @Test void unresolvedExternalParticipantRemainsLockedAfterRestart()throws Exception{
  var store=ItemJournal.open(directory).get();UUID move=UUID.randomUUID();var intent=operation(move,ItemJournal.Domain.VANILLA,List.of(new ItemJournal.Change(a,new byte[0],item)));store.prepare(intent).get();close(store);
  store=ItemJournal.open(directory).get();assertEquals(1,store.recovery().get().size());assertEquals(ItemJournal.Outcome.LOCKED,store.prepare(operation(UUID.randomUUID(),ItemJournal.Domain.BRIDGE_ONLY,intent.changes())).get());var reopened=store;assertThrows(ExecutionException.class,()->reopened.commit(move).get());
  assertEquals(ItemJournal.Outcome.COMMITTED,store.resolve(move,true,new byte[]{88}).get());assertTrue(Files.exists(directory.resolve("recovery-"+move+".ebj")));assertArrayEquals(item,store.read(a).get());close(store);
 }
 @Test void nativeCheckpointCanOnlyFinalizeMatchingEvidenceAndHidesReservedCells() throws Exception {
  var evidence = new byte[] {17};
  var pending = operation(UUID.randomUUID(), ItemJournal.Domain.VANILLA,
          List.of(new ItemJournal.Change(a, new byte[0], item)));
  var store = ItemJournal.open(directory).get();
  assertEquals(ItemJournal.Outcome.PREPARED, store.prepare(pending).get());
  close(store);
  store = ItemJournal.open(directory).get();
  var reopened = store;
  try {
   assertInstanceOf(ItemJournal.ReservedCell.class, assertThrows(ExecutionException.class,
           () -> reopened.readUnreservedCells(List.of(a)).get()).getCause());
   assertEquals(ItemJournal.Outcome.CONFLICT,
           store.finishVanillaCheckpoint(pending.operation(), true, new byte[] {42}).get());
   assertEquals(ItemJournal.Outcome.COMMITTED,
           store.finishVanillaCheckpoint(pending.operation(), true, evidence).get());
   assertArrayEquals(item, store.readUnreservedCells(List.of(a)).get().get(a));
   assertEquals(ItemJournal.Outcome.CONFLICT,
           store.finishVanillaCheckpoint(pending.operation(), false, evidence).get());
  } finally {
   close(store);
  }
 }
 @Test void unknownFormatPreserved()throws Exception{
  Path file=directory.resolve("items.ebj");byte[] future={69,66,73,74,0,0,0,99};Files.write(file,future);assertThrows(ExecutionException.class,()->ItemJournal.open(directory).get());assertArrayEquals(future,Files.readAllBytes(file));
 }
 @Test void callerArraysCannotAlterPreparedEvidence()throws Exception{
  var store=ItemJournal.open(directory).get();UUID id=UUID.randomUUID();byte[] value=item.clone();var intent=operation(id,ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(a,new byte[0],value)));value[0]=99;store.prepare(intent).get();store.commit(id).get();byte[] read=store.read(a).get();assertEquals(1,read[0]);read[0]=0;assertEquals(1,store.read(a).get()[0]);close(store);
 }
 @Test void duplicatePendingAndAbortedRequestsCannotBecomeFreshTransfers()throws Exception{
 var store=ItemJournal.open(directory).get();UUID id=UUID.randomUUID();var intent=operation(id,ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(a,new byte[0],item)));assertEquals(ItemJournal.Outcome.PREPARED,store.prepare(intent).get());assertEquals(ItemJournal.Outcome.ALREADY_PREPARED,store.prepare(intent).get());assertEquals(ItemJournal.Outcome.ABORTED,store.abort(id).get());close(store);store=ItemJournal.open(directory).get();assertEquals(ItemJournal.Outcome.ALREADY_ABORTED,store.prepare(intent).get());assertEquals(ItemJournal.Outcome.ALREADY_ABORTED,store.commit(id).get());assertArrayEquals(new byte[0],store.read(a).get());close(store);
 }
 @Test void corruptedSnapshotIsNeverReadAsEmptyStorage()throws Exception{
 var store=ItemJournal.open(directory).get();UUID id=UUID.randomUUID();store.prepare(operation(id,ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(a,new byte[0],item)))).get();store.commit(id).get();close(store);Path file=directory.resolve("items.ebj");byte[] corrupt=Files.readAllBytes(file);corrupt[corrupt.length/2]^=1;Files.write(file,corrupt);assertThrows(ExecutionException.class,()->ItemJournal.open(directory).get());assertArrayEquals(corrupt,Files.readAllBytes(file));
 }
 @Test void exclusiveWriterAndAutomaticInternalRecovery()throws Exception{
 var store=ItemJournal.open(directory).get();assertThrows(ExecutionException.class,()->ItemJournal.open(directory).get());UUID id=UUID.randomUUID();var intent=operation(id,ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(a,new byte[0],item)));store.prepare(intent).get();close(store);store=ItemJournal.open(directory).get();assertTrue(store.recovery().get().isEmpty());assertEquals(ItemJournal.Outcome.ALREADY_ABORTED,store.prepare(intent).get());assertArrayEquals(new byte[0],store.read(a).get());close(store);
 }
}
