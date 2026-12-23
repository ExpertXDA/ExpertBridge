package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.atomic.*;
public class BudgetReentryRegression {
 static int n;static void ok(boolean b,String s){n++;if(!b)throw new AssertionError(s);}
 static OrderedVisualOutbox box(CryptoLaneTests.Manual e,CryptoLaneTests.Port p,java.util.function.LongSupplier clock,int cap){return new OrderedVisualOutbox(e,p,clock,cap,cap,10000000,Math.min(cap,2),100);}
 public static void main(String[] args)throws Exception{
  // Exact independent repro1 inverted: port.current closes before returning true.
  var ex=new CryptoLaneTests.Manual();var pair=new CryptoLaneTests.Pair(101);OrderedVisualOutbox[] out={null};boolean[] arm={true};
  var port=new CryptoLaneTests.Port(){public boolean current(OrderedVisualOutbox.Key k){if(arm[0]&&out[0]!=null){arm[0]=false;out[0].close();}return super.current(k);}};port.current.put(pair.key,pair.b);out[0]=box(ex,port,()->0L,4);
  ok(!out[0].offer(pair.key,new byte[]{1},new CryptoLaneTests.Done())&&out[0].retainedJobs()==0,"current-close rejects admission");out[0].close();
  // Exact independent repro2 inverted: first dispatch clock (bounded path has no full pre-scan) invalidates READY payload.
  var e=new CryptoLaneTests.Manual();var p=new CryptoLaneTests.Pair(102);OrderedVisualOutbox[] b={null};AtomicInteger clock=new AtomicInteger();boolean[] dispatchArm={false};boolean[] nullSend={false};
  var target=new CryptoLaneTests.Port(){public void send(OrderedVisualOutbox.Key k,byte[] bytes){if(bytes==null)nullSend[0]=true;super.send(k,bytes);}};target.current.put(p.key,p.b);b[0]=box(e,target,()->{if(dispatchArm[0]&&clock.incrementAndGet()==1)b[0].invalidate(p.key,"clock reentry");return 0L;},4);
  var done=new CryptoLaneTests.Done();b[0].offer(p.key,new byte[]{2},done);b[0].pump(1,64L*Wire.MAX_BYTES,1_000_000_000L);e.run();dispatchArm[0]=true;b[0].pump(1,64L*Wire.MAX_BYTES,1_000_000_000L);
  ok(target.sent==0&&!nullSend[0]&&done.failure==1&&done.success==0&&b[0].retainedJobs()==0,"clock invalidate cannot send null/stale");b[0].close();
  // Exact independent repro3 inverted: clock nested offer at maxJobs1 cannot overwrite lane.
  var ex3=new CryptoLaneTests.Manual();var p3=new CryptoLaneTests.Pair(103);var port3=new CryptoLaneTests.Port();port3.current.put(p3.key,p3.b);OrderedVisualOutbox[] o3={null};boolean[] recurse={true};var inner=new CryptoLaneTests.Done();
  o3[0]=box(ex3,port3,()->{if(recurse[0]){recurse[0]=false;ok(o3[0].offer(p3.key,new byte[]{2},inner),"nested admission accepted");}return 0L;},1);
  ok(!o3[0].offer(p3.key,new byte[]{1},new CryptoLaneTests.Done())&&o3[0].retainedJobs()==1,"outer rejected after nested clock admission");o3[0].close();ok(o3[0].retainedJobs()==0&&inner.failure==1,"no orphan after close");
  // Current nested admission also cannot exceed capacity.
  var ex4=new CryptoLaneTests.Manual();var p4=new CryptoLaneTests.Pair(104);OrderedVisualOutbox[] o4={null};boolean[] recurse4={false};var inner4=new CryptoLaneTests.Done();
  var port4=new CryptoLaneTests.Port(){public boolean current(OrderedVisualOutbox.Key k){if(recurse4[0]){recurse4[0]=false;ok(o4[0].offer(k,new byte[]{4},inner4),"nested current admitted");}return super.current(k);}};port4.current.put(p4.key,p4.b);o4[0]=box(ex4,port4,()->0L,1);recurse4[0]=true;
  ok(!o4[0].offer(p4.key,new byte[]{5},new CryptoLaneTests.Done())&&o4[0].retainedJobs()==1,"outer current reentry rejected");o4[0].close();ok(inner4.failure==1&&o4[0].retainedJobs()==0,"current nested settled");
  // Reap's current callback mutates map; no live iterator and no recursive reap.
  var ex5=new CryptoLaneTests.Manual();var p5=new CryptoLaneTests.Pair(105);var other=new CryptoLaneTests.Pair(106);OrderedVisualOutbox[] o5={null};boolean[] add={false};var nested5=new CryptoLaneTests.Done();
  var port5=new CryptoLaneTests.Port(){public void retire(OrderedVisualOutbox.Key k,String why){throw new IllegalStateException("keep tombstone");}public boolean current(OrderedVisualOutbox.Key k){if(add[0]&&k.equals(p5.key)){add[0]=false;ok(o5[0].offer(other.key,new byte[]{9},nested5),"reap nested offer");}return super.current(k);}};port5.current.put(p5.key,p5.b);port5.current.put(other.key,other.b);o5[0]=box(ex5,port5,()->0L,4);o5[0].offer(p5.key,new byte[]{1},new CryptoLaneTests.Done());add[0]=true;o5[0].invalidate(p5.key,"test");ok(o5[0].retainedJobs()==1,"reap mutation retains nested job");o5[0].close();ok(nested5.failure==1&&o5[0].retainedJobs()==0,"reap nested closed");
  // Retirement itself reenters close while ready batch exists: all completions settle once.
  var ex6=new CryptoLaneTests.Manual();var p6=new CryptoLaneTests.Pair(107);OrderedVisualOutbox[] o6={null};var port6=new CryptoLaneTests.Port(){public void retire(OrderedVisualOutbox.Key k,String why){super.retire(k,why);o6[0].close();}};port6.current.put(p6.key,p6.b);o6[0]=box(ex6,port6,()->0L,4);var d6=new CryptoLaneTests.Done();o6[0].offer(p6.key,new byte[]{1},d6);o6[0].offer(p6.key,new byte[]{2},d6);o6[0].pump(2,64L*Wire.MAX_BYTES,1_000_000_000L);ex6.run();o6[0].invalidate(p6.key,"reentrant close");ok(d6.failure==2&&d6.success==0&&o6[0].retainedJobs()==0,"retirement settle fence");
  // Success callback closes box: dispatched frame commits once, later sealed frame fails once.
  var ex7=new CryptoLaneTests.Manual();var p7=new CryptoLaneTests.Pair(108);var port7=new CryptoLaneTests.Port();port7.current.put(p7.key,p7.b);OrderedVisualOutbox[] o7={box(ex7,port7,()->0L,4)};AtomicInteger success=new AtomicInteger(),failure=new AtomicInteger();var d7=new OrderedVisualOutbox.Completion(){public void dispatched(long t){success.incrementAndGet();o7[0].close();}public void failed(String s){failure.incrementAndGet();}};o7[0].offer(p7.key,new byte[]{1},d7);o7[0].offer(p7.key,new byte[]{2},d7);o7[0].pump(2,64L*Wire.MAX_BYTES,1_000_000_000L);ex7.run();o7[0].pump(2,64L*Wire.MAX_BYTES,1_000_000_000L);ok(success.get()==1&&failure.get()==1&&port7.sent==1&&o7[0].retainedJobs()==0,"success-close no duplicate or orphan");
  // Clock can change external session state without outbox mutation; final current observation rejects admission.
  var ex8=new CryptoLaneTests.Manual();var p8=new CryptoLaneTests.Pair(109);var port8=new CryptoLaneTests.Port();port8.current.put(p8.key,p8.b);var o8=box(ex8,port8,()->{port8.current.remove(p8.key);return 0L;},2);ok(!o8.offer(p8.key,new byte[]{1},new CryptoLaneTests.Done())&&o8.retainedJobs()==0,"external session change during admission clock");
  // Each failed transport still consumes the owner dispatch-attempt budget.
  var ex9=new CryptoLaneTests.Manual();var port9=new CryptoLaneTests.Port();var o9=box(ex9,port9,()->0L,4);var d9=new CryptoLaneTests.Done();for(int i=0;i<3;i++){var q=new CryptoLaneTests.Pair(110+i);port9.current.put(q.key,q.b);o9.offer(q.key,new byte[]{1},d9);}o9.pump(3,64L*Wire.MAX_BYTES,1_000_000_000L);ex9.run();port9.throwSend=true;o9.pump(1,64L*Wire.MAX_BYTES,1_000_000_000L);ok(port9.sent==1&&d9.failure==1,"uncertain send attempts bounded");o9.close();ok(d9.failure==3&&o9.retainedJobs()==0,"remaining lanes settled once");
  System.out.println("PASS "+n+" reentry regression assertions incl exact3 independent reproducers inverted");
 }
}
