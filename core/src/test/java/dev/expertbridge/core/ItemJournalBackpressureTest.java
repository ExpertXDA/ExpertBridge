package dev.expertbridge.core;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class ItemJournalBackpressureTest {
 @TempDir Path directory;
 void block(ItemJournal store,CountDownLatch release)throws Exception{var field=ItemJournal.class.getDeclaredField("io");field.setAccessible(true);var worker=(ExecutorService)field.get(store);var entered=new CountDownLatch(1);worker.execute(()->{entered.countDown();try{release.await();}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}});assertTrue(entered.await(5,TimeUnit.SECONDS));}
 @Test void fullQueueRejectsNewWorkButCloseDrainsAndReleasesExclusiveWriter()throws Exception{
  var store=ItemJournal.open(directory).get(5,TimeUnit.SECONDS);var release=new CountDownLatch(1);var reads=new ArrayList<CompletableFuture<byte[]>>();
  try{block(store,release);for(int i=0;i<ItemJournal.MAX_QUEUED_OPERATIONS;i++)reads.add(store.read(new ItemJournal.Cell("demo:storage","slot")));assertEquals(ItemJournal.MAX_QUEUED_OPERATIONS,store.queuedOperations());var rejected=assertThrows(ExecutionException.class,()->store.read(new ItemJournal.Cell("demo:storage","extra")).get(1,TimeUnit.SECONDS));assertInstanceOf(RejectedExecutionException.class,rejected.getCause());store.close();assertFalse(store.awaitClose(20,TimeUnit.MILLISECONDS));release.countDown();assertTrue(store.awaitClose(5,TimeUnit.SECONDS));for(var read:reads)assertArrayEquals(new byte[0],read.get(1,TimeUnit.SECONDS));assertEquals(0,store.retainedWorkBytes());}
  finally{release.countDown();store.close();assertTrue(store.awaitClose(5,TimeUnit.SECONDS));}
  var reopened=ItemJournal.open(directory).get(5,TimeUnit.SECONDS);reopened.close();assertTrue(reopened.awaitClose(5,TimeUnit.SECONDS));
 }
 ItemJournal.Intent large(String prefix){var changes=new ArrayList<ItemJournal.Change>();for(int i=0;i<8;i++)changes.add(new ItemJournal.Change(new ItemJournal.Cell("demo:storage",prefix+i),new byte[0],new byte[1024*1024]));return new ItemJournal.Intent(UUID.randomUUID(),ItemJournal.Domain.BRIDGE_ONLY,changes,new byte[0]);}
 @Test void opaqueQueuedPayloadsHaveAnAggregateByteBudgetAndCanRetryAfterDrain()throws Exception{
  var store=ItemJournal.open(directory).get(5,TimeUnit.SECONDS);var release=new CountDownLatch(1);
  try{block(store,release);var first=large("a");var second=large("b");var accepted=store.prepare(first);assertTrue(store.retainedWorkBytes()>8L*1024*1024);var rejected=assertThrows(ExecutionException.class,()->store.prepare(second).get(1,TimeUnit.SECONDS));assertInstanceOf(RejectedExecutionException.class,rejected.getCause());assertTrue(store.retainedWorkBytes()<=ItemJournal.MAX_RETAINED_WORK_BYTES);release.countDown();assertEquals(ItemJournal.Outcome.PREPARED,accepted.get(10,TimeUnit.SECONDS));assertEquals(0,store.retainedWorkBytes());assertEquals(ItemJournal.Outcome.ABORTED,store.abort(first.operation()).get(10,TimeUnit.SECONDS));assertEquals(ItemJournal.Outcome.PREPARED,store.prepare(second).get(10,TimeUnit.SECONDS));assertEquals(ItemJournal.Outcome.ABORTED,store.abort(second.operation()).get(10,TimeUnit.SECONDS));assertArrayEquals(new byte[0],store.read(new ItemJournal.Cell("demo:storage","b0")).get(5,TimeUnit.SECONDS));}
  finally{release.countDown();store.close();assertTrue(store.awaitClose(10,TimeUnit.SECONDS));}
 }
 @Test void failedWriteCannotExposeAnUncommittedInMemoryItem()throws Exception{
  var store=ItemJournal.open(directory).get(5,TimeUnit.SECONDS);var cell=new ItemJournal.Cell("demo:storage","slot");UUID operation=UUID.randomUUID();Path obstacle=directory.resolve("items.ebj.tmp");Files.createDirectory(obstacle);
  try{var intent=new ItemJournal.Intent(operation,ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(cell,new byte[0],new byte[]{42})),new byte[0]);var write=assertThrows(ExecutionException.class,()->store.prepare(intent).get(5,TimeUnit.SECONDS));assertInstanceOf(java.io.IOException.class,write.getCause());var read=assertThrows(ExecutionException.class,()->store.read(cell).get(5,TimeUnit.SECONDS));assertInstanceOf(java.io.IOException.class,read.getCause());assertEquals(0,store.retainedWorkBytes());}
  finally{store.close();assertTrue(store.awaitClose(5,TimeUnit.SECONDS));}
  Files.delete(obstacle);var reopened=ItemJournal.open(directory).get(5,TimeUnit.SECONDS);try{assertArrayEquals(new byte[0],reopened.read(cell).get(5,TimeUnit.SECONDS));assertEquals(ItemJournal.Outcome.UNKNOWN_OPERATION,reopened.commit(operation).get(5,TimeUnit.SECONDS));}finally{reopened.close();assertTrue(reopened.awaitClose(5,TimeUnit.SECONDS));}
 }

 @Test void lockReleaseFailureStillClosesTheUnderlyingFileChannel()throws Exception{
  var store=ItemJournal.open(directory).get(5,TimeUnit.SECONDS);var channelField=ItemJournal.class.getDeclaredField("lockChannel");channelField.setAccessible(true);var channel=(java.nio.channels.FileChannel)channelField.get(store);var lockField=ItemJournal.class.getDeclaredField("lock");lockField.setAccessible(true);lockField.set(store,new java.nio.channels.FileLock(channel,0,Long.MAX_VALUE,false){@Override public boolean isValid(){return true;}@Override public void release()throws java.io.IOException{throw new java.io.IOException("simulated release failure");}});store.close();assertTrue(store.awaitClose(5,TimeUnit.SECONDS));assertFalse(channel.isOpen());var reopened=ItemJournal.open(directory).get(5,TimeUnit.SECONDS);reopened.close();assertTrue(reopened.awaitClose(5,TimeUnit.SECONDS));
 }

}
