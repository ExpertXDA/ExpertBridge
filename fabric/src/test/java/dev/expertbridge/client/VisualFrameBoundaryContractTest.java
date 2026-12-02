package dev.expertbridge.client;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

/** Compiled named Fabric contract only. Does not apply Mixin or launch Minecraft. */
class VisualFrameBoundaryContractTest {
 private static final String RUNTIME="dev/expertbridge/client/ClientAvatarRuntime";
 private static final String UPDATE="updateCamera(Lnet/minecraft/client/DeltaTracker;)V";
 private static final String SETUP="Lnet/minecraft/client/Camera;setup(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;ZZF)V";
 private static ClassNode read(String name)throws Exception {
  var node=new ClassNode();
  try(var in=VisualFrameBoundaryContractTest.class.getClassLoader().getResourceAsStream(name+".class")){
   assertNotNull(in,name);new ClassReader(in).accept(node,0);
  }return node;
 }
 private static Object value(AnnotationNode node,String key){
  if(node.values!=null)for(int i=0;i<node.values.size();i+=2)if(key.equals(node.values.get(i)))return node.values.get(i+1);
  return null;
 }
 private static List<AnnotationNode> annotations(MethodNode method){
  var result=new ArrayList<AnnotationNode>();if(method.visibleAnnotations!=null)result.addAll(method.visibleAnnotations);
  if(method.invisibleAnnotations!=null)result.addAll(method.invisibleAnnotations);return result;
 }
 @Test void soleBoundaryUsesRequiredBeforeCameraSetupNotRenderLevelHead()throws Exception {
  var node=read("dev/expertbridge/mixin/VisualFrameMixin");MethodNode boundary=null;int calls=0;
  for(var method:node.methods)for(var instruction:method.instructions)
   if(instruction instanceof MethodInsnNode call&&call.owner.equals(RUNTIME)&&call.name.equals("beginFrame")){
    assertEquals("()V",call.desc);calls++;boundary=method;
   }
  assertEquals(1,calls,"No second reset between camera and body");assertNotNull(boundary);
  assertEquals("(Lnet/minecraft/client/DeltaTracker;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",boundary.desc);
  var injects=annotations(boundary).stream().filter(a->a.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")).toList();
  assertEquals(1,injects.size());var inject=injects.getFirst();
  assertEquals(List.of(UPDATE),value(inject,"method"));assertEquals(1,value(inject,"require"));assertEquals(1,value(inject,"allow"));
  var ats=(List<?>)value(inject,"at");assertNotNull(ats);assertEquals(1,ats.size());var at=(AnnotationNode)ats.getFirst();
  assertEquals("INVOKE",value(at,"value"));assertEquals(SETUP,value(at,"target"));
  var shift=value(at,"shift");if(shift!=null)assertArrayEquals(new String[]{"Lorg/spongepowered/asm/mixin/injection/At$Shift;","NONE"},(String[])shift);
  var by=value(at,"by");assertTrue(by==null||Integer.valueOf(0).equals(by),"No displacement from before-call boundary");
 }
 @Test void actualNamedCameraUpdateHasExactlyOneMatchingSetupCall()throws Exception {
  var node=read("net/minecraft/client/renderer/GameRenderer");
  var methods=node.methods.stream().filter(m->m.name.equals("updateCamera")&&m.desc.equals("(Lnet/minecraft/client/DeltaTracker;)V")).toList();
  assertEquals(1,methods.size());int calls=0;
  for(var instruction:methods.getFirst().instructions)if(instruction instanceof MethodInsnNode call
    &&call.owner.equals("net/minecraft/client/Camera")&&call.name.equals("setup")
    &&call.desc.equals("(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;ZZF)V"))calls++;
  assertEquals(1,calls,"Actual mapped Minecraft target drift");
 }
}
