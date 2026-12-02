package dev.expertbridge.client;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/** Pure camera math matching vanilla Camera.setRotation; independent of game/render state. */
public final class CameraTransforms {
    private CameraTransforms() {}
    public static Quaternionf orientation(float yaw,float pitch,float roll) {
        return new Quaternionf().rotationYXZ((float)Math.PI-(float)Math.toRadians(yaw),
                -(float)Math.toRadians(pitch),(float)Math.toRadians(roll));
    }
    /** Replace native yaw/pitch while retaining the local roll already applied by the loader.
     * Mutates the supplied quaternion, without invoking a camera setter or changing loader roll state. */
    public static Quaternionf reorientPreservingRoll(Quaternionf rotation,float oldYaw,float oldPitch,float yaw,float pitch) {
        float radians=(float)(Math.PI/180.0);
        var localRoll=new Quaternionf().rotationYXZ((float)Math.PI-oldYaw*radians,-oldPitch*radians,0)
                .conjugate().mul(rotation);
        return rotation.rotationYXZ((float)Math.PI-yaw*radians,-pitch*radians,0).mul(localRoll).normalize();
    }
    /** Forge Camera.setRotation(FFF) uses positive local-Z roll (NeoForge uses the opposite sign). */
    public static float forgeRoll(Quaternionfc rotation,float yaw,float pitch) {
        float radians=(float)(Math.PI/180.0);
        var localRoll=new Quaternionf().rotationYXZ((float)Math.PI-yaw*radians,-pitch*radians,0)
                .conjugate().mul(rotation);
        float degrees=(float)Math.toDegrees(2*Math.atan2(localRoll.z,localRoll.w));
        degrees%=360;if(degrees>=180)degrees-=360;if(degrees< -180)degrees+=360;
        return degrees;
    }
    /** Bone frames already carry the camera-facing basis. Zero local angles must be identity,
     * unlike an absolute vanilla camera whose zero-yaw basis contains a Y180 rotation. */
    public static Quaternionf localOrientation(float yaw,float pitch,float roll) {
        return new Quaternionf().rotationYXZ(-(float)Math.toRadians(yaw),
                -(float)Math.toRadians(pitch),(float)Math.toRadians(roll));
    }
    public static Quaternionf actorRotation(float yaw) {
        return new Quaternionf().rotationY(-(float)Math.toRadians(yaw));
    }
    public static Vector3f offset(double x,double y,double z,Vector3f scale,Quaternionf rotation) {
        return new Vector3f((float)x,(float)y,(float)z).mul(scale).rotate(rotation);
    }
    public static float yaw(Quaternionf rotation) {
        var forward=new Vector3f(0,0,-1).rotate(rotation);
        return (float)Math.toDegrees(Math.atan2(-forward.x,forward.z));
    }
    public static float pitch(Quaternionf rotation) {
        var forward=new Vector3f(0,0,-1).rotate(rotation);
        return (float)Math.toDegrees(Math.atan2(-forward.y,Math.hypot(forward.x,forward.z)));
    }
}
