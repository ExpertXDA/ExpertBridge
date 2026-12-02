package dev.expertbridge.avatar.freetouch;
import java.util.Optional;
/** Segment/box face intersection semantics verified against actual mapped Minecraft AABB.clip. */
public record TouchBox(double minX,double minY,double minZ,double maxX,double maxY,double maxZ){
 public Optional<TouchVec> raycast(TouchVec a,TouchVec b){double[] t={1};boolean hit=false;double dx=b.x-a.x,dy=b.y-a.y,dz=b.z-a.z;
  if(dx>1e-7)hit|=clip(t,dx,dy,dz,minX,minY,maxY,minZ,maxZ,a.x,a.y,a.z);else if(dx< -1e-7)hit|=clip(t,dx,dy,dz,maxX,minY,maxY,minZ,maxZ,a.x,a.y,a.z);
  if(dy>1e-7)hit|=clip(t,dy,dz,dx,minY,minZ,maxZ,minX,maxX,a.y,a.z,a.x);else if(dy< -1e-7)hit|=clip(t,dy,dz,dx,maxY,minZ,maxZ,minX,maxX,a.y,a.z,a.x);
  if(dz>1e-7)hit|=clip(t,dz,dx,dy,minZ,minX,maxX,minY,maxY,a.z,a.x,a.y);else if(dz< -1e-7)hit|=clip(t,dz,dx,dy,maxZ,minX,maxX,minY,maxY,a.z,a.x,a.y);
  return hit?Optional.of(a.add(t[0]*dx,t[0]*dy,t[0]*dz)):Optional.empty();
 }
 private static boolean clip(double[] best,double d,double du,double dv,double plane,double u0,double u1,double v0,double v1,double o,double u,double v){double t=(plane-o)/d,atU=u+t*du,atV=v+t*dv;if(0<t&&t<best[0]&&u0-1e-7<atU&&atU<u1+1e-7&&v0-1e-7<atV&&atV<v1+1e-7){best[0]=t;return true;}return false;}
}
