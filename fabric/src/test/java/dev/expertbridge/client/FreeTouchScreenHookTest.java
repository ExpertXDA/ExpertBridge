package dev.expertbridge.client;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;
/** Mapped bytecode inspection only; never initializes Minecraft or native libraries. */
class FreeTouchScreenHookTest {
 static ClassNode read(String name)throws IOException{try(var in=FreeTouchScreenHookTest.class.getClassLoader().getResourceAsStream(name+".class")){assertNotNull(in,name);ClassNode node=new ClassNode();new ClassReader(in).accept(node,0);return node;}}
 @Test void registeredHeadHookTargetsActualMappedSetScreen()throws Exception{
  var minecraft=read("net/minecraft/client/Minecraft");assertTrue(minecraft.methods.stream().anyMatch(m->m.name.equals("setScreen")&&m.desc.equals("(Lnet/minecraft/client/gui/screens/Screen;)V")));
  var mixin=read("dev/expertbridge/mixin/FreeTouchScreenMixin");var hook=mixin.methods.stream().filter(m->m.name.equals("bridge$touchScreenOpening")).findFirst().orElseThrow();
  assertEquals("(Lnet/minecraft/client/gui/screens/Screen;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",hook.desc);
  assertTrue(hook.visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")&&a.values.toString().contains("setScreen")));
  assertTrue(java.util.stream.StreamSupport.stream(hook.instructions.spliterator(),false).anyMatch(n->n instanceof MethodInsnNode m&&m.owner.equals("dev/expertbridge/client/ClientAvatarFreeTouchInput")&&m.name.equals("screenOpening")));
  try(var in=getClass().getClassLoader().getResourceAsStream("expertbridge.mixins.json")){assertNotNull(in);assertTrue(new String(in.readAllBytes(),StandardCharsets.UTF_8).contains("\"FreeTouchScreenMixin\""));}
 }
 @Test void onlyPauseScreenTriggersWithdrawalAndHookDoesNotCancelMenu()throws Exception{
  var input=read("dev/expertbridge/client/ClientAvatarFreeTouchInput");var method=input.methods.stream().filter(m->m.name.equals("screenOpening")).findFirst().orElseThrow();
  assertTrue(java.util.stream.StreamSupport.stream(method.instructions.spliterator(),false).anyMatch(n->n instanceof TypeInsnNode t&&t.getOpcode()==Opcodes.INSTANCEOF&&t.desc.equals("net/minecraft/client/gui/screens/PauseScreen")));
  var hook=read("dev/expertbridge/mixin/FreeTouchScreenMixin");for(var m:hook.methods)assertFalse(java.util.stream.StreamSupport.stream(m.instructions.spliterator(),false).anyMatch(n->n instanceof MethodInsnNode i&&i.name.equals("cancel")));
 }
}
