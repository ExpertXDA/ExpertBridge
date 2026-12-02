package dev.expertbridge.avatar.contact;
import java.util.*; import org.joml.*; import dev.expertbridge.avatar.model.BoneTransform;
/** Defensive copies of the authored pose and same-frame neutral shoulder matrices. */
public final class ContactActor {
 private final Map<String,BoneTransform> pose; private final Vector3d position;private final float yaw;private final boolean slim;private final Matrix4f right,left;
 public ContactActor(Map<String,BoneTransform> pose,Vector3dc position,float yaw,boolean slim,Matrix4fc right,Matrix4fc left){
 if(position==null||!position.isFinite()||!Float.isFinite(yaw)||pose.size()>128)throw new IllegalArgumentException("Actor input");ContactChecks.matrix(right);ContactChecks.matrix(left);
 this.pose=copy(pose);this.position=new Vector3d(position);this.yaw=yaw;this.slim=slim;this.right=new Matrix4f(right);this.left=new Matrix4f(left);
 }
 static Map<String,BoneTransform> copy(Map<String,BoneTransform> pose){Map<String,BoneTransform> p=new LinkedHashMap<>();pose.forEach((k,v)->{for(float f:new float[]{v.rx,v.ry,v.rz,v.height,v.shiftX,v.shiftZ})if(!Float.isFinite(f))throw new IllegalArgumentException("Nonfinite bone");p.put(k,v.copy());});return p;}
 public Map<String,BoneTransform> pose(){return copy(pose);}public Vector3d position(){return new Vector3d(position);} public float yaw(){return yaw;} public boolean slim(){return slim;}
 public Matrix4f shoulder(boolean left){return new Matrix4f(left?this.left:right);}
}
