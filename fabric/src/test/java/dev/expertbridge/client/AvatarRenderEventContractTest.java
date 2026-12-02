package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Pure callback contract; never starts the game or posts an actual loader event. */
class AvatarRenderEventContractTest {
 private interface Pre {boolean call(PoseStack stack);}
 private static ClientAvatarRenderEvents.Callbacks events(Pre pre,java.util.function.Consumer<PoseStack> post){return new ClientAvatarRenderEvents.Callbacks(){
  public boolean before(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){return pre.call(poses);}
  public void after(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){post.accept(poses);}
 };}
 private static void reset(){ClientAvatarRenderEvents.install(new ClientAvatarRenderEvents.Callbacks(){});}
 @Test void nativeOrderAndPoseArePreservedExactlyOnce(){
  var order=new ArrayList<String>();var pose=new PoseStack();pose.translate(1,2,3);var seen=new Matrix4f[1];
  var transform=new AvatarForegroundTransform(new ClientAvatarRoot.Root(0,0,0,31,.9375f),false,false);
  try{
   ClientAvatarRenderEvents.install(events(p->{assertSame(pose,p);order.add("pre");p.translate(0,4,0);seen[0]=new Matrix4f(p.last().pose());return false;},p->{assertEquals(seen[0],p.last().pose());order.add("post");}));
   ClientAvatarRenderEvents.submit(null,null,pose,null,null,()->transform.fromDispatcher(pose,Vec3.ZERO,()->{assertNotEquals(seen[0],pose.last().pose());order.add("geometry");}),()->{assertEquals(seen[0],pose.last().pose());order.add("entity");});
   assertEquals(List.of("pre","geometry","entity","post"),order);assertEquals(seen[0],pose.last().pose());
  }finally{reset();}
 }
 @Test void canceledPreSkipsGeometrySuperclassAndPost(){
  var order=new ArrayList<String>();try{ClientAvatarRenderEvents.install(events(p->{order.add("pre");return true;},p->order.add("post")));
   ClientAvatarRenderEvents.submit(null,null,new PoseStack(),null,null,()->order.add("geometry"),()->order.add("entity"));assertEquals(List.of("pre"),order);
  }finally{reset();}
 }
 @Test void exceptionsDoNotSynthesizePostOrRunLaterStages(){
  for(String failure:List.of("pre","geometry","entity")){
   var order=new ArrayList<String>();var error=new IllegalStateException(failure);
   try{ClientAvatarRenderEvents.install(events(p->{order.add("pre");if(failure.equals("pre"))throw error;return false;},p->order.add("post")));
    var actual=assertThrows(IllegalStateException.class,()->ClientAvatarRenderEvents.submit(null,null,new PoseStack(),null,null,()->{order.add("geometry");if(failure.equals("geometry"))throw error;},()->{order.add("entity");throw error;}));assertSame(error,actual);
    assertFalse(order.contains("post"));assertEquals(switch(failure){case "pre"->List.of("pre");case "geometry"->List.of("pre","geometry");default->List.of("pre","geometry","entity");},order);
   }finally{reset();}
  }
 }
 @Test void invisibleGeometryStillRetainsNormalEntityAndPostOrder(){
  var order=new ArrayList<String>();try{ClientAvatarRenderEvents.install(events(p->{order.add("pre");return false;},p->order.add("post")));
   ClientAvatarRenderEvents.submit(null,null,new PoseStack(),null,null,()->{},()->order.add("entity"));assertEquals(List.of("pre","entity","post"),order);
  }finally{reset();}
 }
 @Test void fabricDefaultHasNoEventSideEffects(){reset();var order=new ArrayList<String>();ClientAvatarRenderEvents.submit(null,null,new PoseStack(),null,null,()->order.add("geometry"),()->order.add("entity"));assertEquals(List.of("geometry","entity"),order);}
}
