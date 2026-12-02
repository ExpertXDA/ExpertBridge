package dev.expertbridge.client;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CameraTransformsTest {
    void vector(Vector3f v,float x,float y,float z){assertEquals(x,v.x,1e-5);assertEquals(y,v.y,1e-5);assertEquals(z,v.z,1e-5);}
    Vector3f forward(float yaw,float pitch,float roll){return new Vector3f(0,0,-1).rotate(CameraTransforms.orientation(yaw,pitch,roll));}
    @Test void cardinalYawMatchesMinecraft(){
        vector(forward(0,0,0),0,0,1);vector(forward(90,0,0),-1,0,0);
        vector(forward(180,0,0),0,0,-1);vector(forward(-90,0,0),1,0,0);
    }
    @Test void pitchDownIsPositive(){vector(forward(0,90,0),0,-1,0);vector(forward(0,-90,0),0,1,0);}
    @Test void rollRotatesBasisWithoutChangingForward(){
        var q=CameraTransforms.orientation(0,0,90);vector(new Vector3f(0,1,0).rotate(q),1,0,0);
        vector(new Vector3f(-1,0,0).rotate(q),0,-1,0);vector(new Vector3f(0,0,-1).rotate(q),0,0,1);
    }
    @Test void anglesRoundTripAndBasisStaysOrthonormal(){
        var q=CameraTransforms.orientation(42,31,67);assertEquals(42,CameraTransforms.yaw(q),1e-4);assertEquals(31,CameraTransforms.pitch(q),1e-4);
        var f=new Vector3f(0,0,-1).rotate(q);var u=new Vector3f(0,1,0).rotate(q);var l=new Vector3f(-1,0,0).rotate(q);
        assertEquals(1,f.length(),1e-6);assertEquals(1,u.length(),1e-6);assertEquals(1,l.length(),1e-6);
        assertEquals(0,f.dot(u),1e-6);assertEquals(0,f.dot(l),1e-6);assertEquals(0,u.dot(l),1e-6);
    }
    @Test void actorOffsetAndOrientationUseSameYaw(){
        var root=CameraTransforms.actorRotation(90);vector(CameraTransforms.offset(0,0,2,new Vector3f(1,1,1),root),-2,0,0);
        vector(new Vector3f(0,0,-1).rotate(new Quaternionf(root).mul(CameraTransforms.orientation(0,0,0))),-1,0,0);
    }
    @Test void boneOffsetScalesBeforeRotationAndDoesNotMutateFrame(){
        var scale=new Vector3f(2,3,4);var q=new Quaternionf().rotationZ((float)Math.PI/2);var saved=new Quaternionf(q);
        vector(CameraTransforms.offset(1,2,3,scale,q),-6,2,12);vector(scale,2,3,4);assertEquals(saved,q);
    }
}
