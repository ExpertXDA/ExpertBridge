package dev.expertbridge.client;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.api.Avatars;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import org.joml.Vector3f;
import java.util.ArrayList;
/** Native Bridge submission pass; consumes the already posed PlayerModel without writing any bones. */
public final class ClientAvatarLayer extends RenderLayer<AvatarRenderState,PlayerModel> {
 private final net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer equipment;
 public ClientAvatarLayer(RenderLayerParent<AvatarRenderState,PlayerModel> parent,net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer equipment){super(parent);this.equipment=equipment;ClientAvatarPreview.equipmentRenderer(equipment);}
 @Override public void submit(PoseStack poses,SubmitNodeCollector collector,int light,AvatarRenderState state,float yaw,float pitch){
  Avatars.Profile profile=ClientAvatars.profile(state);if(profile==null||state.skin==null||state.isInvisible||state.isSpectator)return;
  if(profile.mode()==Avatars.Mode.NATIVE_APPEARANCE){ClientNativeAppearance.submit(getParentModel(),state,poses,collector,equipment,light);return;}
  var evaluated=ClientAvatarRuntime.frame(state);if(evaluated!=null){var view=ClientAvatarFirstPerson.worldView(state);var skin=evaluated.skin(view);var armor=new ClientAvatarFirstPerson.Mask(view,evaluated.body().hidden()).apply(evaluated.armor());ClientAvatarEquipment.submit(equipment,poses,collector,armor,evaluated.equipment(),ClientAvatarEquipment.Mode.FULL,skin.skin(),light,state.outlineColor);ClientAttachedText.submit(poses,collector,state,profile,evaluated);return;}
  PlayerModel model=getParentModel();var passes=new ArrayList<AvatarFrameSnapshot.Pass>();
  for(var pass:profile.passes()){
   ModelPart part=switch(pass.anchor()){case ROOT->null;case TORSO->model.body;case HEAD->model.head;case RIGHT_ARM->model.rightArm;case LEFT_ARM->model.leftArm;case RIGHT_LEG->model.rightLeg;case LEFT_LEG->model.leftLeg;};
   if(part!=null&&!part.visible)continue;
   PoseStack local=new PoseStack();model.root().translateAndRotate(local);if(part!=null)part.translateAndRotate(local);
   var vertices=new ArrayList<AvatarFrameSnapshot.Vertex>(pass.vertices().size());
   for(var v:pass.vertices()){
    Vector3f p=local.last().pose().transformPosition(new Vector3f(v.x(),v.y(),v.z()));
    Vector3f n=local.last().normal().transform(new Vector3f(v.nx(),v.ny(),v.nz())).normalize();
    // Posed coordinates may exceed profile-local bounds; frame uses a separate unrestricted finite vertex.
    vertices.add(new AvatarFrameSnapshot.Vertex(p.x,p.y,p.z,v.u(),v.v(),n.x,n.y,n.z,v.argb()));
   }
   passes.add(new AvatarFrameSnapshot.Pass(vertices));
  }
  AvatarFrameSnapshot frame=new AvatarFrameSnapshot(state.skin.body().texturePath(),passes,light,LivingEntityRenderer.getOverlayCoords(state,0));
  collector.submitCustomGeometry(poses,RenderTypes.entityCutoutNoCull(frame.skin()),(pose,consumer)->{
   for(var pass:frame.passes())for(var v:pass.vertices())consumer.addVertex(pose,v.x(),v.y(),v.z()).setColor(v.argb()).setUv(v.u(),v.v()).setOverlay(frame.overlay()).setLight(frame.light()).setNormal(pose,v.nx(),v.ny(),v.nz());
  });
 }
}
