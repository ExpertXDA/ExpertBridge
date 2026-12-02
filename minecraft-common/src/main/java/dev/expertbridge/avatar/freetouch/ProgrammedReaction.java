package dev.expertbridge.avatar.freetouch;
import java.util.*;
import dev.expertbridge.api.*;
import dev.expertbridge.core.WorldMath;
import dev.expertbridge.avatar.mesh.BonePose;
import dev.expertbridge.avatar.model.BoneTransform;
/** Evaluates owner-authored channels on one client clock, preserving spring state across renewals. */
public final class ProgrammedReaction {
 private final TouchSpring motion=new TouchSpring(),envelope=new TouchSpring();
 private UUID session;private int serial;private double start,last,sampled=Double.NaN;private boolean held;private AvatarFreeTouches.State state;private AvatarFreeTouches.Settings settings;private Frame frame;
 private final Map<String,Float> captured=new HashMap<>();
 public void clear(){session=null;state=null;frame=null;sampled=Double.NaN;captured.clear();motion.reset();envelope.reset();}
 public void receive(UUID scene,AvatarFreeTouches.State next,AvatarFreeTouches.Settings config,double now){if(session==null||!session.equals(scene)||serial!=next.serial()){clear();session=scene;serial=next.serial();start=now-next.elapsedTicks();}state=next;settings=config;last=now;held=next.held();}
 public void release(double now){held=false;last=now;}
 public Frame sample(double now){if(!Double.isFinite(now))throw new IllegalArgumentException("Reaction time");if(state==null)return null;if(now<start||now-last>90||Double.isFinite(sampled)&&now<sampled){clear();return null;}if(now==sampled)return frame;sampled=now;
  var p=new ArrayList<Double>(List.of(now-start,held&&now-last<=12?1D:0D,(double)state.dragX(),(double)state.dragY(),(double)state.dragZ(),(double)state.side(),(double)settings.headMotion(),settings.autoExpressions()?(double)settings.emotionStrength():0D));
  var targets=state.program().springTargets();motion.sample(now,(float)eval(targets.get(0),p),(float)eval(targets.get(1),p),(float)eval(targets.get(2),p));envelope.sample(now,(float)eval(targets.get(3),p),0,0);p.add((double)motion.x);p.add((double)motion.y);p.add((double)motion.z);p.add((double)envelope.x);frame=new Frame(state.program(),List.copyOf(p),held&&now-last<=12||envelope.x>.005f);return frame;
 }
 private static double eval(WorldVisuals.Expr expression,List<Double> inputs){return WorldMath.evaluate(expression,inputs,0,0,0);}
 public final class Frame {
  private final AvatarReactionProgram program;private final List<Double> inputs;private final boolean active;
  private Frame(AvatarReactionProgram p,List<Double> inputs,boolean active){program=p;this.inputs=inputs;this.active=active;}
  public boolean active(){return active;}
  public Map<String,BoneTransform> applyBody(Map<String,BoneTransform> base){var result=new HashMap<String,BoneTransform>();var touched=new HashSet<String>();base.forEach((k,v)->result.put(k,v.copy()));for(var c:program.channels())if(c.stage()==AvatarReactionProgram.Stage.BODY){if(eval(c.weight(),inputs)<=0)continue;touched.add(c.bone());var b=result.computeIfAbsent(c.bone(),k->new BoneTransform());float before=switch(c.axis()){case "rx"->b.rx;case "ry"->b.ry;default->b.rz;};float after=apply(c,before);switch(c.axis()){case "rx"->b.rx=after;case "ry"->b.ry=after;default->b.rz=after;}}for(var b:dev.expertbridge.avatar.model.NpcBone.values())if(touched.contains(b.id))result.put(b.id,b.clamped(result.get(b.id)));return Collections.unmodifiableMap(result);}
  public void configured(Map<String,BonePose> pose){for(var c:program.channels())if(c.stage()==AvatarReactionProgram.Stage.CONFIGURED){var b=pose.get(c.bone());if(b==null)continue;float before=(float)Math.toDegrees(switch(c.axis()){case "rx"->b.pitch;case "ry"->b.yaw;default->b.roll;});float after=(float)Math.toRadians(apply(c,before));switch(c.axis()){case "rx"->b.pitch=after;case "ry"->b.yaw=after;default->b.roll=after;}}}
  private float apply(AvatarReactionProgram.Channel c,float base){double value=eval(c.value(),inputs),weight=Math.clamp(eval(c.weight(),inputs),0,1);if(Math.abs(value)>720)throw new IllegalArgumentException("Reaction rotation bound");return switch(c.blend()){case ADD->(float)(base+value*weight);case TOWARD->(float)(base+(value-base)*weight);case CAPTURED->{float initial=captured.computeIfAbsent(c.stage()+":"+c.bone()+":"+c.axis(),k->base);double delta=initial+value-base;delta=Math.toDegrees(Math.atan2(Math.sin(Math.toRadians(delta)),Math.cos(Math.toRadians(delta))));yield(float)(base+delta*weight);}};}
 }
}
