package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;
public class PreparationLifecycleTests {
 static int n;static void ok(boolean b,String m){n++;if(!b)throw new AssertionError(m);}
 static void await(CountDownLatch l)throws Exception{if(!l.await(2,TimeUnit.SECONDS))throw new AssertionError("bounded latch timeout");}
 public static void main(String[] args)throws Exception{
 UUID viewer=UUID.randomUUID();var queue=new ArrayList<Runnable>();var p=new OutboundPreparation(queue::add,2,2,100);
 var a=p.submit(viewer,40,10,()->new byte[10],b->b.length);var b=p.submit(viewer,40,10,()->new byte[10],x->x.length);ok(a!=null&&b!=null&&p.retainedBytes()==100,"shared UI/resource byte reservations");ok(p.submit(viewer,0,1,()->new byte[1],x->x.length)==null,"global cap reject");p.cancel(a);ok(p.retainedBytes()==50,"queued cancel releases closure safely");var thread=new Thread(()->queue.forEach(Runnable::run));thread.start();thread.join();ok(p.peek(b).length==10&&p.retainedBytes()==50,"ready remains charged");p.release(b);ok(p.jobs()==0&&p.retainedBytes()==0,"dispatch release frees");p.close();ok(p.submit(viewer,0,1,()->new byte[1],x->x.length)==null,"closed rejection");
 var inline=new OutboundPreparation(Runnable::run,1,1,100);var calls=new AtomicInteger();var bad=inline.submit(viewer,1,1,()->{calls.incrementAndGet();return new byte[1];},x->x.length);ok(calls.get()==0&&inline.state(bad)==OutboundPreparation.State.FAILED,"owner execution never performs codec");try{inline.peek(bad);throw new AssertionError("failure hidden");}catch(IllegalStateException expected){n++;}inline.cancel(bad);ok(inline.retainedBytes()==0,"failed job releases");
 var reject=new OutboundPreparation(r->{throw new IllegalArgumentException("executor rejected");},1,1,100);ok(reject.submit(viewer,1,1,()->new byte[1],x->x.length)==null&&reject.retainedBytes()==0,"non-RejectedExecution RuntimeException safe");
 var entered=new CountDownLatch(1);var finish=new CountDownLatch(1);var done=new CountDownLatch(1);AtomicReference<Thread> worker=new AtomicReference<>();
 var unusual=new OutboundPreparation(r->{Thread t=new Thread(()->{try{r.run();}finally{done.countDown();}});worker.set(t);t.start();try{await(entered);}catch(Exception e){throw new RuntimeException(e);}throw new IllegalStateException("executor throws after actual start");},1,1,100);
 var refused=unusual.submit(viewer,40,10,()->{entered.countDown();await(finish);return new byte[10];},x->x.length);ok(refused==null&&unusual.jobs()==1&&unusual.retainedBytes()==50,"started cancellation retains running input budget");finish.countDown();await(done);worker.get().join();unusual.reap();ok(unusual.jobs()==0&&unusual.retainedBytes()==0,"release only after running worker exit");unusual.close();
 var work=new ArrayList<Runnable>();var oversize=new OutboundPreparation(work::add,1,1,100);var t=oversize.submit(viewer,1,1,()->new byte[2],x->x.length);Thread tt=new Thread(()->work.forEach(Runnable::run));tt.start();tt.join();ok(oversize.state(t)==OutboundPreparation.State.FAILED,"oversize output rejected");oversize.cancel(t);ok(oversize.retainedBytes()==0,"oversize released");

 var sharedQueue=new ArrayList<Runnable>();var shared=new OutboundPreparation(sharedQueue::add,4,4,140);byte[] archive=new byte[100];
 var s1=shared.submitSharedBytes(viewer,archive,10,x->new byte[10],x->x.length);var s2=shared.submitSharedBytes(UUID.randomUUID(),archive,10,x->new byte[10],x->x.length);
 ok(s1!=null&&s2!=null&&shared.retainedBytes()==120,"same backing identity charged once across peers");
 ok(shared.submitSharedBytes(UUID.randomUUID(),archive.clone(),10,x->new byte[10],x->x.length)==null,"equal bytes distinct backing not merged");
 shared.cancel(s1);ok(shared.retainedBytes()==110,"remaining reference retains full archive charge");Thread sw=new Thread(()->sharedQueue.forEach(Runnable::run));sw.start();sw.join();ok(shared.peek(s2).length==10&&shared.retainedBytes()==110,"READY archive accounting held until release");shared.release(s2);ok(shared.retainedBytes()==0,"last shared release zero");
 for(boolean fail:List.of(false,true)){
  var gate=new CountDownLatch(1);var end=new CountDownLatch(1);var workerRef=new AtomicReference<Thread>();
  var shutdown=new OutboundPreparation(r->{Thread w=new Thread(r);workerRef.set(w);w.start();},1,1,200);
  var pending=shutdown.submitSharedBytes(viewer,archive,100,x->{gate.countDown();try{await(end);}catch(Exception e){throw new RuntimeException(e);}if(fail)throw new IllegalStateException("codec failed after close");return x.clone();},x->x.length);
  await(gate);shutdown.close();ok(shutdown.jobs()==1&&shutdown.retainedBytes()==200,"running close retains budget until actual exit");end.countDown();workerRef.get().join(2000);ok(!workerRef.get().isAlive(),"worker bounded exit");
  ok(pending.prepare==null&&pending.outputBytes==null&&pending.output==null&&pending.failure==null,"without owner reap finished cancelled task retains no closures/output/Throwable");
  var backingField=pending.getClass().getDeclaredField("backing");backingField.setAccessible(true);Object metadata=backingField.get(pending);boolean strong=false;for(var field:metadata.getClass().getDeclaredFields())if(field.getType()==byte[].class)strong=true;ok(!strong,"shared metadata contains no strong byte array field");
  ok(shutdown.jobs()==1&&shutdown.retainedBytes()==200,"no worker owner-map mutation");shutdown.reap();ok(shutdown.jobs()==0&&shutdown.retainedBytes()==0,"explicit shutdown owner reap releases accounting");
 }
 System.out.println("PASS "+n+" actual shared preparation lifecycle checks incl executor-throws-after-start and owner dispatch fence");
 }
}
