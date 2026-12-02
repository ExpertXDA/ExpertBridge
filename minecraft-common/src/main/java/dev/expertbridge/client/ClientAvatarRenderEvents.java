package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import java.util.Objects;

/** Loader-native living event boundary for the admitted replacement only. Fabric is a no-op;
 * platform startup installs exact official callbacks. Avatar/player wrapper events remain native. */
public final class ClientAvatarRenderEvents {
 private ClientAvatarRenderEvents(){}
 public interface Callbacks {
  default boolean before(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){return false;}
  default void after(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){}
 }
 private static volatile Callbacks callbacks=new Callbacks(){};
 public static void install(Callbacks value){callbacks=Objects.requireNonNull(value);}
 public static void submit(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera,Runnable geometry,Runnable entity){
  var events=callbacks;
  if(events.before(renderer,state,poses,collector,camera))return;
  geometry.run();entity.run();
  // Like native submit, post is not a finally action: no post after cancellation or exception.
  events.after(renderer,state,poses,collector,camera);
 }
}
