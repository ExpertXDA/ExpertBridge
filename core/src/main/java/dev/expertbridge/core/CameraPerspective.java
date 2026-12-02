package dev.expertbridge.core;
import dev.expertbridge.api.Cameras;
/** Shared frame/input scope decision. Does not grant orbit, pointer capture or held authority. */
public final class CameraPerspective {
 private CameraPerspective(){}
 public static boolean active(Cameras.Pose pose,boolean firstPerson){return firstPerson||pose.perspective()==Cameras.Perspective.ALL;}
}
