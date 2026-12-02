package dev.expertbridge.client;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
/** Native deferred submission from frozen vertices, with source body/hair material distinction. */
public final class ClientAvatarSubmission {
 private ClientAvatarSubmission(){}
 public static void submit(AvatarFrameSnapshot frame,PoseStack poses,SubmitNodeCollector collector){
  for(var pass:frame.passes()){
   if(pass.vertices().isEmpty())continue;
   var type=switch(pass.material()){case SKIN_TRANSLUCENT->RenderTypes.entityTranslucent(frame.skin());case SKIN_CUTOUT->RenderTypes.entityCutoutNoCull(frame.skin());case SKIN_CUTOUT_CULLED->RenderTypes.entityCutout(frame.skin());case SKIN_SOLID->RenderTypes.entitySolid(frame.skin());};
   collector.submitCustomGeometry(poses,type,(pose,consumer)->{
    for(var v:pass.vertices())consumer.addVertex(pose,v.x(),v.y(),v.z()).setColor(v.argb()).setUv(v.u(),v.v()).setOverlay(frame.overlay()).setLight(frame.light()).setNormal(pose,v.nx(),v.ny(),v.nz());
   });
  }
 }
}
