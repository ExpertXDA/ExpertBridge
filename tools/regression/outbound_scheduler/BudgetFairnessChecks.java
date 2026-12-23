package dev.expertbridge.core;
import java.util.*;
public class BudgetFairnessChecks {
 static int n;static void ok(boolean b,String s){n++;if(!b)throw new AssertionError(s);}
 static BudgetChecks.Fixture many(){var f=new BudgetChecks.Fixture();f.box=new OrderedVisualOutbox(f.ex,f,f.ms::get,600,2,256_000_000,2,1000);return f;}
 public static void main(String[] ignored)throws Exception{
  var f=many();for(int i=0;i<300;i++)f.offer(f.peer(),1,100,false);f.ready();final var all=f;f.duringCurrent=()->all.ns.incrementAndGet();for(int i=0;i<301&&f.success<300;i++)f.pump(64,32700,5);ok(f.success==300&&f.box.retainedJobs()==0,"300 ready peers eventual service");
  f=many();for(int i=0;i<200;i++)f.offer(f.peer(),1,100,false);f.box.startPending();var last=f.ex.q.remove(); // complete exactly one while other 199 remain queued worker tasks
  Thread t=new Thread(last);t.start();t.join(2000);ok(!t.isAlive(),"single worker complete");final var mixed=f;f.duringCurrent=()->mixed.ns.incrementAndGet();for(int i=0;i<100&&f.success<1;i++)f.pump(64,32700,5);ok(f.success==1,"pending work cannot block ready");
  f.ms.set(1000);for(int i=0;i<300&&f.fail<199;i++)f.pump(64,32700,5);ok(f.fail==199,"unready expired lanes eventually retired");f.ex.finish();for(int i=0;i<300&&f.box.retainedJobs()>0;i++)f.pump(64,32700,5);ok(f.box.retainedJobs()==0,"retired finished workers reclaimed incrementally");
  f=many();for(int i=0;i<120;i++)f.offer(f.peer(),1,100,false);f.box.startPending();f.box.close();ok(f.box.retainedJobs()==0,"unstarted cancelled jobs revoked and reclaimed");f.ex.finish();f.box.pump(1);ok(f.box.retainedJobs()==0,"legacy close reap retained budget");
  f=many();var k=f.peer();f.offer(k,1,100,false);f.box.startPending();var field=VisualSessionCrypto.class.getDeclaredField("sendLock");field.setAccessible(true);Object lock=field.get(k.crypto());Thread worker=new Thread(f.ex.q.remove());
  synchronized(lock){worker.start();long until=System.nanoTime()+2_000_000_000L;while(worker.getState()!=Thread.State.BLOCKED&&System.nanoTime()<until)Thread.yield();ok(worker.getState()==Thread.State.BLOCKED,"actual running worker waits on crypto lock");f.box.close();ok(f.box.retainedJobs()==1,"running cancelled job remains charged");}
  worker.join(2000);ok(!worker.isAlive(),"cancelled worker exited");f.pump(1,32700,5);ok(f.box.retainedJobs()==0&&f.success==0,"closed bounded pump reclaims completed cancellation without send");
  f=many();var stale=f.peer();f.offer(stale,1,100,false);f.ready();final var ext=f;var reads=new java.util.concurrent.atomic.AtomicInteger();f.box.pump(5,32700,100,()->{if(reads.incrementAndGet()==4)ext.peers.remove(stale);return 0;});ok(f.success==0&&f.got.isEmpty()&&f.fail==1,"final nanos external identity change cannot dispatch stale");
  System.out.println("PASS "+n+" many-peer lifecycle assertions plus "+BudgetChecks.checks+" actual admission/worker checks");
 }
}
