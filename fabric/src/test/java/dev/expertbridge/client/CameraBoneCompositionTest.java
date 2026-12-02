package dev.expertbridge.client;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CameraBoneCompositionTest {
 private static void same(Quaternionf a,Quaternionf b){for(Vector3f axis:new Vector3f[]{new Vector3f(1,0,0),new Vector3f(0,1,0),new Vector3f(0,0,-1)})assertTrue(new Vector3f(axis).rotate(a).distance(new Vector3f(axis).rotate(b))<.00001f);}
 @Test void zeroBoneLocalAnglesPreserveSourceHeadCameraOrientation(){
  java.util.Random random=new java.util.Random(8127);
  for(int i=0;i<1000;i++){
   var matrix=new Matrix4f().rotateY(random.nextFloat()*6).scale(-.9375f,-.9375f,.9375f).rotateZYX(random.nextFloat()*2-1,random.nextFloat()*2-1,random.nextFloat()*2-1);
   var original=matrix.getUnnormalizedRotation(new Quaternionf()).rotateZ((float)Math.PI).normalize();
   var published=new Matrix4f(matrix).scale(-1,-1,1).getUnnormalizedRotation(new Quaternionf()).normalize();
   same(original,new Quaternionf(published).mul(CameraTransforms.localOrientation(0,0,0)));
   // Reproduce old bug: an absolute zero-yaw camera incorrectly rotates the authored head by180.
   assertTrue(new Vector3f(0,0,-1).rotate(original).distance(new Vector3f(0,0,-1).rotate(new Quaternionf(published).mul(CameraTransforms.orientation(0,0,0))))>1.99f);
  }
 }
 @Test void localLookMatchesSourcePostHeadYawThenPitch(){
  var basis=new Quaternionf().rotationZYX(.4f,.7f,-.2f);
  same(new Quaternionf(basis).rotateY((float)Math.toRadians(-23)).rotateX((float)Math.toRadians(17)),new Quaternionf(basis).mul(CameraTransforms.localOrientation(23,-17,0)));
 }
 @Test void absoluteAndActorZeroYawConventionsStayUnchanged(){
  var world=CameraTransforms.orientation(0,0,0);assertTrue(new Vector3f(0,0,-1).rotate(world).distance(new Vector3f(0,0,1))<.00001f);
  same(new Quaternionf().rotationY((float)Math.PI-(float)Math.toRadians(90)),new Quaternionf(CameraTransforms.actorRotation(90)).mul(world));
 }
}
