package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;
public class BudgetChecks {
 static int checks;static void ok(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 static class Exec implements Executor{Queue<Runnable> q=new ArrayDeque<>();public void execute(Runnable r){q.add(r);}void finish()throws Exception{while(!q.isEmpty()){Thread t=new Thread(q.remove());t.start();t.join(2000);ok(!t.isAlive(),"worker done");}}}
 static class Fixture implements OrderedVisualOutbox.Port{
  Exec ex=new Exec();AtomicLong ms=new AtomicLong(),ns=new AtomicLong();Map<OrderedVisualOutbox.Key,VisualSessionCrypto> peers=new HashMap<>();List<Integer> got=new ArrayList<>();List<Integer> sizes=new ArrayList<>();int success,fail;Runnable duringSend=()->{};Runnable duringCurrent=()->{};
  OrderedVisualOutbox box=new OrderedVisualOutbox(ex,this,ms::get,32,16,32_000_000,16,1000);
  OrderedVisualOutbox.Key peer()throws Exception{var a=new VisualSessionCrypto();var b=new VisualSessionCrypto();long e=peers.size()+1;a.establish(b.publicKey(),e);b.establish(a.publicKey(),e);var k=new OrderedVisualOutbox.Key(UUID.randomUUID(),e,a);peers.put(k,b);return k;}
  public boolean current(OrderedVisualOutbox.Key k){duringCurrent.run();return peers.containsKey(k);} public void retire(OrderedVisualOutbox.Key k,String s){peers.remove(k);}
  public void send(OrderedVisualOutbox.Key k,byte[] bytes){try{var w=(Wire.VisualEncrypted)Wire.decode(bytes);got.add((int)peers.get(k).open(w.bytes())[0]);sizes.add(bytes.length);duringSend.run();}catch(Exception e){throw new RuntimeException(e);}}
  void offer(OrderedVisualOutbox.Key k,int v,int n,boolean critical){byte[] data=new byte[n];data[0]=(byte)v;ok(box.offer(k,data,new OrderedVisualOutbox.Completion(){public void dispatched(long t){success++;}public void failed(String s){fail++;}},critical),"admit");}
  void ready()throws Exception{box.startPending();ex.finish();}void pump(int f,long bytes,long nanos){box.pump(f,bytes,nanos,ns::get);}
 }
 public static void main(String[] args)throws Exception{
  Fixture f=new Fixture();var a=f.peer();var b=f.peer();for(int i=0;i<3;i++){f.offer(a,1,20000,false);f.offer(b,2,20000,true);}f.ready();
  try{f.pump(1,Wire.MAX_BYTES-1,1);throw new AssertionError();}catch(IllegalArgumentException expected){checks++;}
  for(int i=0;i<6;i++)f.pump(20,Wire.MAX_BYTES,100);ok(f.got.equals(List.of(1,2,1,2,1,2)),"byte remainder no starvation FIFO critical no overtaking");ok(f.success==6&&f.box.retainedJobs()==0,"exact commit");
  f=new Fixture();a=f.peer();for(int i=1;i<=3;i++)f.offer(a,i,100,false);f.ready();f.pump(1,100000,100);ok(f.got.equals(List.of(1)),"frame cap");int size=f.sizes.get(0);f.pump(2,Wire.MAX_BYTES,100);ok(f.got.equals(List.of(1,2,3)),"strict sequence preserved");
  f=new Fixture();a=f.peer();f.offer(a,1,Wire.MAX_BYTES-64,false);f.offer(a,2,Wire.MAX_BYTES-64,false);f.ready();f.pump(5,Wire.MAX_BYTES,100);ok(f.sizes.size()==1&&f.sizes.get(0)<=Wire.MAX_BYTES,"actual maximum encrypted frame codec bound");int max=f.sizes.get(0);System.out.println("largest outbox accepted plaintext actual outer frame="+max+" codec maximum="+Wire.MAX_BYTES);f.pump(5,2L*max,100);ok(f.success==2,"remaining ciphertext valid");
  f=new Fixture();a=f.peer();for(int i=1;i<=3;i++)f.offer(a,i,100,false);f.ready();final Fixture slow=f;f.duringSend=()->slow.ns.addAndGet(100);f.pump(10,100000,100);ok(f.success==1&&f.got.size()==1,"slow send commit first then cooperative stop");f.duringSend=()->{};f.pump(10,100000,100);ok(f.success==3,"resume without gap");
  f=new Fixture();a=f.peer();f.offer(a,1,100,false);f.ready();final Fixture expiry=f;f.duringCurrent=()->expiry.ns.addAndGet(100);f.pump(10,100000,100);ok(f.got.isEmpty(),"current callback consumes deadline");f.duringCurrent=()->{};f.ms.set(1000);f.pump(10,100000,100);ok(f.fail==1&&f.got.isEmpty(),"expiry no send");
  f=new Fixture();a=f.peer();f.offer(a,1,100,false);f.ready();final Fixture close=f;f.box.pump(5,100000,100,()->{close.box.close();return 0;});ok(f.success==0&&f.fail==1,"nano callback close abort");
  f=new Fixture();a=f.peer();f.offer(a,1,100,false);f.ready();AtomicInteger calls=new AtomicInteger();f.box.pump(5,100000,100,()->calls.getAndIncrement()==0?Long.MAX_VALUE-10:Long.MIN_VALUE+20);ok(f.success==1,"nano signed wrap elapsed31 valid");
  f=new Fixture();a=f.peer();f.offer(a,1,100,false);f.ready();calls.set(0);f.box.pump(5,100000,100,()->calls.getAndIncrement()==0?10:9);ok(f.success==0,"backwards clock failclosed");f.pump(5,100000,100);ok(f.success==1,"no seal gap after deferred");
  f=new Fixture();a=f.peer();for(int i=0;i<3;i++)f.offer(a,i+1,20000,false);f.ready();int wireSize=Wire.encode(new Wire.VisualEncrypted(1,new byte[20000+36])).length;
  f.pump(10,2L*wireSize,100);ok(f.success==2,"exact byte boundary accepts two complete frames");f.pump(10,Wire.MAX_BYTES,100);ok(f.success==3,"third deferred intact");
  f=new Fixture();a=f.peer();b=f.peer();for(int i=0;i<3;i++){f.offer(a,1,100,false);f.offer(b,2,Wire.MAX_BYTES-64,false);}f.ready();for(int i=0;i<6;i++)f.pump(50,Wire.MAX_BYTES,100);ok(f.got.equals(List.of(1,2,1,2,1,2)),"small repeated ready cannot starve large head");
  f=new Fixture();a=f.peer();b=f.peer();f.offer(a,1,20000,false);f.offer(b,2,20000,false);f.ready();final Fixture uncertain=f;f.duringSend=()->{throw new IllegalStateException("uncertain transport");};f.pump(10,Wire.MAX_BYTES,100);ok(f.got.size()==1&&f.fail==1&&f.success==0,"failed attempted bytes consumed before callback");f.duringSend=()->{};f.pump(10,Wire.MAX_BYTES,100);ok(f.success==1&&f.got.size()==2,"other peer resumes no resend failed ciphertext");
  System.out.println("PASS "+checks+" owner budget checks; simulated clocks, actual crypto; no native");
 }
}
