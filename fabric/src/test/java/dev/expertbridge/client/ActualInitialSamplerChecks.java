package dev.expertbridge.client;
import java.util.*;import java.lang.reflect.*;
import dev.expertbridge.api.*;import dev.expertbridge.api.Animations.*;import dev.expertbridge.core.AnimationWire.*;
/** Real Live.sample/core evaluation. Reflection sets fixture inputs only, NEVER cachedSample.
 * No MC singleton/world, packets, ACK, GPU or full initial admission simulation. */
public final class ActualInitialSamplerChecks {
 static final Class<?> LIVE;static int checks;
 static {try{LIVE=Class.forName("dev.expertbridge.client.ClientAnimations$Live");}catch(Exception e){throw new ExceptionInInitializerError(e);}}
 static void require(boolean ok,String s){checks++;if(!ok)throw new AssertionError(s);}
 static void set(Object x,String n,Object v)throws Exception{var f=LIVE.getDeclaredField(n);f.setAccessible(true);f.set(x,v);}
 static Object call(Object x,String n,Class<?>[] types,Object...args)throws Exception{var m=(x==null?ClientAnimations.class:LIVE).getDeclaredMethod(n,types);m.setAccessible(true);return m.invoke(x,args);}
 static Clip clip(double value){return new Clip(new ActionId("test:initial"),AvatarRigSchema.rig(),1000,List.of(),List.of(),List.of(new ScalarTrack("bone.body.rx",ScalarUnit.DEGREES,CurveInterpolation.LINEAR,List.of(new ScalarKey(0,value),new ScalarKey(1000,value)))),0,1000);}
 static Object live(UUID source,float weight)throws Exception{
  var actor=new Actor(UUID.randomUUID(),1,Kind.PLAYER,new Binding("minecraft:overworld",1,UUID.randomUUID(),0));
  var layer=new Layer("initial_test",1,Blend.REPLACE_REST,weight,Map.of(),0,0);
  var ctor=LIVE.getDeclaredConstructor(UUID.class,UUID.class,Actor.class,Layer.class,long.class,long.class);ctor.setAccessible(true);var live=ctor.newInstance(UUID.randomUUID(),source,actor,layer,0L,0L);
  set(live,"clip",clip(.25));set(live,"play",new Play(actor,UUID.randomUUID(),source,true,layer,0,0,"0".repeat(64),Loop.HOLD,1,1,100,true,false,Clock.REALTIME,0,0,null));return live;
 }
 static ClientAnimations.Sample sample(Object x)throws Exception{return (ClientAnimations.Sample)call(x,"sample",new Class<?>[]{long.class},100L);}
 @SuppressWarnings("unchecked") static List<ClientAnimations.Sample> composeSamples(Object live)throws Exception{
  // Null entity is an explicitly detached endpoint for private collection ONLY; not valid initialAvatarSamples admission.
  return List.copyOf((List<ClientAnimations.Sample>)call(null,"entitySamples",new Class<?>[]{net.minecraft.world.entity.LivingEntity.class,List.class},null,List.of(live)));
 }
 public static void main(String[] args)throws Exception{
  UUID source=UUID.randomUUID();Object live=live(source,1);ClientAnimations.beginEvaluationCycle();var exact=sample(live);
  var af=LIVE.getDeclaredField("actor");af.setAccessible(true);var lf=LIVE.getDeclaredField("layer");lf.setAccessible(true);var actor=(Actor)af.get(live);var layer=(Layer)lf.get(live);
  require((boolean)call(null,"sameDelivery",new Class<?>[]{LIVE,Actor.class,Layer.class,UUID.class},live,actor,layer,source),"existing delivery accepts exact source");
  require(!(boolean)call(null,"sameDelivery",new Class<?>[]{LIVE,Actor.class,Layer.class,UUID.class},live,actor,layer,UUID.randomUUID()),"existing delivery rejects another source");
  require(exact!=null&&exact.weight()>0&&exact.session().equals(source),"real positive sample/source");
  require(sample(live)==exact,"same generation must preserve exact identity");
  var snapshot=composeSamples(live);require(snapshot.size()==1&&snapshot.get(0)==exact,"actual entitySamples includes exact object");
  try{snapshot.clear();throw new AssertionError("mutable snapshot");}catch(UnsupportedOperationException expected){checks++;}
  var pose=ClientAnimations.avatarPose(snapshot);require(ClientAnimations.initialPosePresent(pose),"actual composed authored pose");require(ClientAnimations.avatarPose(snapshot)==pose,"composition cache identity");
  set(live,"clip",clip(.5));call(null,"invalidate",new Class<?>[]{LIVE},live);var revised=sample(live);require(revised!=exact&&revised.scalars().get("bone.body.rx")==.5,"real revised sampler invalidation");
  set(live,"stopped",true);set(live,"stop",0L);set(live,"fade",0);call(null,"invalidate",new Class<?>[]{LIVE},live);require(sample(live)==null,"stop invalidation prevents cached positive");
  Object replacement=live(UUID.randomUUID(),1);require(!sample(replacement).session().equals(source),"replacement source is not old source");
  require(sample(live(UUID.randomUUID(),0))==null,"zero weight has no sample");
  var reference=new ActorControl.Reference(UUID.randomUUID(),1,source);
  require(!ClientAnimations.initialAvatarSourceCurrent(UUID.randomUUID(),reference),"real no-world source gate false");
  require(ClientAnimations.initialAvatarSamples(UUID.randomUUID(),reference,null)==null,"real no-placement/world samples gate null");
  Object stream=live(UUID.randomUUID(),1);set(stream,"clip",null);set(stream,"play",null);
  require(!(boolean)call(null,"initialSourceKind",new Class<?>[]{LIVE},stream),"unpublished stream is not a source");
  var timed=Class.forName("dev.expertbridge.client.ClientAnimations$Timed");var tc=timed.getDeclaredConstructors()[0];tc.setAccessible(true);
  var samplesField=LIVE.getDeclaredField("poses");samplesField.setAccessible(true);
  @SuppressWarnings("unchecked") var frames=(ArrayDeque<Object>)samplesField.get(stream);
  frames.add(tc.newInstance(0L,Map.of(),new ScalarPose(Map.of("bone.body.rx",new ScalarValue(ScalarUnit.DEGREES,12,CurveInterpolation.LINEAR)))));
  require(!(boolean)call(null,"initialSourceKind",new Class<?>[]{LIVE},stream),"ordinary stream does not imply segmented rig");set(stream,"avatarScalarStream",true);
  require((boolean)call(null,"initialSourceKind",new Class<?>[]{LIVE},stream),"validated avatar scalar stream accepted as source kind");
  ClientAnimations.beginEvaluationCycle();var streamSample=sample(stream);require(streamSample!=null&&streamSample.scalars().get("bone.body.rx")==12,"real stream evaluation preserves first scalar pose");
  frames.clear();require(!(boolean)call(null,"initialSourceKind",new Class<?>[]{LIVE},stream),"stream without retained frame fails closed");
  System.out.println("PASS "+checks+" real sampler/component checks; NOT full live-world initial admission or native ACK proof");
 }
}
