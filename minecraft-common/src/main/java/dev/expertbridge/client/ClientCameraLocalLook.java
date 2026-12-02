package dev.expertbridge.client;
import dev.expertbridge.api.Cameras;
import java.util.*;
import org.joml.Quaternionf;
/** Pure, token-local camera offset. Never reads or writes entity/input/network state. */
public final class ClientCameraLocalLook {
 private UUID token;private Cameras.LocalLook policy;private float yaw,pitch;
 public void reset(){token=null;policy=null;yaw=pitch=0;}
 public void bind(UUID id,Cameras.LocalLook value){Objects.requireNonNull(id);Objects.requireNonNull(value);if(!id.equals(token)){reset();token=id;policy=value;}else if(!value.equals(policy))throw new IllegalArgumentException("Local look policy changed");}
 public boolean inputActive(boolean firstPerson){return policy!=null&&(firstPerson||policy.inputPerspective()==Cameras.Perspective.ALL);}
 public boolean mouse(boolean firstPerson,double dx,double dy){if(!inputActive(firstPerson))return false;if(Double.isFinite(dx)&&Double.isFinite(dy)){yaw=Math.clamp(yaw+(float)dx*policy.sensitivity(),policy.minimumYaw(),policy.maximumYaw());pitch=Math.clamp(pitch+(float)dy*policy.sensitivity(),policy.minimumPitch(),policy.maximumPitch());}return true;}
 public Quaternionf orientation(Quaternionf basis){return new Quaternionf(basis).rotateY(-yaw*0.017453292f).rotateX(-pitch*0.017453292f);}
 public float yaw(){return yaw;}public float pitch(){return pitch;}
}
