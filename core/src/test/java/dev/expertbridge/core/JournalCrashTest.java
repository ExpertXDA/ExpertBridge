package dev.expertbridge.core;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class JournalCrashTest {
 @TempDir Path directory;
 @Test void killProcessAtDurableBoundariesPreservesExactlyOneBridgeCopy()throws Exception{
  String java=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").contains("Windows")?"java.exe":"java").toString();String classes=Path.of(JournalCrashChild.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString()+File.pathSeparator+Path.of(ItemJournal.class.getProtectionDomain().getCodeSource().getLocation().toURI());
  var source=new ItemJournal.Cell("test:shared","source");var target=new ItemJournal.Cell("test:shared","target");byte[] item={10,20,30,0,40};
  for(int stage=0;stage<4;stage++){
   Path data=directory.resolve("stage-"+stage);var process=new ProcessBuilder(java,"-XX:-UsePerfData","-cp",classes,JournalCrashChild.class.getName(),data.toString(),Integer.toString(stage)).redirectErrorStream(true).start();
   try{var ready=CompletableFuture.supplyAsync(()->{try{return new BufferedReader(new InputStreamReader(process.getInputStream())).readLine();}catch(IOException e){throw new CompletionException(e);}});assertEquals("READY",ready.get(20,TimeUnit.SECONDS));}finally{process.destroyForcibly();assertTrue(process.waitFor(10,TimeUnit.SECONDS));}
   for(int reopen=0;reopen<2;reopen++){var store=reopenAfterProcessExit(data);assertArrayEquals(stage==2?new byte[0]:item,store.read(source).get());assertArrayEquals(stage==2?item:new byte[0],store.read(target).get());assertEquals(stage==3?1:0,store.recovery().get().size());store.close();assertTrue(store.awaitClose(5,TimeUnit.SECONDS));}
  }
 }
 private ItemJournal reopenAfterProcessExit(Path data)throws Exception{
  // Windows may signal process exit just before the kernel finishes releasing file locks.
  for(int attempt=0;attempt<80;attempt++)try{return ItemJournal.open(data).get();}catch(ExecutionException e){if(!(e.getCause() instanceof IOException)||!e.getCause().getMessage().equals("Item journal already open")||attempt==79)throw e;Thread.sleep(25);}
  throw new AssertionError("Unreachable");
 }
}
