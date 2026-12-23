package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;
public class WorkerReserveChecks {
 static int n;static void ok(boolean b){n++;if(!b)throw new AssertionError("check"+n);}
 public static void main(String[]args)throws Exception {
  for(int reserve:new int[]{-1,0,128,129})try{new OutboundWorkerScheduler(128,3,250000000L,Thread::new,reserve);throw new AssertionError();}catch(IllegalArgumentException expected){n++;}
  var enter=new CountDownLatch(2);var release=new CountDownLatch(1);var normal=new AtomicInteger();var critical=new AtomicInteger();var e=new OutboundWorkerScheduler(128,3,250000000L,Thread::new,8);
  Runnable block=()->{enter.countDown();try{release.await();}catch(InterruptedException x){Thread.currentThread().interrupt();}};
  try{e.execute(block);e.execute(block);ok(enter.await(2,TimeUnit.SECONDS));for(int i=0;i<120;i++)e.execute(normal::incrementAndGet);ok(e.getQueue().size()==120);
   try{e.execute(normal::incrementAndGet);throw new AssertionError();}catch(RejectedExecutionException expected){n++;}
   for(int i=0;i<8;i++)e.execute(critical::incrementAndGet,true);ok(e.getQueue().size()==128);try{e.execute(critical::incrementAndGet,true);throw new AssertionError();}catch(RejectedExecutionException expected){n++;}
   release.countDown();e.shutdown();ok(e.awaitTermination(5,TimeUnit.SECONDS));ok(normal.get()==120&&critical.get()==8);ok(e.getQueue().isEmpty());
  }finally{release.countDown();e.shutdownNow();ok(e.awaitTermination(2,TimeUnit.SECONDS));}
  var entered2=new CountDownLatch(2);var release2=new CountDownLatch(1);var e2=new OutboundWorkerScheduler(128,3,250000000L,Thread::new,8);
  Runnable b2=()->{entered2.countDown();try{release2.await();}catch(InterruptedException x){Thread.currentThread().interrupt();}};
  try{e2.execute(b2);e2.execute(b2);ok(entered2.await(2,TimeUnit.SECONDS));for(int i=0;i<120;i++)e2.execute(()->{});
   var f=new FutureTask<Void>(()->null);e2.execute(f,true);ok(f.cancel(false));e2.purge();ok(e2.getQueue().size()==120);
   for(int i=0;i<8;i++)e2.execute(()->{},true);ok(e2.shutdownNow().size()==128);ok(e2.getQueue().isEmpty());
  }finally{release2.countDown();e2.shutdownNow();ok(e2.awaitTermination(2,TimeUnit.SECONDS));}
  System.out.println("PASS "+n+" reserved8 within128; legacy0 tested separately");
 }
}
