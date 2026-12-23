package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.*;
public class AgingFairnessChecks{
 static boolean critical(Runnable task)throws Exception{var method=task.getClass().getDeclaredMethod("critical");method.setAccessible(true);return (boolean)method.invoke(task);}
 static void sample(long aging,int warmMillis,int selections)throws Exception{
  var entered=new CountDownLatch(2);var release=new CountDownLatch(1);var pool=new OutboundWorkerScheduler(128,3,aging,r->new Thread(r,"aging-review"),8);Runnable gate=()->{entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}};int normals=0,preferred=0;
  try{pool.execute(gate);pool.execute(gate);if(!entered.await(2,TimeUnit.SECONDS))throw new AssertionError("workers");for(int i=0;i<119;i++)pool.execute(()->{});if(warmMillis>0)Thread.sleep(warmMillis);pool.execute(()->{},true);
   for(int i=0;i<selections;i++){Runnable selected=pool.getQueue().poll();if(selected==null)throw new AssertionError();if(critical(selected))preferred++;else normals++;pool.execute(()->{});}
   int pendingPreferred=0;for(Runnable task:pool.getQueue())if(critical(task))pendingPreferred++;
   System.out.println("aging_ns="+aging+" selections="+selections+" normal="+normals+" critical="+preferred+" pendingCritical="+pendingPreferred);
   if(preferred!=1||pendingPreferred!=0)throw new AssertionError("admitted critical still excluded");
  }finally{release.countDown();pool.shutdownNow();if(!pool.awaitTermination(2,TimeUnit.SECONDS))throw new AssertionError("workers retained");}
 }
 public static void main(String[]args)throws Exception{sample(1,0,512);sample(TimeUnit.MILLISECONDS.toNanos(250),300,100);System.out.println("PASS baseline selector starvation inverted with immutable actual scheduler Task metadata; no task execution/native latency claim");}
}
