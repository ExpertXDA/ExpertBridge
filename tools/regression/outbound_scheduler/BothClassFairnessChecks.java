package dev.expertbridge.core;
import java.util.*;import java.util.concurrent.*;
public class BothClassFairnessChecks {
 static int n;static void ok(boolean b){n++;if(!b)throw new AssertionError("check "+n);}static boolean critical(Runnable t)throws Exception{var m=t.getClass().getDeclaredMethod("critical");m.setAccessible(true);return(boolean)m.invoke(t);}
 static void sample(long aging,int sleep)throws Exception{var entered=new CountDownLatch(2);var release=new CountDownLatch(1);var p=new OutboundWorkerScheduler(128,3,aging,r->new Thread(r,"both-review"),8);Runnable gate=()->{entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}};
 try{p.execute(gate);p.execute(gate);ok(entered.await(2,TimeUnit.SECONDS));for(int i=0;i<100;i++)p.execute(()->{});for(int i=0;i<8;i++)p.execute(()->{},true);if(sleep>0)Thread.sleep(sleep);int nr=0,cr=0,nc=0,cc=0;
  for(int i=0;i<512;i++){var head=p.getQueue().peek();for(int x=0;x<5;x++)ok(head==p.getQueue().peek());ok(p.getQueue().poll()==head);boolean c=critical(head);if(c){cc++;cr++;nr=0;}else{nc++;nr++;cr=0;}ok(nr<=1&&cr<=3);p.execute(()->{},c);}
  ok(nc>0&&cc>0);System.out.println("both aging="+aging+" normal="+nc+" critical="+cc);
  p.getQueue().clear();ok(p.getQueue().peek()==null&&p.getQueue().poll()==null);p.execute(()->{});ok(!critical(p.getQueue().poll()));ok(p.getQueue().isEmpty());p.execute(()->{},true);ok(critical(p.getQueue().poll()));ok(p.getQueue().isEmpty());
  // Refill after empty/clear must retain both-class progress, not sticky starvation.
  p.execute(()->{});p.execute(()->{},true);if(sleep>0)Thread.sleep(sleep);boolean first=critical(p.getQueue().poll()),second=critical(p.getQueue().poll());ok(first!=second);p.getQueue().clear();
 }finally{release.countDown();p.shutdownNow();ok(p.awaitTermination(2,TimeUnit.SECONDS));}}
 public static void main(String[]args)throws Exception{sample(1,0);sample(250000000L,300);System.out.println("PASS "+n+" continuous BOTH refill/peek/empty/clear fairness checks");}
}
