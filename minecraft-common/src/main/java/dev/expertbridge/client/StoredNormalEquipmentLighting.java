package dev.expertbridge.client;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import dev.expertbridge.mixin.RenderTypeLightingAccess;
import java.util.*;
/** HELD: no shader source, normals, vertices, material IDs, light values or glint changes. */
public final class StoredNormalEquipmentLighting {
 private StoredNormalEquipmentLighting(){}
 private static final int MAX_TYPES=256;
 private static final Map<RenderType,RenderType> TYPES=new LinkedHashMap<>(32,.75f,true){protected boolean removeEldestEntry(Map.Entry<RenderType,RenderType> e){return size()>MAX_TYPES;}};
 private static RenderPipeline base,decal;
 // Lifecycle reset is CPU-only. Mutable render maps remain confined to the render thread.
 private static final java.util.concurrent.atomic.AtomicLong INVALIDATIONS=new java.util.concurrent.atomic.AtomicLong();
 private static long appliedInvalidation;
 private static void refreshCache(){
  RenderSystem.assertOnRenderThread();long observed=INVALIDATIONS.get();
  if(observed!=appliedInvalidation){TYPES.clear();appliedInvalidation=observed;}
 }

 public static boolean available(){
  RenderSystem.assertOnRenderThread();refreshCache();try{
   // Exercise actual transformed accessors/setup constructor/type factory before ACK.
   RenderType normal=RenderTypes.armorCutoutNoCull(Identifier.fromNamespaceAndPath("minecraft","textures/entity/equipment/humanoid/iron.png"));
   RenderType trim=Sheets.armorTrimsSheet(false),decalTrim=Sheets.armorTrimsSheet(true);
   return selectedType(normal)!=normal&&selectedType(trim)!=trim&&selectedType(decalTrim)!=decalTrim;
  }catch(RuntimeException|LinkageError unsupported){TYPES.clear();return false;}
 }
 public static RenderType type(RenderType original,Model<?> model){
  if(!(model instanceof EquipmentLightingModel selected)||!selected.bridge$storedNormalLighting())return original;
  return selectedType(original);
 }
 private static RenderType selectedType(RenderType original){
  RenderSystem.assertOnRenderThread();refreshCache();RenderPipeline nativePipeline=original.pipeline();
  boolean isBase=nativePipeline==RenderPipelines.ARMOR_CUTOUT_NO_CULL,isDecal=nativePipeline==RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL;
  if(!isBase&&!isDecal)return original; // Native/custom extension unknown: do not rewrite it or glint.
  if(!nativePipeline.getShaderDefines().flags().contains("PER_FACE_LIGHTING"))return original;
  RenderType hit=TYPES.get(original);if(hit!=null)return hit;
  if(isBase&&base==null)base=copy(nativePipeline,"pipeline/equipment_stored_normal");
  if(isDecal&&decal==null)decal=copy(nativePipeline,"pipeline/equipment_stored_normal_decal");
  var setup=((RenderTypeLightingAccess)(Object)original).bridge$lightingState();
  var changed=((LightingSetupCopy)(Object)setup).bridge$withLightingPipeline(isBase?base:decal);
  RenderType result=RenderTypeLightingAccess.bridge$createLightingType("expertbridge_equipment_stored_normal",changed);TYPES.put(original,result);return result;
 }
 static RenderPipeline copy(RenderPipeline source,String id){
  var flags=new HashSet<>(source.getShaderDefines().flags());if(!flags.remove("PER_FACE_LIGHTING"))throw new IllegalArgumentException("Exact native per-face pipeline required");
  var defines=new ShaderDefines(source.getShaderDefines().values(),Set.copyOf(flags));
  var snippet=new RenderPipeline.Snippet(Optional.of(source.getVertexShader()),Optional.of(source.getFragmentShader()),Optional.of(defines),Optional.of(source.getSamplers()),Optional.of(source.getUniforms()),source.getBlendFunction(),Optional.of(source.getDepthTestFunction()),Optional.of(source.getPolygonMode()),Optional.of(source.isCull()),Optional.of(source.isWriteColor()),Optional.of(source.isWriteAlpha()),Optional.of(source.isWriteDepth()),Optional.of(source.getColorLogic()),Optional.of(source.getVertexFormat()),Optional.of(source.getVertexFormatMode()));
  var builder=RenderPipeline.builder(snippet).withLocation(Identifier.fromNamespaceAndPath("expertbridge",id)).withDepthBias(source.getDepthBiasScaleFactor(),source.getDepthBiasConstant());
  if(source.getBlendFunction().isEmpty())builder.withoutBlend();return builder.build();
 }
 /** Hook existing client cache teardown/reload boundary, not an unbounded texture registry. */
 public static void clear(){INVALIDATIONS.incrementAndGet();}
}
