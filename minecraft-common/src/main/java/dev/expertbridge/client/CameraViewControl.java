package dev.expertbridge.client;
import dev.expertbridge.api.Cameras;
import java.util.UUID;
/** Frame-local orbit state, matching the source scene camera's bind/wrap/clamp order.
 * Does not alter player yaw, scene clocks, or the operating system pointer. */
public final class CameraViewControl {
 public record Angles(float yaw,float pitch){}
 private UUID token;private float yaw,pitch;
 public void reset(){token=null;yaw=pitch=0;}
 private void bind(UUID session,Cameras.Orbit orbit,float baseYaw,float basePitch){if(!session.equals(token)){token=session;yaw=wrap(orbit.seed()==null?baseYaw:orbit.seed().yaw());pitch=Math.clamp(orbit.seed()==null?basePitch:orbit.seed().pitch(),orbit.minimumPitch(),orbit.maximumPitch());}}
 public void mouse(UUID session,Cameras.Orbit orbit,boolean firstPerson,float baseYaw,float basePitch,double dx,double dy){
  if(firstPerson)return;bind(session,orbit,baseYaw,basePitch);
  if(Double.isFinite(dx)&&Double.isFinite(dy)){yaw=wrap(yaw+(float)dx*orbit.sensitivity());pitch=Math.clamp(pitch+(float)dy*orbit.sensitivity(),orbit.minimumPitch(),orbit.maximumPitch());}
 }
 public Angles angles(UUID session,Cameras.Orbit orbit,float baseYaw,float basePitch){bind(session,orbit,baseYaw,basePitch);return new Angles(yaw,pitch);}
 private static float wrap(float value){float r=value%360;if(r>=180)r-=360;if(r< -180)r+=360;return r;}
}
