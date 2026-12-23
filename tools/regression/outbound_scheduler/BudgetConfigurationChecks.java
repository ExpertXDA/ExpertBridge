package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.atomic.*;
public class BudgetConfigurationChecks {
 static int n;static void ok(boolean b){n++;if(!b)throw new AssertionError("check"+n);}
 static Object field(Object o,String name)throws Exception{var f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
 public static void main(String[]args)throws Exception{
  var b=new BridgeServer("n","b","1",128,40,5000,new BridgeServer.Transport(){public void send(UUID id,byte[]v){}public void warn(UUID id,dev.expertbridge.api.ClientState s){}},()->1000L,e->{throw e;},true);
  try{ok((int)field(b,"protectedDispatchFrames")==64);ok((long)field(b,"protectedDispatchNanos")==0);
   long[][] bad={{0,1048576,2000000},{257,1048576,2000000},{64,Wire.MAX_BYTES-1,2000000},{64,67108865,2000000},{64,1048576,0},{64,1048576,1000000001}};
   for(long[]v:bad){try{b.configureProtectedDispatchBudget((int)v[0],v[1],v[2]);throw new AssertionError();}catch(IllegalArgumentException expected){n++;}}
   var error=new AtomicReference<Throwable>();var t=new Thread(()->{try{b.configureProtectedDispatchBudget(64,1048576,2000000);}catch(Throwable e){error.set(e);}});t.start();t.join();ok(error.get() instanceof IllegalStateException);
   b.configureProtectedDispatchBudget(64,1048576,2000000);ok((long)field(b,"protectedDispatchBytes")==1048576);ok((long)field(b,"protectedDispatchNanos")==2000000);
   b.configureProtectedOutbox();b.tick();UUID id=UUID.randomUUID();b.connect(id);try{b.configureProtectedDispatchBudget(1,1048576,2000000);throw new AssertionError();}catch(IllegalStateException expected){n++;}b.disconnectAll();
  }finally{b.closeOutboundPreparation();}System.out.println("PASS "+n);
 }
}
