package dev.expertbridge.client;
import dev.expertbridge.api.Cameras;import java.util.UUID;import org.joml.*;
/** Per-setup proof that this exact lease revision supplied a camera frame. No clock or renderer mutation. */
public final class CameraNameplateFrame {
 private UUID token;private long revision;
 public void clear(){token=null;revision=0;}
 public void applied(UUID token,long revision){this.token=token;this.revision=revision;}
 public boolean matches(UUID current,long currentRevision){return token!=null&&token.equals(current)&&revision==currentRevision;}
 public Quaternionfc facing(UUID current,long currentRevision,Cameras.NameplateAlignment alignment,boolean firstPerson,Quaternionfc finalFacing){
  if(!firstPerson||alignment!=Cameras.NameplateAlignment.VIEW_ROLL_ALIGNED||!matches(current,currentRevision))return finalFacing;
  return CameraNameplateFacing.withoutViewRoll(finalFacing);
 }
}
