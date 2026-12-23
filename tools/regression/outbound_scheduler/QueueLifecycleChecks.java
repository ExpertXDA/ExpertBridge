package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;
public class QueueLifecycleChecks {
 static int checks;static void ok(boolean b){checks++;if(!b)throw new AssertionError("check "+checks);}
 public static void main(String[] args)throws Exception {
  var entered=new CountDownLatch(2);var release=new CountDownLatch(1);
  var ex=new OutboundWorkerScheduler(8,3,250000000L,r->new Thread(r,"lifecycle"));
  Runnable block=()->{entered.countDown();try{release.await();}catch(InterruptedException ignored){}};
  try {
   ex.execute(block);ex.execute(block);ok(entered.await(2,TimeUnit.SECONDS));
   Runnable plain=()->{};ex.execute(plain);ok(ex.remove(plain));ok(ex.getQueue().isEmpty());
   ex.execute(plain,true);Runnable wrapped=ex.getQueue().peek();ok(wrapped!=plain);ok(ex.remove(wrapped));ok(ex.getQueue().isEmpty());
   Future<?> f=ex.submit(()->{});ok(f.cancel(false));ex.purge();ok(ex.getQueue().isEmpty());
   FutureTask<Void> critical=new FutureTask<>(()->null);ex.execute(critical,true);critical.cancel(false);ex.purge();ok(ex.getQueue().isEmpty());
   Future<?> retained=ex.submit(()->{});ex.execute(plain,true);var pending=ex.shutdownNow();ok(pending.size()==2);ok(pending.contains(retained));ok(pending.contains(plain));
   ok(pending.stream().noneMatch(r->r.getClass().getSimpleName().equals("Task")));
  } finally {release.countDown();ex.shutdownNow();ok(ex.awaitTermination(2,TimeUnit.SECONDS));}
  // Race execute's post-offer shutdown check against shutdownNow: no task lost/duplicated,
  // queued wrappers must remain removable by executor's own internal command reference.
  for(int round=0;round<200;round++) {
   var e=new OutboundWorkerScheduler(8,3,250000000L,r->new Thread(r,"race"));
   var start=new CountDownLatch(1);var ran=new AtomicInteger();var rejected=new AtomicBoolean();
   Runnable work=ran::incrementAndGet;
   Thread submit=new Thread(()->{try{start.await();e.execute(work);}catch(RejectedExecutionException x){rejected.set(true);}catch(InterruptedException x){throw new RuntimeException(x);}});
   submit.start();start.countDown();List<Runnable> stopped=e.shutdownNow();submit.join(2000);ok(!submit.isAlive());ok(e.awaitTermination(2,TimeUnit.SECONDS));
   ok(stopped.stream().allMatch(r->r==work));ok(ran.get()+stopped.size()+(rejected.get()?1:0)==1);ok(e.getQueue().isEmpty());
  }
  System.out.println("PASS "+checks);
 }
}
