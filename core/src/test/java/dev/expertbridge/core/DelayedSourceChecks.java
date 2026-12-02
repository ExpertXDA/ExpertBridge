package dev.expertbridge.core;
import dev.expertbridge.api.*;import dev.expertbridge.api.Animations.*;import dev.expertbridge.core.AnimationWire.*;import java.util.*;import java.util.function.*;import java.util.concurrent.atomic.AtomicLong;
public class DelayedSourceChecks {
 static int n;static void ok(boolean v,String m){n++;if(!v)throw new AssertionError(m);}
 record Job(UUID viewer,byte[] bytes,LongConsumer success,Consumer<String> failure){}
 static class Dispatch implements ProtectedDispatch {final List<Job> jobs=new ArrayList<>();final List<String> retirements=new ArrayList<>();public Retirement captureRetirement(UUID viewer,long epoch){return reason->retirements.add(viewer+":"+epoch+":"+reason);}public boolean submit(UUID v,byte[] b,LongConsumer s,Consumer<String> f){jobs.add(new Job(v,b.clone(),s,f));return true;}}
 static final ActionId OWNER=new ActionId("demo:waiting"),CLIP=new ActionId("demo:clip");
 static class F implements AutoCloseable {
 final UUID actor=UUID.randomUUID();final AtomicLong now=new AtomicLong(1000);final Map<UUID,Binding> viewers=new HashMap<>();final Dispatch dispatch=new Dispatch();final List<byte[]> controlsSent=new ArrayList<>();
 final ServerAnimations service=new ServerAnimations(now::get,(id,b)->{throw new AssertionError("sync bypass");},id->new ServerAnimations.Tracked(Kind.PLAYER,new TargetProvider(){public boolean alive(){return true;}public Map<UUID,Binding> viewers(){return viewers;}}),"demo"::equals,e->{throw new AssertionError(e);});
 final Owner owner=service.owner("demo");final Target target=owner.track(actor);final ServerActorControl controls=new ServerActorControl(id->true,(id,b)->controlsSent.add(b),now::get,service::ownsControl);
 F(){viewers.put(actor,new Binding("minecraft:overworld",1,actor));owner.registerClip(new Clip(CLIP,Animations.HUMANOID,1000,List.of(new Track("head",Interpolation.STEP,List.of(new Key(0,Transform.rotate(Quaternion.IDENTITY)))))));service.configureProtectedDispatch(dispatch);service.negotiate(actor,11,Animations.SCHEMA);controls.negotiate(actor,11,ActorControl.VERSION);}
 void tick(){now.addAndGet(50);service.tick();}
 Scene scene(){return owner.playScene(List.of(new Role("role0",target,new Layer("waiting",150,Blend.REPLACE_REST,1,Map.of(),0,0),CLIP,new Playback(Loop.HOLD,1,1,0,false,Clock.SERVER_TICKS))),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(actor),Set.of(actor));}
 ActorControl.Reference ref(Scene s){return new ActorControl.Reference(target.id(),target.generation(),s.roles().get("role0").id());}
 ActorControl.Trajectory trajectory(Scene s){return new ActorControl.Trajectory(ref(s),new ActorControl.Origin("minecraft:overworld",0,64,0,0),ActorControl.RootMode.PROFILE_ROOT);}
 Job pending(Scene s){tick();String hash=null;for(Job j:List.copyOf(dispatch.jobs)){var data=(Wire.AnimationData)Wire.decode(j.bytes());var msg=AnimationWire.decode(data.bytes());if(msg instanceof Chunk c)hash=c.hash();j.success.accept(now.get());}ok(hash!=null,"actual encoded asset chunk");dispatch.jobs.clear();service.assetReady(actor,hash);tick();ok(s.state()==SceneState.RUNNING,"RUNNING before dispatch callback");ok(dispatch.jobs.size()==1,"one pending initial scene dispatch");return dispatch.jobs.getFirst();}
 public void close(){owner.close();service.shutdown();}
 }
 public static void main(String[]args)throws Exception {boolean repaired=args.length>0;
 try(F f=new F()){Scene s=f.scene();s.roles().get("role0").pause();Job j=f.pending(s);ok(!f.service.ownsControl(f.actor,OWNER,f.ref(s)),"RUNNING not delivered");int sent=f.controlsSent.size();try{f.controls.prepare(f.actor,OWNER,s.id(),f.trajectory(s),1,10000);throw new AssertionError("early prepare accepted");}catch(IllegalStateException expected){ok(expected.getMessage().contains("owner"),"strict actual rejection");}ok(f.controlsSent.size()==sent,"no control publish before delivery");if(repaired)ok(!ready(f,s),"snapshot false while pending");j.success.accept(f.now.get()+100);ok(f.service.ownsControl(f.actor,OWNER,f.ref(s)),"actual callback commits ownership");if(repaired)ok(ready(f,s),"snapshot true after dispatch");UUID t=f.controls.prepare(f.actor,OWNER,s.id(),f.trajectory(s),1,10000);ok(t!=null&&!f.controls.preparationReady(f.actor,t),"preparation still requires real ACK");s.close();if(repaired)ok(!ready(f,s),"closed source not ready");}
 try(F f=new F()){Scene s=f.scene();Job j=f.pending(s);j.failure.accept("controlled failed dispatch");ok(!f.service.ownsControl(f.actor,OWNER,f.ref(s)),"failure never ownership");if(repaired)ok(!ready(f,s),"failure snapshot false");}
 try(F f=new F()){Scene s=f.scene();Job j=f.pending(s);s.close();j.success.accept(f.now.get()+100);ok(!f.service.ownsControl(f.actor,OWNER,f.ref(s)),"late callback after close cannot revive");}
 try(F f=new F()){Scene s=f.scene();Job j=f.pending(s);f.controls.disconnect(f.actor);f.service.disconnect(f.actor);j.success.accept(f.now.get()+100);if(repaired)ok(!ready(f,s),"disconnect rejects snapshot even late callback");ok(f.controlsSent.isEmpty(),"disconnect pending has no control publication");}
 System.out.println("PASS "+n+" actual Scene/ActorControl checks; controlled dispatcher callbacks and protocol asset reply, no crypto/socket/native ACK");
 }
 static boolean ready(F f,Scene s)throws Exception{return (boolean)f.controls.getClass().getMethod("sourceReady",UUID.class,ActionId.class,ActorControl.Reference.class).invoke(f.controls,f.actor,OWNER,f.ref(s));}
}
