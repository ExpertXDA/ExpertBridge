package dev.expertbridge.avatar.freetouch;
import dev.expertbridge.api.*;import java.util.*;import org.joml.Matrix4f;import org.joml.Vector3f;
/** Raycasts bounded owner-authored boxes; region identifiers have no engine semantics. */
public final class ProgrammedPicking {
 private ProgrammedPicking(){}
 public record Hit(int zone,int side,float x,float y,TouchVec point,double distance){}
 public static Hit pick(AvatarPickVolume volume,TouchVec origin,float yaw,float headYaw,float pitch,boolean crouching,boolean slim,TouchVec eye,TouchVec direction){
  float rad=(float)(Math.PI/180);var world=new Matrix4f().translate((float)origin.x,(float)origin.y,(float)origin.z).rotateY((180-yaw)*rad).scale(-.9375f,-.9375f,.9375f).translate(0,-1.501f+(crouching?.125f:0),0).scale(.0625f);
  var frames=new ArrayList<Matrix4f>();for(var n:volume.nodes()){var frame=new Matrix4f(n.parent()<0?world:frames.get(n.parent())).translate(n.x(),n.y(),n.z());if(n.viewAngles())frame.rotateY(headYaw*rad).rotateX(pitch*rad);frames.add(frame);}
  TouchVec end=eye.add(direction.normalize().multiply(volume.reach()));Hit nearest=null;
  for(var b:volume.boxes()){var frame=frames.get(b.node());var inverse=new Matrix4f(frame).invert();var box=new TouchBox(slim?b.slimMinX():b.minX(),b.minY(),b.minZ(),slim?b.slimMaxX():b.maxX(),b.maxY(),b.maxZ());var hit=box.raycast(transform(inverse,eye),transform(inverse,end));if(hit.isEmpty())continue;var at=hit.get();var point=transform(frame,at);double distance=point.distanceTo(eye);if(nearest==null||distance<nearest.distance())nearest=new Hit(b.zone(),b.side(),(float)at.x,(float)at.y,point,distance);}
  return nearest!=null&&nearest.zone()>=0?nearest:null;
 }
 private static TouchVec transform(Matrix4f matrix,TouchVec p){var v=matrix.transformPosition(new Vector3f((float)p.x,(float)p.y,(float)p.z));return new TouchVec(v.x,v.y,v.z);}
}
