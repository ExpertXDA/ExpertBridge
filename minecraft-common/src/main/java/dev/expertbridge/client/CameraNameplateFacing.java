package dev.expertbridge.client;
import org.joml.*;
/** Y-X-Z yaw/pitch projection. Source-style singularity: |sin X|>0.999999 folds Z into Y and fixes X to +/-pi/2.
 * Reads the FINAL camera-facing quaternion, including authoritative loader events. Never mutates it. */
public final class CameraNameplateFacing {
 private CameraNameplateFacing(){}
 public static Quaternionfc withoutViewRoll(Quaternionfc rotation){
  double norm=(double)rotation.x()*rotation.x()+(double)rotation.y()*rotation.y()+(double)rotation.z()*rotation.z()+(double)rotation.w()*rotation.w();
  if(!Double.isFinite(norm)||norm<1e-12)return rotation;
  var q=new Quaternionf(rotation).normalize();var m=new Matrix3f().set(q);
  double sinX=java.lang.Math.max(-1,java.lang.Math.min(1,-m.m21()));
  double x=java.lang.Math.asin(sinX),y;
  if(java.lang.Math.abs(sinX)>0.999999){x=java.lang.Math.copySign(java.lang.Math.PI/2,sinX);y=java.lang.Math.atan2(-m.m02(),m.m00());}
  else y=java.lang.Math.atan2(m.m20(),m.m22());
  // Match the source-facing yaw/pitch float degree conversion, including native radians arithmetic.
  float rad=(float)(java.lang.Math.PI/180.0),yaw=180-(float)y/rad,pitch=-(float)x/rad;
  return new Quaternionf().rotationYXZ((float)java.lang.Math.PI-yaw*rad,-pitch*rad,0);
 }
}
