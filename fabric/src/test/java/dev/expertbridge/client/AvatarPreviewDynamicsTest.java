package dev.expertbridge.client;
import org.junit.jupiter.api.Test;
import org.joml.Matrix4f;
import dev.expertbridge.avatar.physics.HairTiltMotion;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;
class AvatarPreviewDynamicsTest {
 @Test void matchesOriginalHairHeadViewEquationsAndTiltAtSameFrameTime(){
  var actual=new AvatarPreviewDynamics();var tilt=new HairTiltMotion();var rng=new Random(54321);
  float before=22,inertia=0,velocity=0;double last=Double.NaN;
  for(int i=0;i<20000;i++){
   double time=i*.125;float yaw=22+(float)Math.sin(time*.03)*80,pitch=(float)Math.sin(time*.09)*40,motion=8+(float)rng.nextDouble()*17,damping=.5F+(float)rng.nextDouble()*.45F;
   double dt=Double.isFinite(last)&&time>=last&&time-last<=5?time-last:0;last=time;
   if(dt>0){velocity=(float)((velocity-inertia*.18F*dt-(yaw-before)*motion*.035F)*Math.pow(damping,dt));inertia=Math.clamp(inertia+velocity*(float)dt,-motion,motion);}before=yaw;
   var base=new Matrix4f().scale(1,1,-1);var pose=new Matrix4f(base).rotateY((float)Math.toRadians(yaw)).rotateX((float)Math.toRadians(pitch)).translate(0,.25F,0);
   var expected=tilt.sample(time,HairTiltMotion.localDown(base,pose),motion,damping);var frame=actual.sample(time,yaw,pitch,motion,damping);
   assertEquals(Float.floatToIntBits(inertia),Float.floatToIntBits(frame.hair));assertEquals(Float.floatToIntBits(expected.x),Float.floatToIntBits(frame.hairPitch));assertEquals(Float.floatToIntBits(expected.y),Float.floatToIntBits(frame.hairRoll));assertEquals(41,frame.id);
  }
 }
}
