package dev.expertbridge.avatar.mesh;
import org.joml.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class MeshFrameTransformTest {
 @Test void directTransformsMatchDefensiveCopiesAndKeepFrozenMatrices(){
  var source=new Matrix4f().translate(3,-4,5).rotateXYZ(.4f,-.3f,.2f).scale(.8f,1.3f,.7f);var normal=new Matrix3f(source).invert().transpose();var frame=new MeshFrame(source,normal);var expectedPosition=new Matrix4f(source);var expectedNormal=new Matrix3f(normal);source.zero();normal.zero();
  for(int i=0;i<100;i++){float x=i*.013f-1,y=i*.017f-.7f,z=.8f-i*.011f;var expected=expectedPosition.transformPosition(x,y,z,new Vector3f());assertEquals(expected,frame.transformPosition(x,y,z,new Vector3f()));assertEquals(expected,frame.transformPosition(new Vector3f(x,y,z)));assertEquals(expectedNormal.transform(x,y,z,new Vector3f()),frame.transformNormal(x,y,z,new Vector3f()));}
  ((Matrix4f)frame.getPositionMatrix()).zero();((Matrix3f)frame.getNormalMatrix()).zero();assertEquals(expectedPosition,frame.getPositionMatrix());assertEquals(expectedNormal,frame.getNormalMatrix());
 }
}
