package dev.expertbridge.avatar.freetouch;
import java.util.*;
import dev.expertbridge.avatar.mesh.BonePose;
import dev.expertbridge.avatar.model.BoneTransform;
import dev.expertbridge.avatar.expression.*;
/** Source PlayerTouchReaction action4 lane. Caller supplies existing world time; no clock/thread.
 * Private spring history is never retained by a submitted frame. Mouth zone11 is not an action4 pick. */
public final class FreeTouchReaction {
 public record Input(UUID session,int serial,int zone,int side,int mode,boolean held,float x,float y,float z,float aimX,float aimY,long elapsedTicks,int reaction){
  public Input(UUID session,int serial,int zone,int side,int mode,boolean held,float x,float y,float z,float aimX,float aimY,long elapsedTicks){this(session,serial,zone,side,mode,held,x,y,z,aimX,aimY,elapsedTicks,zone);}
  public Input{Objects.requireNonNull(session);if(reaction<0||reaction>12||reaction==11)throw new IllegalArgumentException("Reaction identifier");if(zone<0||zone>12||zone==11||side!=1&&side!=-1||mode<0||mode>1||serial<0||elapsedTicks<0||elapsedTicks>12000)throw new IllegalArgumentException("Free touch input");for(float f:new float[]{x,y,z})if(!Float.isFinite(f)||Math.abs(f)>1.5f)throw new IllegalArgumentException("Free touch drag bound");for(float f:new float[]{aimX,aimY})if(!Float.isFinite(f)||Math.abs(f)>32)throw new IllegalArgumentException("Free touch aim bound");}
 }
 public record FaceSettings(boolean autoExpressions,float headMotion,float emotionStrength){
  public FaceSettings{if(!Float.isFinite(headMotion)||!Float.isFinite(emotionStrength)||headMotion<0||headMotion>1||emotionStrength<0||emotionStrength>1)throw new IllegalArgumentException("Free touch facial settings");}
  public static FaceSettings sourceDefault(){return new FaceSettings(true,.65f,.85f);}
 }
 public record Head(float pitch,float yaw,float roll){}
 private Reaction reaction;
 private UUID session;
 private double lastSample=Double.NaN;
 private Frame frame;
 public void clear(){reaction=null;session=null;frame=null;lastSample=Double.NaN;}
 public void receive(Input input,double now,boolean releaseDoubleBlink){
  if(!Double.isFinite(now))throw new IllegalArgumentException("Free touch time");
  int zone=input.reaction(),token=31*input.session.hashCode()+input.serial;
  Reaction r=reaction;
  if(r==null||!input.session.equals(session)||r.token!=token||r.zone!=zone&&(r.zone!=0&&r.zone!=12||zone!=0&&zone!=12)){
   r=new Reaction();r.start=now;r.token=token;reaction=r;session=input.session;
  }
  if(r.held&&!input.held&&r.zone==0&&Double.isNaN(r.released)){r.released=now;r.doubleBlink=releaseDoubleBlink;}
  r.token=token;r.zone=zone;r.side=input.side;r.last=now;r.held=input.held;r.tx=input.x;r.ty=input.y;r.tz=input.z;
  r.aimX=Math.max(-1,Math.min(1,input.aimX/4));r.aimY=zone!=0&&zone!=12?0:Math.max(-1,Math.min(1,(input.aimY+2.75f)/2.25f));
  if(!r.contextSet){r.start=r.responseStart=now-input.elapsedTicks;r.contextSet=true;}
  if(!r.held&&Double.isNaN(r.stopAge))r.stopAge=input.elapsedTicks;
  // Do not re-integrate an already sampled time; new input affects the next frame, source order.
 }
 public void release(double now){if(!Double.isFinite(now))throw new IllegalArgumentException("Free touch time");if(reaction!=null){if(reaction.held&&reaction.zone==0&&Double.isNaN(reaction.released))reaction.released=now;reaction.held=false;reaction.last=now;}}
 public Frame sample(double now){
  if(!Double.isFinite(now))throw new IllegalArgumentException("Free touch time");
  Reaction r=reaction;if(r==null)return null;
  if(now-r.start<0||now-Math.max(r.last,r.mouthUntil)>90){clear();return null;}
  if(!Double.isNaN(lastSample)&&now<lastSample){clear();return null;}
  if(frame!=null&&now==lastSample)return frame;
  advance(r,now);lastSample=now;frame=new Frame(copy(r),now);return frame;
 }
 public static final class Frame {
  private final Reaction r;private final double now;
  private Frame(Reaction r,double now){this.r=r;this.now=now;}
  public boolean active(){return r.expression.x>.005f||r.held&&now-r.last<=12;}
  public int zone(){return r.zone;}public float expression(){return r.expression.x;}
  public float x(){return r.motion.x;}public float y(){return r.motion.y;}public float z(){return r.motion.z;}
  public Map<String,BoneTransform> applyBody(Map<String,BoneTransform> pose){return detached(body(r,detached(pose),now));}
  public float breastPitch(){return r.zone==4&&!r.refusing?(float)Math.toRadians(r.motion.y*2-r.motion.z*2):0;}
  public float breastRoll(){return r.zone==4&&!r.refusing?(float)Math.toRadians(-r.motion.x*2):0;}
  public boolean rightBreast(){return r.side<0;}
 }
 /** Called once after native configure on detached BonePose inputs, before geometry freeze.
  * The cheek reference captures the first configured head exactly as the source does. */
 public void configured(Frame sample,BonePose head,BonePose rightBreast,BonePose leftBreast,FaceSettings settings){
  if(sample==null||!sample.active()||reaction==null)return;Reaction r=sample.r;
  if(r.zone==4){
   if(settings.autoExpressions){
    FacialPose rest=FacialPose.rest(new FacialData());
    FacialActing a=r.refusing?HandResponse.refusal(rest,Double.isNaN(r.stopAge)?sample.now-r.responseStart:r.stopAge,r.expression.x,settings.emotionStrength,r.side).acting():FacialTouch.sample(rest,4,r.side,sample.now-r.start,r.expression.x,0,settings.emotionStrength).acting();
    float rad=(float)(Math.PI/180)*settings.headMotion;head.pitch+=a.headPitch()*rad;head.yaw+=a.headYaw()*rad;head.roll+=a.headRoll()*rad;
   }
  }else if(r.zone==0||r.zone==7||r.zone==12){
   float weight=Math.min(1,r.expression.x);
   if(r.zone==12){head.roll+=(float)Math.toRadians((r.side*3.5f+r.motion.x*1.5f)*weight);head.pitch+=(float)Math.toRadians((2+r.motion.y)*weight);}
   else if(r.zone==7){head.pitch+=(float)Math.toRadians(9*weight+r.motion.y*2);head.roll+=(float)Math.toRadians(-5*weight+r.motion.x*4);}
   else{
    if(Float.isNaN(reaction.cheekHeadYaw)){reaction.cheekHeadYaw=head.yaw;reaction.cheekHeadPitch=head.pitch;reaction.cheekHeadRoll=head.roll;}
    float drag=Math.min(1,(float)Math.sqrt(r.motion.x*r.motion.x+r.motion.y*r.motion.y+r.motion.z*r.motion.z));
    float target=reaction.cheekHeadYaw-(float)Math.toRadians(3)*Math.signum((float)r.side)*drag;weight=Math.max(0,weight);
    head.yaw+=angleDelta(target-head.yaw)*weight;head.pitch+=angleDelta(reaction.cheekHeadPitch-head.pitch)*weight;head.roll+=angleDelta(reaction.cheekHeadRoll-head.roll)*weight;
   }
  }
  if(r.zone==4&&!r.refusing){BonePose part=r.side<0?rightBreast:leftBreast;part.pitch+=sample.breastPitch();part.roll+=sample.breastRoll();}
 }
 private static Map<String,BoneTransform> detached(Map<String,BoneTransform> pose){var result=new HashMap<String,BoneTransform>();pose.forEach((k,v)->result.put(k,v.copy()));return Collections.unmodifiableMap(result);}
 private static Reaction copy(Reaction r){Reaction c=new Reaction();c.zone=r.zone;c.side=r.side;c.start=r.start;c.last=r.last;c.held=r.held;c.refusing=r.refusing;c.responseStart=r.responseStart;c.stopAge=r.stopAge;c.motion.x=r.motion.x;c.motion.y=r.motion.y;c.motion.z=r.motion.z;c.expression.x=r.expression.x;return c;}
 static final class Reaction {
  int zone,side,token;double start,last;boolean held;float tx,ty,tz,aimX,aimY;boolean refusing,contextSet,mouthClosing,doubleBlink;double responseStart,stopAge=Double.NaN,mouthUntil,sampled=Double.NaN,released=Double.NaN;
  float cheekHeadYaw=Float.NaN,cheekHeadPitch,cheekHeadRoll;
  final TouchSpring motion=new TouchSpring(),expression=new TouchSpring();
 }
   static void advance(Reaction r, double now) {
      if (Double.isNaN(r.sampled) || !(now <= r.sampled)) {
         r.sampled = now;
         double age = now - r.start;
         boolean held = r.held && now - r.last <= 12.0;
         float pulse = age < 18.0 ? (float)(Math.sin(Math.PI * age / 18.0) * Math.exp(-age / 18.0)) : 0.0F;
         r.motion
            .sample(
               now,
               held ? r.tx : 0.0F,
               held ? r.ty : 0.0F,
               (!held && r.zone != 11 ? 0.0F : r.tz) + (r.zone != 0 && r.zone != 11 && r.zone != 12 ? pulse * 0.24F : 0.0F)
            );
         r.expression.sample(now, r.mouthClosing ? 0.0F : (!held && (r.zone != 11 || !(now < r.mouthUntil)) ? pulse : 1.0F), 0.0F, 0.0F);
      }
   }

