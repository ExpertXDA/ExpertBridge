package dev.expertbridge.core;
import dev.expertbridge.api.*;import java.util.*;import java.util.concurrent.*;import java.lang.reflect.*;
public class RuntimePreparationTests {
 static int n;static void ok(boolean v,String m){n++;if(!v)throw new AssertionError(m);}static Object field(Object o,String name)throws Exception{var f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
 static BridgeServer create(){return new BridgeServer("test","backend","1.0.0",128,40,5000,new BridgeServer.Transport(){public void send(UUID p,byte[]b){throw new AssertionError("unexpected transport");}public void warn(UUID p,ClientState s){}},()->1000L,e->{throw e;},true);}
 public static void main(String[]args)throws Exception{
 var server=create();
 var prep=(OutboundPreparation)field(server,"outboundPreparation");var pool=(ThreadPoolExecutor)field(server,"outboundWorkers");Object ui=field(server,"uiService"),visual=field(server,"visualService");ok(field(field(ui,"outbound"),"preparation")==prep,"actual ServerUis shared pool");ok(field(field(visual,"resourcePreparation"),"preparation")==prep,"actual ServerVisuals same shared pool");ok(pool.getMaximumPoolSize()==2&&pool.getQueue().remainingCapacity()==128,"bounded actual runtime executor");
 var entered=new CountDownLatch(1);long owner=Thread.currentThread().threadId();var ticket=prep.submit(UUID.randomUUID(),100,100,()->{if(Thread.currentThread().threadId()==owner)throw new AssertionError("owner codec");entered.countDown();try{Thread.sleep(10000);}catch(InterruptedException expected){}return new byte[100];},x->x.length);ok(entered.await(2,TimeUnit.SECONDS),"real worker entered");server.closeOutboundPreparation();ok(pool.isTerminated(),"disable joins workers");ok(prep.jobs()==0&&prep.retainedBytes()==0,"disable reaps accounting");ok(ticket.output==null&&ticket.failure==null&&ticket.prepare==null,"no finished cancelled retention");server.closeOutboundPreparation();ok(pool.isTerminated(),"idempotent disable");
 var legacy=new BridgeServer("test","backend","1.0.0",128,40,5000,new BridgeServer.Transport(){public void send(UUID p,byte[]b){}public void warn(UUID p,ClientState s){}},()->1000L,e->{throw e;});ok(field(legacy,"outboundWorkers")==null,"legacy constructor no workers");legacy.closeOutboundPreparation();

 for(boolean interrupt:List.of(false,true)){
  var stalled=create();var sp=(OutboundPreparation)field(stalled,"outboundPreparation");var workers=(ThreadPoolExecutor)field(stalled,"outboundWorkers");var started=new CountDownLatch(1);var release=new CountDownLatch(1);
  var pending=sp.submit(UUID.randomUUID(),100,100,()->{started.countDown();boolean done=false;while(!done)try{release.await();done=true;}catch(InterruptedException ignored){}return new byte[100];},x->x.length);
  ok(started.await(2,TimeUnit.SECONDS),"blocked fixture worker entered");long before=System.nanoTime();if(interrupt)Thread.currentThread().interrupt();
  try{stalled.closeOutboundPreparation();throw new AssertionError("expected shutdown failure");}catch(IllegalStateException expected){ok(expected.getMessage().contains(interrupt?"Interrupted":"did not terminate"),"honest shutdown failure");}finally{boolean flag=Thread.interrupted();if(interrupt)ok(flag,"caller interrupt preserved");release.countDown();}
  ok((System.nanoTime()-before)/1_000_000<3000,"disable wait bounded");ok(workers.awaitTermination(2,TimeUnit.SECONDS),"fixture eventually exits, not falsely claimed before");stalled.closeOutboundPreparation();ok(sp.jobs()==0&&pending.output==null,"late worker output discarded and reaped");ok(sp.submit(UUID.randomUUID(),0,1,()->new byte[1],x->x.length)==null,"admission closed after failed shutdown");
 }
 System.out.println("PASS "+n+" actual BridgeServer shared worker lifecycle checks; no Bukkit runtime/socket");
 }
}