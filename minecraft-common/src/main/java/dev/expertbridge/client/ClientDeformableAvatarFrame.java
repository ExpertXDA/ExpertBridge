package dev.expertbridge.client;
import dev.expertbridge.avatar.mesh.MeshBuffer;
import dev.expertbridge.avatar.contact.SurfaceSnapshot;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.Identifier;
import java.util.*;
/** Unified completed evaluation, not a second timeline. Profile evaluator + native equipment + ray
 * surface all share one frozen final pose. Full replacement admission remains separately gated. */
public final class ClientDeformableAvatarFrame {
 private final ImportedHumanoidProfile.BodyFrame body;
 private final ClientAvatarEquipment.ArmorPose armor;
 private final ClientAvatarEquipment.Equipment equipment;
 private final SurfaceSnapshot surface;
 private final Identifier skin;
 private final int light;
 private final long generation;
 private final AvatarForegroundTransform transform;
 /** Compatibility constructor: replacement overlay is source-fixed; the old overlay argument is ignored. */
 public ClientDeformableAvatarFrame(ImportedHumanoidProfile.BodyFrame body,AvatarRenderState state,int light,int overlay,long generation,int surfaceBudget){
  this(body,state,light,generation,surfaceBudget,new AvatarForegroundTransform(new ClientAvatarRoot.Root(state.x,state.y,state.z,state.bodyRot,state.scale*.9375f),state.isCrouching,false));
 }
 public ClientDeformableAvatarFrame(ImportedHumanoidProfile.BodyFrame body,AvatarRenderState state,int light,long generation,int surfaceBudget,AvatarForegroundTransform transform){this(body,state,light,generation,surfaceBudget,transform,false);}
 public ClientDeformableAvatarFrame(ImportedHumanoidProfile.BodyFrame body,AvatarRenderState state,int light,long generation,int surfaceBudget,AvatarForegroundTransform transform,boolean storedNormalLighting){
  this.transform=Objects.requireNonNull(transform);
  this.body=Objects.requireNonNull(body);this.skin=Objects.requireNonNull(state.skin).body().texturePath();this.light=light;this.generation=generation;
  if(generation<0)throw new IllegalArgumentException("Frame generation");
  this.armor=new ClientAvatarEquipment.ArmorPose(body.pose(),body.hidden(),body.rightBreast(),body.leftBreast(),!body.hidden().contains("root"));
  this.equipment=new ClientAvatarEquipment.Equipment(state,storedNormalLighting);
  SurfaceSnapshot surface=new SurfaceSnapshot(surfaceBudget);surface.append(body.body());this.surface=surface.freeze();
 }
 /** Source AvatarRenderer and SharedHeadRig always pass DEFAULT_UV, even while hurt. */
 public static int sourceOverlay(){return net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;}
 public AvatarForegroundTransform transform(){return transform;}
 public long generation(){return generation;}
 public SurfaceSnapshot surface(){return surface;}
 public ImportedHumanoidProfile.BodyFrame body(){return body;}
 public ClientAvatarEquipment.ArmorPose armor(){return armor;}
 public ClientAvatarEquipment.Equipment equipment(){return equipment;}
 public AvatarFrameSnapshot skin(ClientAvatarFirstPerson.View view){return skin(body,skin,light,view);}
 static AvatarFrameSnapshot skin(ImportedHumanoidProfile.BodyFrame body,Identifier skin,int light,ClientAvatarFirstPerson.View view){
  MeshBuffer mesh=switch(view){case WORLD->body.body();case BODY->body.firstPersonBody();case LEFT_ARM->body.leftArm();case RIGHT_ARM->body.rightArm();};
  List<AvatarFrameSnapshot.Pass> passes=new ArrayList<>();passes.add(pass(mesh,AvatarFrameSnapshot.Material.SKIN_TRANSLUCENT));if(view==ClientAvatarFirstPerson.View.WORLD&&!body.hair().vertices().isEmpty())passes.add(pass(body.hair(),AvatarFrameSnapshot.Material.SKIN_CUTOUT_CULLED));
  return new AvatarFrameSnapshot(skin,passes,light,sourceOverlay());
 }
 public ClientAvatarFirstPerson.Frame firstPerson(ClientAvatarFirstPerson.View view){return new ClientAvatarFirstPerson.Frame(skin(view),armor,equipment,new ClientAvatarFirstPerson.Mask(view,body.hidden()),generation);}
 private static AvatarFrameSnapshot.Pass pass(MeshBuffer buffer,AvatarFrameSnapshot.Material material){var vertices=new ArrayList<AvatarFrameSnapshot.Vertex>(buffer.vertices().size());for(var v:buffer.vertices())vertices.add(new AvatarFrameSnapshot.Vertex(v.x(),v.y(),v.z(),v.u(),v.v(),v.nx(),v.ny(),v.nz(),v.argb()));return new AvatarFrameSnapshot.Pass(vertices,material);}
}
