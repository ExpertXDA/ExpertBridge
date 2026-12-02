package dev.expertbridge.client;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/** Per-camera, per-setup state. No lease evaluation, animation sampling or clock of its own. */
public final class AppliedCameraOrientation {
    private boolean admitted;
    private float forgeRoll;
    private final Quaternionf authored=new Quaternionf();
    private final Quaternionf expectedEventResult=new Quaternionf();

    public void beginSetup() {
        admitted=false;forgeRoll=0;authored.identity();expectedEventResult.identity();
    }
    public void admit(Quaternionfc rotation,float yaw,float pitch) {
        forgeRoll=CameraTransforms.forgeRoll(rotation,yaw,pitch);
        authored.set(rotation);
        // Exact Forge61.2.4 setter arithmetic, including the factory's zero roll seed.
        float radians=(float)(Math.PI/180.0);
        expectedEventResult.rotationYXZ((float)Math.PI-yaw*radians,-pitch*radians,(0.0f+forgeRoll)*radians);
        admitted=true;
    }
    public boolean admitted() { return admitted; }
    public float addToEventRoll(float eventRoll) { return admitted ? eventRoll+forgeRoll : eventRoll; }
    /** Preserve the exact authored quaternion only when Forge's final setter result is unchanged.
     * A different final event result belongs to other listeners and remains authoritative. */
    public boolean finishEvent(Quaternionf rotation,Vector3f forwards,Vector3f up,Vector3f left,Quaternionf snapshot) {
        if(!admitted)return false;
        if(expectedEventResult.equals(rotation)) {
            rotation.set(authored);
            forwards.set(0,0,-1).rotate(rotation);up.set(0,1,0).rotate(rotation);left.set(-1,0,0).rotate(rotation);
        }
        snapshot.set(rotation);return true;
    }
}
