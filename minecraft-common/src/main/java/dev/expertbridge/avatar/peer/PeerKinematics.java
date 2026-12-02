package dev.expertbridge.avatar.peer;
import dev.expertbridge.avatar.mesh.RigPoseAssembler;
import dev.expertbridge.avatar.model.*;
import java.util.*;
import org.joml.Matrix4f;
/** Original AvatarKinematics default-shape shoulder, from canonical rig assembly, no probe renderer. */
public final class PeerKinematics {
 private PeerKinematics(){}
 public static Matrix4f shoulder(Map<String,BoneTransform> pose,boolean slim,boolean left){return new Matrix4f(new RigPoseAssembler(slim).assemble(pose,RootPivot.CENTER,0,0,0,new ModelShapeData()).neutralShoulder(left).getPositionMatrix());}
}
