package dev.expertbridge.core;
import dev.expertbridge.api.*;import java.util.*;import java.util.concurrent.atomic.*;
public class SourceReadyChecks {
 static int n;static void ok(boolean v){n++;if(!v)throw new AssertionError("check"+n);}
 static class Old implements ActorControl {public boolean supported(UUID p){return true;}public UUID start(UUID p,ActionId o,UUID s,Trajectory t,int l){throw new UnsupportedOperationException();}public boolean update(UUID p,UUID t,Trajectory x,int l){return false;}public boolean ready(UUID p,UUID t){return false;}public void stop(UUID p,UUID t){}public void stopOwner(ActionId o){}}
 public static void main(String[]args)throws Exception {UUID p=UUID.randomUUID();ActionId owner=new ActionId("test:owner");var ref=new ActorControl.Reference(p,1,UUID.randomUUID());ok(!new Old().sourceReady(p,owner,ref));
 for(int mode=0;mode<5;mode++){int selected=mode;boolean[] enabled={false};int[] calls={0,0,0};ServerActorControl[] box=new ServerActorControl[1];box[0]=new ServerActorControl(id->{calls[0]++;if(enabled[0]&&selected==1)box[0].disconnect(id);return !(enabled[0]&&selected==3);},(id,b)->calls[2]++,()->0,(id,o,r)->{calls[1]++;if(enabled[0]&&selected==2)box[0].disconnect(id);return !(enabled[0]&&selected==4);});var c=box[0];ok(!c.sourceReady(p,owner,ref));c.negotiate(p,7,ActorControl.VERSION);calls[0]=calls[1]=0;enabled[0]=true;ok(c.sourceReady(p,owner,ref)==(mode==0));ok(calls[2]==0);ok(calls[1]==((mode==1||mode==3)?0:1));}
 var c=new ServerActorControl(id->true,(id,b)->{throw new AssertionError("read-only publish");},()->0,(id,o,r)->true);c.negotiate(p,3,ActorControl.VERSION);ok(c.sourceReady(p,owner,ref));c.disconnect(p);ok(!c.sourceReady(p,owner,ref));AtomicReference<Throwable> thrown=new AtomicReference<>();Thread t=new Thread(()->{try{c.sourceReady(p,owner,ref);}catch(Throwable e){thrown.set(e);}});t.start();t.join();ok(thrown.get() instanceof IllegalStateException);
 System.out.println("PASS source-ready default/read-only/reentry/thread checks="+n);
 }
}