   static Map<String, BoneTransform> body(Reaction r, Map<String, BoneTransform> original, double now) {
      if (r.zone == 11 || r.zone == 12) {
         return original;
      } else if (r.zone == 7) {
         return TouchPose.pet(original, r.expression.x, r.motion.x, r.motion.y);
      } else if (r.zone == 4) {
         double age = now - r.start;
         if (r.refusing) {
            HandResponse.Frame frame = HandResponse.refuse(Double.isNaN(r.stopAge) ? now - r.responseStart : r.stopAge);
            HashMap<String, BoneTransform> result = new HashMap<>(original);
            BoneTransform body = result.getOrDefault("body", new BoneTransform()).copy();
            body.rx = body.rx - 5.0F * frame.weight() * r.expression.x;
            body.ry = body.ry + r.side * 5 * frame.withdraw() * frame.weight() * r.expression.x;
            result.put("body", body);
            return result;
         } else {
            float flinch = FacialExpression.ease(age / 4.0) * (1.0F - FacialExpression.ease((age - 8.0) / 12.0));
            return TouchPose.startled(original, r.expression.x, flinch);
         }
      } else {
         return r.zone == 0 ? original : TouchPose.apply(original, r.zone, r.side, r.motion.x, r.motion.y, r.motion.z);
      }
   }

   private static float angleDelta(float radians) {
      return (float)Math.atan2(Math.sin(radians), Math.cos(radians));
   }}
