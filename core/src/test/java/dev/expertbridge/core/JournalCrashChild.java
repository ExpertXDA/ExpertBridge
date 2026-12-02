package dev.expertbridge.core;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
/** Separate process used only by crash tests. READY is printed after the requested durable checkpoint. */
public final class JournalCrashChild {
 public static void main(String[] args)throws Exception{
  var store=ItemJournal.open(Path.of(args[0])).get();int stage=Integer.parseInt(args[1]);var source=new ItemJournal.Cell("test:shared","source");var target=new ItemJournal.Cell("test:shared","target");byte[] item={10,20,30,0,40};
  UUID seed=UUID.randomUUID();store.prepare(new ItemJournal.Intent(seed,ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(source,new byte[0],item)),new byte[0])).get();store.commit(seed).get();
  UUID move=UUID.fromString("00000000-0000-0000-0000-000000000042");if(stage>=1)store.prepare(new ItemJournal.Intent(move,stage==3?ItemJournal.Domain.VANILLA:ItemJournal.Domain.BRIDGE_ONLY,List.of(new ItemJournal.Change(source,item,new byte[0]),new ItemJournal.Change(target,new byte[0],item)),new byte[]{7})).get();if(stage==2)store.commit(move).get();
  System.out.println("READY");System.out.flush();new CountDownLatch(1).await();
 }
}
