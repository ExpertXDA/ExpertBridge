package dev.expertbridge.core;
import dev.expertbridge.api.Cameras;
import java.util.Objects;
/** A same-token input-policy mutation retires the token; new policy requires a new start. */
public final class CameraLocalLookPolicy {
 private CameraLocalLookPolicy(){}
 public static boolean same(Cameras.Pose before,Cameras.Pose after){return before.localLook()==null&&after.localLook()==null||Objects.equals(before.localLook(),after.localLook())&&Objects.equals(before.actor(),after.actor())&&before.perspective()==after.perspective();}
}
