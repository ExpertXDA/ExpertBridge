package dev.expertbridge.client;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.client.renderer.RenderPipelines;import java.util.*;
class StoredNormalEquipmentPipelineTest {
 @Test void lifecycleInvalidationDoesNotRequireOrSpoofRenderThread()throws Exception{
  var field=StoredNormalEquipmentLighting.class.getDeclaredField("INVALIDATIONS");field.setAccessible(true);
  var epoch=(java.util.concurrent.atomic.AtomicLong)field.get(null);long before=epoch.get();
  var failure=new java.util.concurrent.atomic.AtomicReference<Throwable>();
  Thread worker=new Thread(()->{try{for(int i=0;i<100;i++)StoredNormalEquipmentLighting.clear();}catch(Throwable e){failure.set(e);}},"lighting-cpu-reset-test");
  worker.start();worker.join(1000);assertFalse(worker.isAlive(),"bounded CPU reset worker");assertNull(failure.get());assertEquals(before+100,epoch.get());
  // Does not assign a RenderSystem thread or invoke cache drain/render APIs.
 }

 @Test void bothActualNativePipelinesPreserveAllNonlightingFields(){
  int n=0;for(var p:List.of(RenderPipelines.ARMOR_CUTOUT_NO_CULL,RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL)){
   var q=StoredNormalEquipmentLighting.copy(p,"pipeline/test_equipment_"+(n++));var flags=new HashSet<>(p.getShaderDefines().flags());assertTrue(flags.remove("PER_FACE_LIGHTING"));assertEquals(flags,q.getShaderDefines().flags());assertEquals(p.getShaderDefines().values(),q.getShaderDefines().values());
   assertEquals(p.getVertexShader(),q.getVertexShader());assertEquals(p.getFragmentShader(),q.getFragmentShader());assertEquals(p.getSamplers(),q.getSamplers());assertEquals(p.getUniforms(),q.getUniforms());assertEquals(p.getBlendFunction(),q.getBlendFunction());assertEquals(p.getDepthTestFunction(),q.getDepthTestFunction());assertEquals(p.getPolygonMode(),q.getPolygonMode());assertEquals(p.isCull(),q.isCull());assertEquals(p.isWriteColor(),q.isWriteColor());assertEquals(p.isWriteAlpha(),q.isWriteAlpha());assertEquals(p.isWriteDepth(),q.isWriteDepth());assertEquals(p.getColorLogic(),q.getColorLogic());assertEquals(p.getVertexFormat(),q.getVertexFormat());assertEquals(p.getVertexFormatMode(),q.getVertexFormatMode());assertEquals(p.getDepthBiasScaleFactor(),q.getDepthBiasScaleFactor());assertEquals(p.getDepthBiasConstant(),q.getDepthBiasConstant());assertNotEquals(p.getLocation(),q.getLocation());assertNotEquals(p.getSortKey(),q.getSortKey());
  }
 }
}
