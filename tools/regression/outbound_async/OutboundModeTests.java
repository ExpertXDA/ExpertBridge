package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.atomic.*;import dev.expertbridge.api.*;
public class OutboundModeTests {
 static int n;static void ok(boolean b,String s){n++;if(!b)throw new AssertionError(s);}static BridgeServer make(boolean async){return new BridgeServer("test","backend","1.0.0",128,40,5000,new BridgeServer.Transport(){public void send(UUID p,byte[]b){throw new AssertionError("no send");}public void warn(UUID p,ClientState s){}},()->1000L,e->{throw e;},async);}
 public static void main(String[]args)throws Exception{
  var legacy=make(false);ok(legacy.outboundRuntimeMode()==BridgeServer.OutboundRuntimeMode.LEGACY,"actual legacy constructor");
  try{legacy.configureProtectedOutbox();throw new AssertionError("missing pool accepted");}catch(IllegalStateException expected){ok(expected.getMessage().equals("Async preparation pool required"),"invalid combination explicit");}
  ok(legacy.outboundRuntimeMode()==BridgeServer.OutboundRuntimeMode.LEGACY,"failed configure never claims async");
  AtomicInteger submitted=new AtomicInteger();
  try{legacy.configureProtectedOutbox(task->submitted.incrementAndGet());throw new AssertionError("external executor bypass accepted");}catch(IllegalStateException expected){ok(expected.getMessage().equals("Async preparation pool required"),"explicit overload rejects missing prep");}
  ok(legacy.outboundRuntimeMode()==BridgeServer.OutboundRuntimeMode.LEGACY&&submitted.get()==0,"external executor never used and mode unchanged");
  var outbox=BridgeServer.class.getDeclaredField("protectedOutbox");outbox.setAccessible(true);var dispatch=BridgeServer.class.getDeclaredField("completionDispatch");dispatch.setAccessible(true);
  ok(outbox.get(legacy)==null&&dispatch.get(legacy)==null,"no partial outbox or producer dispatch mutation");
  legacy.closeOutboundPreparation();
  var async=make(true);ok(async.outboundRuntimeMode()==BridgeServer.OutboundRuntimeMode.ASYNC_PREPARATION_ONLY,"actual prep constructor");async.configureProtectedOutbox();ok(async.outboundRuntimeMode()==BridgeServer.OutboundRuntimeMode.ASYNC_PREPARATION_AND_PROTECTED_DISPATCH,"actual configured outbox");
  try{async.configureProtectedOutbox();throw new AssertionError("duplicate accepted");}catch(IllegalStateException expected){n++;}ok(async.outboundRuntimeMode()==BridgeServer.OutboundRuntimeMode.ASYNC_PREPARATION_AND_PROTECTED_DISPATCH,"duplicate failure preserves mode");
  AtomicReference<Throwable> error=new AtomicReference<>();Thread t=new Thread(()->{try{async.outboundRuntimeMode();}catch(Throwable e){error.set(e);}});t.start();t.join();ok(error.get() instanceof IllegalStateException,"query owner only");async.closeOutboundPreparation();
  System.out.println("PASS "+n+" actual constructor/configuration mode checks; Paper log call source reviewed, not native startup");
 }
}
