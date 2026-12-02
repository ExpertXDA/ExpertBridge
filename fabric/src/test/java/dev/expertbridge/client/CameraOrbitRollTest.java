package dev.expertbridge.client;

import java.util.Random;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CameraOrbitRollTest {
    private static Quaternionf nativeRotation(float yaw,float pitch,float roll) {
        float r=(float)(Math.PI/180.0);
        return new Quaternionf().rotationYXZ((float)Math.PI-yaw*r,-pitch*r,-roll*r);
    }
    private static void same(Quaternionf expected,Quaternionf actual) {
        for(var axis:new Vector3f[]{new Vector3f(0,0,-1),new Vector3f(0,1,0),new Vector3f(-1,0,0)})
            assertTrue(new Vector3f(axis).rotate(expected).distance(new Vector3f(axis).rotate(actual))<.00002f);
    }
    @Test void zeroRollMatchesNativeVanillaAndForgeRotation() {
        for(float pitch:new float[]{-90,-45,0,45,90})for(float yaw:new float[]{-180,-90,0,90,180}) {
            var actual=nativeRotation(37,-21,0);
            assertSame(actual,CameraTransforms.reorientPreservingRoll(actual,37,-21,yaw,pitch));
            same(nativeRotation(yaw,pitch,0),actual);
        }
    }
    @Test void neoForgeEventRollSurvivesYawAndPitchChange() {
        for(float roll:new float[]{-179,-90,-37,0,37,90,179}) {
            var actual=nativeRotation(20,30,roll);
            CameraTransforms.reorientPreservingRoll(actual,20,30,-47,61);
            same(nativeRotation(-47,61,roll),actual);
        }
    }
    @Test void exactPolesDoNotNeedEulerExtraction() {
        for(float oldPitch:new float[]{-90,90})for(float pitch:new float[]{-90,90}) {
            var actual=nativeRotation(179,oldPitch,43);
            CameraTransforms.reorientPreservingRoll(actual,179,oldPitch,-179,pitch);
            same(nativeRotation(-179,pitch,43),actual);
        }
    }
    @Test void alreadyMatchingAnglesPreserveFullBasis() {
        var actual=nativeRotation(-137,42,-73);var expected=new Quaternionf(actual);
        CameraTransforms.reorientPreservingRoll(actual,-137,42,-137,42);
        same(expected,actual);
    }
    @Test void randomNativeRollAndDirectionCombinations() {
        var random=new Random(20261112);
        for(int i=0;i<10000;i++) {
            float oldYaw=random.nextFloat()*720-360,oldPitch=random.nextFloat()*180-90;
            float yaw=random.nextFloat()*360-180,pitch=random.nextFloat()*180-90,roll=random.nextFloat()*360-180;
            var actual=nativeRotation(oldYaw,oldPitch,roll);
            CameraTransforms.reorientPreservingRoll(actual,oldYaw,oldPitch,yaw,pitch);
            same(nativeRotation(yaw,pitch,roll),actual);
            assertEquals(1,actual.lengthSquared(),.000002);
        }
    }
    @Test void repeatedFramesStartFromFreshNativeRotationWithoutAccumulatingRoll() {
        float yaw=-85,pitch=52,roll=27;
        var expected=nativeRotation(yaw,pitch,roll);
        for(int frame=0;frame<10000;frame++) {
            // Camera.setup establishes this native orientation before either position anchor each frame.
            var actual=nativeRotation(frame*.017f,18,roll);
            CameraTransforms.reorientPreservingRoll(actual,frame*.017f,18,yaw,pitch);
            same(expected,actual);
        }
    }
    @Test void nativeFrontViewCanMirrorPreservedRollAfterOrbit() {
        float roll=39,yaw=57,pitch=-32;
        var actual=nativeRotation(11,18,roll);
        CameraTransforms.reorientPreservingRoll(actual,11,18,yaw,pitch);
        // Camera's unchanged roll field is subsequently read by NeoForge's native front-view branch.
        var mirrored=nativeRotation(yaw+180,-pitch,-roll);
        same(new Quaternionf(actual).rotateY((float)Math.PI),mirrored);
    }
}
