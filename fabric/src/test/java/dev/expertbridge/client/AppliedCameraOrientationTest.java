package dev.expertbridge.client;

import java.util.Random;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AppliedCameraOrientationTest {
    private static Quaternionf nativeRotation(float yaw,float pitch,float roll) {
        float r=(float)(Math.PI/180.0);
        return new Quaternionf().rotationYXZ((float)Math.PI-yaw*r,-pitch*r,roll*r);
    }
    private static void same(Quaternionfc expected,Quaternionfc actual) {
        for(var axis:new Vector3f[]{new Vector3f(0,0,-1),new Vector3f(0,1,0),new Vector3f(-1,0,0)})
            assertTrue(new Vector3f(axis).rotate(expected).distance(new Vector3f(axis).rotate(actual))<.00002f);
    }
    private static boolean finish(AppliedCameraOrientation applied,Quaternionf rotation,Quaternionf snapshot) {
        var forward=new Vector3f(0,0,-1).rotate(rotation);
        var up=new Vector3f(0,1,0).rotate(rotation);
        var left=new Vector3f(-1,0,0).rotate(rotation);
        boolean result=applied.finishEvent(rotation,forward,up,left,snapshot);
        assertEquals(new Vector3f(0,0,-1).rotate(rotation),forward);
        assertEquals(new Vector3f(0,1,0).rotate(rotation),up);
        assertEquals(new Vector3f(-1,0,0).rotate(rotation),left);
        return result;
    }
    @Test void noAdmissionDoesNotTouchEventOrSnapshot() {
        var applied=new AppliedCameraOrientation();var snapshot=nativeRotation(12,13,14);var before=new Quaternionf(snapshot);
        assertFalse(applied.admitted());assertEquals(17,applied.addToEventRoll(17));
        assertFalse(finish(applied,nativeRotation(40,50,60),snapshot));assertEquals(before,snapshot);
    }
    @Test void eachSetupResetsAdmissionIncludingMissingFrames() {
        var applied=new AppliedCameraOrientation();applied.admit(nativeRotation(10,20,30),10,20);
        assertTrue(applied.admitted());assertEquals(30,applied.addToEventRoll(0),.00001);
        applied.beginSetup();assertFalse(applied.admitted());assertEquals(4,applied.addToEventRoll(4));
        var snapshot=new Quaternionf();assertFalse(finish(applied,nativeRotation(1,2,3),snapshot));
        applied.admit(nativeRotation(40,50,-60),40,50);assertEquals(-60,applied.addToEventRoll(0),.00001);
    }
    @Test void cameraInstancesNeverShareAdmissionOrRoll() {
        var a=new AppliedCameraOrientation();var b=new AppliedCameraOrientation();a.admit(nativeRotation(1,2,33),1,2);
        assertEquals(33,a.addToEventRoll(0),.00001);assertFalse(b.admitted());assertEquals(0,b.addToEventRoll(0));
        b.admit(nativeRotation(4,5,-71),4,5);a.beginSetup();assertFalse(a.admitted());assertEquals(-71,b.addToEventRoll(0),.00001);
    }
    @Test void positiveAuthoredRollHasPositiveForgeSign() {
        var applied=new AppliedCameraOrientation();applied.admit(CameraTransforms.orientation(23,41,67),23,41);
        assertEquals(67,applied.addToEventRoll(0),.00002);
        same(CameraTransforms.orientation(23,41,67),nativeRotation(23,41,applied.addToEventRoll(0)));
    }
    @Test void rollsAndExactPolesRespectQuaternionSignEquivalence() {
        for(float pitch:new float[]{-90,-89,0,89,90})for(float roll:new float[]{-180,-90,-37,0,37,90,180}) {
            var original=nativeRotation(57,pitch,roll);var negative=new Quaternionf(-original.x,-original.y,-original.z,-original.w);
            var a=new AppliedCameraOrientation();var b=new AppliedCameraOrientation();a.admit(original,57,pitch);b.admit(negative,57,pitch);
            same(original,nativeRotation(57,pitch,a.addToEventRoll(0)));
            same(original,nativeRotation(57,pitch,b.addToEventRoll(0)));
        }
    }
    @Test void eventRollAdditionAndLaterAbsoluteOverrideAreAuthoritative() {
        var applied=new AppliedCameraOrientation();applied.admit(nativeRotation(20,30,40),20,30);
        float eventYaw=72,eventPitch=-15,eventRoll=5;
        eventRoll=applied.addToEventRoll(eventRoll);assertEquals(45,eventRoll,.00001);
        var snapshot=new Quaternionf();var afterOtherMods=nativeRotation(eventYaw,eventPitch,eventRoll);
        assertTrue(finish(applied,afterOtherMods,snapshot));same(afterOtherMods,snapshot);
        eventRoll=-19;afterOtherMods=nativeRotation(eventYaw,eventPitch,eventRoll);
        assertTrue(finish(applied,afterOtherMods,snapshot));same(nativeRotation(72,-15,-19),snapshot);
        assertEquals(72,eventYaw);assertEquals(-15,eventPitch);
    }
    private static final class CountingSnapshot extends Quaternionf {
        int copies;
        @Override public Quaternionf set(Quaternionfc source) { copies++;return super.set(source); }
    }
    @Test void finalSnapshotCopiesOnceWithoutAliasing() {
        var applied=new AppliedCameraOrientation();var snapshot=new CountingSnapshot();
        assertFalse(finish(applied,new Quaternionf(),snapshot));assertEquals(0,snapshot.copies);
        applied.admit(nativeRotation(1,2,3),1,2);var finalRotation=nativeRotation(4,5,6);var saved=new Quaternionf(finalRotation);
        assertTrue(finish(applied,finalRotation,snapshot));assertEquals(1,snapshot.copies);same(saved,snapshot);
        finalRotation.identity();same(saved,snapshot);
    }
    @Test void cachedRollDoesNotAccumulateAcrossEventInvocations() {
        var applied=new AppliedCameraOrientation();applied.admit(nativeRotation(70,40,-25),70,40);
        for(int i=0;i<10000;i++)assertEquals(-18,applied.addToEventRoll(7),.00001);
    }
    @Test void randomNativeRotationsRoundTrip() {
        var random=new Random(486761);var applied=new AppliedCameraOrientation();
        for(int i=0;i<10000;i++) {
            float yaw=random.nextFloat()*360-180,pitch=random.nextFloat()*180-90,roll=random.nextFloat()*360-180;
            var original=nativeRotation(yaw,pitch,roll);applied.beginSetup();applied.admit(original,yaw,pitch);
            same(original,nativeRotation(yaw,pitch,applied.addToEventRoll(0)));
        }
    }
    @Test void normalizedScaledAndSignFlippedQuaternionsKeepNativeAngles() {
        for(float pitch:new float[]{-90,-89.99f,-37,0,37,89.99f,90})for(float scale:new float[]{-.25f,.25f,-1,1,2,4}) {
            var unit=CameraTransforms.orientation(123,pitch,-61);
            var scaled=new Quaternionf(unit.x*scale,unit.y*scale,unit.z*scale,unit.w*scale);
            for(var source:new Quaternionf[]{scaled,new Quaternionf(scaled).normalize()}) {
                float yaw=CameraTransforms.yaw(source),decodedPitch=CameraTransforms.pitch(source);
                var applied=new AppliedCameraOrientation();applied.admit(source,yaw,decodedPitch);
                same(unit,nativeRotation(yaw,decodedPitch,applied.addToEventRoll(0)));
                assertEquals(pitch,decodedPitch,.00002);
            }
        }
    }
    @Test void randomCanonicalFrameAnglesIncludingNearPolesRoundTrip() {
        var random=new Random(166603);var applied=new AppliedCameraOrientation();
        for(int i=0;i<10000;i++) {
            float yaw=random.nextFloat()*360-180,roll=random.nextFloat()*360-180;
            float pitch=i%2==0 ? (random.nextBoolean()?1:-1)*(89.9f+random.nextFloat()*.1f) : random.nextFloat()*180-90;
            var original=CameraTransforms.orientation(yaw,pitch,roll);
            float decodedYaw=CameraTransforms.yaw(original),decodedPitch=CameraTransforms.pitch(original);
            applied.beginSetup();applied.admit(original,decodedYaw,decodedPitch);
            var finalRotation=nativeRotation(decodedYaw,decodedPitch,applied.addToEventRoll(0));
            var snapshot=new Quaternionf();assertTrue(finish(applied,finalRotation,snapshot));
            assertEquals(original,finalRotation);assertEquals(original,snapshot);
            same(original,finalRotation);
        }
    }
    @Test void canonicalFrameDerivedAnglesReconstructAtPoles() {
        for(float pitch:new float[]{-90,-89.99f,0,89.99f,90})for(float yaw:new float[]{-179,-45,0,45,179}) {
            var original=CameraTransforms.orientation(yaw,pitch,73);
            float actualYaw=CameraTransforms.yaw(original),actualPitch=CameraTransforms.pitch(original);
            var applied=new AppliedCameraOrientation();applied.admit(original,actualYaw,actualPitch);
            same(original,nativeRotation(actualYaw,actualPitch,applied.addToEventRoll(0)));
        }
    }
    @Test void untouchedEventRestoresExactQuaternionIncludingSignsAndPoles() {
        for(float pitch:new float[]{-90,-89.999f,0,89.999f,90})for(float roll:new float[]{-179.99f,-73,0,73,179.99f})
        for(float sign:new float[]{-1,1}) {
            var original=CameraTransforms.orientation(123,pitch,roll);
            original.set(original.x*sign,original.y*sign,original.z*sign,original.w*sign);
            float yaw=CameraTransforms.yaw(original),actualPitch=CameraTransforms.pitch(original);
            var applied=new AppliedCameraOrientation();applied.admit(original,yaw,actualPitch);
            var finalRotation=nativeRotation(yaw,actualPitch,applied.addToEventRoll(0));
            var snapshot=new CountingSnapshot();assertTrue(finish(applied,finalRotation,snapshot));
            assertEquals(original,finalRotation);assertEquals(original,new Quaternionf(snapshot));assertEquals(1,snapshot.copies);
        }
    }
    @Test void changedEventYawPitchOrRollKeepsItsExactFinalResult() {
        var original=CameraTransforms.orientation(32,89.999f,179.99f);
        float yaw=CameraTransforms.yaw(original),pitch=CameraTransforms.pitch(original);
        var applied=new AppliedCameraOrientation();applied.admit(original,yaw,pitch);
        float roll=applied.addToEventRoll(0);
        for(var angles:new float[][]{{yaw+1,pitch,roll},{yaw,pitch-1,roll},{yaw,pitch,roll-1},{yaw,pitch,-17}}) {
            var actual=nativeRotation(angles[0],angles[1],angles[2]);var expected=new Quaternionf(actual);
            var snapshot=new CountingSnapshot();assertTrue(finish(applied,actual,snapshot));
            assertEquals(expected,actual);assertEquals(expected,new Quaternionf(snapshot));assertEquals(1,snapshot.copies);
            assertNotEquals(original,actual);
        }
    }
    @Test void originalFrameMutationCannotChangeCachedAuthoredOrientation() {
        var original=CameraTransforms.orientation(12,90,174);var saved=new Quaternionf(original);
        float yaw=CameraTransforms.yaw(original),pitch=CameraTransforms.pitch(original);
        var applied=new AppliedCameraOrientation();applied.admit(original,yaw,pitch);original.identity();
        var actual=nativeRotation(yaw,pitch,applied.addToEventRoll(0));var snapshot=new Quaternionf();
        assertTrue(finish(applied,actual,snapshot));assertEquals(saved,actual);assertEquals(saved,snapshot);
    }

}

