package dev.expertbridge.client;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;
/** Required production hook signatures inspected against each actual mapped loader. No game launch. */
class CameraLocalLookContractTest {
 ClassNode read(String name)throws Exception{var n=new ClassNode();try(var in=getClass().getClassLoader().getResourceAsStream(name+".class")){assertNotNull(in,name);new ClassReader(in).accept(n,0);}return n;}
 @Test void requiredMappedMouseAndOptionsTargetsExist()throws Exception{
  var mouse=read("net/minecraft/client/MouseHandler");assertTrue(mouse.fields.stream().anyMatch(f->f.name.equals("accumulatedDX")&&f.desc.equals("D")));assertTrue(mouse.fields.stream().anyMatch(f->f.name.equals("accumulatedDY")&&f.desc.equals("D")));assertTrue(mouse.methods.stream().anyMatch(m->m.name.equals("turnPlayer")&&m.desc.equals("(D)V")));
  var options=read("net/minecraft/client/Options");assertTrue(options.methods.stream().anyMatch(m->m.name.equals("setCameraType")&&m.desc.equals("(Lnet/minecraft/client/CameraType;)V")));
 }
 @Test void discardHookOnlyWritesRawTurnAccumulators()throws Exception{
  var node=read("dev/expertbridge/mixin/MouseMixin");assertTrue(node.interfaces.contains("dev/expertbridge/client/CameraPointerBuffer"));var method=node.methods.stream().filter(m->m.name.equals("expertbridge$discardCameraPointer")).findFirst().orElseThrow();int fields=0;for(var instruction:method.instructions){if(instruction instanceof FieldInsnNode f){assertEquals(Opcodes.PUTFIELD,f.getOpcode());assertTrue(f.name.equals("accumulatedDX")||f.name.equals("accumulatedDY"));fields++;}assertFalse(instruction instanceof MethodInsnNode,"No OS or global input calls");}assertEquals(2,fields);
 }
 @Test void perspectiveHookOnlyCallsOwnedCameraTransition()throws Exception{var n=read("dev/expertbridge/mixin/CameraPerspectiveInputMixin");int transition=0;for(var m:n.methods)for(var instruction:m.instructions)if(instruction instanceof MethodInsnNode c&&c.owner.equals("dev/expertbridge/client/ClientCameras")){assertEquals("perspectiveChanged",c.name);assertEquals("(Z)V",c.desc);transition++;}assertEquals(1,transition);}
}
