package dev.expertbridge.client;
import org.junit.jupiter.api.Test;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static org.junit.jupiter.api.Assertions.*;
class CameraBoxClearanceTest {
 @Test void nearestFaceAndCap(){
  Vector3f center=new Vector3f(0,-.25F,0),half=new Vector3f(.28125F);
  var safe=CameraBoxClearance.outside(center,new Matrix4f(),center,half,.065F,.12F);assertEquals(.12F,safe.x,1e-6);assertEquals(-.25F,safe.y,1e-6);
  var outside=new Vector3f(2,0,0);assertEquals(outside,CameraBoxClearance.outside(outside,new Matrix4f(),center,half,.065F,.12F));
  for(int yaw:new int[]{0,90,180,270}){var matrix=new Matrix4f().rotateY((float)Math.toRadians(yaw)).scale(.9375F);var eye=matrix.transformPosition(new Vector3f(center));var next=CameraBoxClearance.outside(eye,matrix,center,half,.065F,.12F);assertEquals(.12F,next.distance(eye),1e-6);}
 }
}
