package dev.expertbridge.client;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import static org.junit.jupiter.api.Assertions.*;

/** Executes the actual compiled background adapter with only its native endpoints replaced
 * by counters. Does not initialize Minecraft, native graphics, or a window. */
public class SceneOverlayBackgroundContractTest {
    private static final String REMOTE="dev/expertbridge/client/RemoteUiScreen";
    private static final String SCREEN="net/minecraft/client/gui/screens/Screen";
    private static final String BACKGROUND="(Lnet/minecraft/client/gui/GuiGraphics;IIF)V";
    private static final AtomicInteger SERIAL=new AtomicInteger();
    public static class FakeGui {public int subtitles;public void renderDeferredSubtitles(){subtitles++;}}
    public static class FakeMinecraft {public FakeGui gui=new FakeGui();}
    public static class FakeScreen {
        public FakeMinecraft minecraft=new FakeMinecraft();public Object sceneOverlay;public int backgrounds;
        public boolean opaque;
        public boolean opaqueGlassBackdrop(){return opaque;}
        public void renderBackground(Object graphics,int x,int y,float partial){backgrounds++;minecraft.gui.renderDeferredSubtitles();}
    }
    private static byte[] bytes(String type)throws IOException{
        try(var in=SceneOverlayBackgroundContractTest.class.getClassLoader().getResourceAsStream(type+".class")){
            assertNotNull(in,type);return in.readAllBytes();
        }
    }
    private record Call(int opcode,String owner,String name,String descriptor){}
    private static List<Call> calls(String type,String method)throws IOException{
        var calls=new ArrayList<Call>();
        new ClassReader(bytes(type)).accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] errors){
                return name.equals(method)?new MethodVisitor(Opcodes.ASM9){
                    @Override public void visitMethodInsn(int op,String owner,String name,String desc,boolean itf){calls.add(new Call(op,owner,name,desc));}
                }:null;
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return calls;
    }
    private static FakeScreen adapter()throws Throwable{
        String generated="dev/expertbridge/client/BackgroundAdapterProbe"+SERIAL.incrementAndGet();
        var mapping=Map.of(REMOTE,generated,SCREEN,Type.getInternalName(FakeScreen.class),
                "net/minecraft/client/Minecraft",Type.getInternalName(FakeMinecraft.class),
                "net/minecraft/client/gui/Gui",Type.getInternalName(FakeGui.class),
                "net/minecraft/client/gui/GuiGraphics","java/lang/Object",
                "dev/expertbridge/client/SceneOverlayController","java/lang/Object");
        java.util.function.UnaryOperator<String> descriptor=d->{for(var e:mapping.entrySet())d=d.replace("L"+e.getKey()+";","L"+e.getValue()+";");return d;};
        var writer=new ClassWriter(ClassWriter.COMPUTE_FRAMES|ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21,Opcodes.ACC_PUBLIC,generated,null,Type.getInternalName(FakeScreen.class),null);
        writer.visitField(Opcodes.ACC_PUBLIC,"sceneOverlay","Ljava/lang/Object;",null,null).visitEnd();
        var ctor=writer.visitMethod(Opcodes.ACC_PUBLIC,"<init>","()V",null,null);ctor.visitCode();ctor.visitVarInsn(Opcodes.ALOAD,0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL,Type.getInternalName(FakeScreen.class),"<init>","()V",false);ctor.visitInsn(Opcodes.RETURN);ctor.visitMaxs(0,0);ctor.visitEnd();
        boolean[] found={false};
        new ClassReader(bytes(REMOTE)).accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] errors){
                if(!name.equals("renderBackground")||!desc.equals(BACKGROUND))return null;
                found[0]=true;
                return new MethodVisitor(Opcodes.ASM9,writer.visitMethod(Opcodes.ACC_PUBLIC,name,descriptor.apply(desc),null,null)){
                    @Override public void visitFieldInsn(int op,String owner,String name,String desc){super.visitFieldInsn(op,mapping.getOrDefault(owner,owner),name,descriptor.apply(desc));}
                    @Override public void visitMethodInsn(int op,String owner,String name,String desc,boolean itf){super.visitMethodInsn(op,mapping.getOrDefault(owner,owner),name,descriptor.apply(desc),itf);}
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        // Without an override, virtual dispatch falls through to the native Screen endpoint.
        if(!found[0])return new FakeScreen();
        writer.visitEnd();return (FakeScreen)MethodHandles.lookup().defineClass(writer.toByteArray()).getConstructor().newInstance();
    }
    private static void overlay(FakeScreen screen,boolean active)throws Exception{screen.getClass().getField("sceneOverlay").set(screen,active?new Object():null);}
    @Test void sourceSceneOverlayHasNoBlurOrMenuBackdropButRetainsSubtitles()throws Throwable{
        var screen=adapter();overlay(screen,true);screen.renderBackground(null,12,34,.5f);
        assertEquals(0,screen.backgrounds);assertEquals(1,screen.minecraft.gui.subtitles);
    }
    @Test void normalStyledAndGenericWindowsKeepExactlyOneNativeBackground()throws Throwable{
        var screen=adapter();overlay(screen,false);screen.renderBackground(null,12,34,.5f);
        assertEquals(1,screen.backgrounds);assertEquals(1,screen.minecraft.gui.subtitles);
    }
    @Test void opaqueGlassSkipsNativeBlurAndRetainsAccessibilitySubtitles()throws Throwable{
        var screen=adapter();screen.opaque=true;screen.renderBackground(null,12,34,.5f);
        assertEquals(0,screen.backgrounds);assertEquals(1,screen.minecraft.gui.subtitles);
    }
    @Test void repeatedUpdatesAndReturnToOrdinaryWindowKeepTheCorrectBoundary()throws Throwable{
        var screen=adapter();overlay(screen,true);
        for(int i=0;i<4;i++)screen.renderBackground(null,0,0,0);
        assertEquals(0,screen.backgrounds);assertEquals(4,screen.minecraft.gui.subtitles);
        overlay(screen,false);screen.renderBackground(null,0,0,0);
        assertEquals(1,screen.backgrounds);assertEquals(5,screen.minecraft.gui.subtitles);
    }
    @Test void actualVanillaPipelineCallsBackgroundBeforeCustomRendering()throws Exception{
        var nativeCalls=calls(SCREEN,"renderWithTooltipAndSubtitles");
        int background=-1,render=-1;
        for(int i=0;i<nativeCalls.size();i++){if(nativeCalls.get(i).name.equals("renderBackground"))background=i;if(nativeCalls.get(i).name.equals("render"))render=i;}
        assertTrue(background>=0&&render>background,"render() cannot undo inherited blur");
        var adapterCalls=calls(REMOTE,"renderBackground");
        assertEquals(1,adapterCalls.stream().filter(c->c.owner.equals(SCREEN)&&c.name.equals("renderBackground")&&c.opcode==Opcodes.INVOKESPECIAL).count());
        assertEquals(1,adapterCalls.stream().filter(c->c.name.equals("renderDeferredSubtitles")).count());
        assertFalse(adapterCalls.stream().anyMatch(c->c.name.equals("renderBlurredBackground")||c.name.equals("renderMenuBackground")));
    }
    @Test void originalModalKeyBoundaryIsUnchangedNoPerspectiveOrMovementPassthrough()throws Exception{
        var key=calls(REMOTE,"keyPressed");
        assertTrue(key.stream().anyMatch(c->c.owner.equals("dev/expertbridge/client/SceneOverlayController")&&c.name.equals("closeKey")));
        assertTrue(key.stream().anyMatch(c->c.owner.equals(SCREEN)&&c.name.equals("keyPressed")));
        assertFalse(key.stream().anyMatch(c->c.name.equals("setCameraType")||c.name.equals("handleKeybinds")||c.owner.equals("net/minecraft/client/KeyMapping")));
        var bad=new ArrayList<String>();
        new ClassReader(bytes(REMOTE)).accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] errors){return new MethodVisitor(Opcodes.ASM9){
                @Override public void visitFieldInsn(int op,String owner,String field,String desc){if(field.equals("passEvents")||field.equals("keyTogglePerspective"))bad.add(name+":"+field);}
            };}
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        assertEquals(List.of(),bad,"No hardcoded/remapped perspective override or modal pass-through: source did not support it");
    }
}
