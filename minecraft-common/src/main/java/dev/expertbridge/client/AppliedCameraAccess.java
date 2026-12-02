package dev.expertbridge.client;

/** Access to the authored orientation admitted by this camera's current setup call. */
public interface AppliedCameraAccess {
    AppliedCameraOrientation bridge$appliedCameraOrientation();
    void bridge$finishCameraAngles(org.joml.Quaternionf snapshot);
}
