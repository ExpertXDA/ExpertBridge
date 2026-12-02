package dev.expertbridge.client;

import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import static org.junit.jupiter.api.Assertions.*;

/** Mapped-bytecode contract checks only, not native rendering or Mixin transformation execution. */
class AvatarNativeHandRoutesTest {
    private static final String DISPATCHER = "net/minecraft/client/renderer/entity/EntityRenderDispatcher";
    private static final String LOOKUP = "(Lnet/minecraft/client/player/AbstractClientPlayer;)Lnet/minecraft/client/renderer/entity/player/AvatarRenderer;";
    private record Call(String owner, String name, String descriptor) {}
    private static Map<String, List<Call>> calls(String type) throws IOException {
        var result = new HashMap<String, List<Call>>();
        try (var in = AvatarNativeHandRoutesTest.class.getClassLoader().getResourceAsStream(type + ".class")) {
            assertNotNull(in);
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    var list = result.computeIfAbsent(name, key -> new ArrayList<>());
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                            list.add(new Call(owner, name, descriptor));
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return result;
    }
    @Test void nativeEmptyHandAndBothMapPathsReachExactlyTheTwoRedirectedLookups() throws Exception {
        var methods = calls("net/minecraft/client/renderer/ItemInHandRenderer");
        var lookup = new Call(DISPATCHER, "getPlayerRenderer", LOOKUP);
        for (String method : List.of("renderPlayerArm", "renderMapHand")) {
            assertEquals(1, Collections.frequency(methods.get(method), lookup));
            assertTrue(methods.get(method).stream().anyMatch(c -> c.name.equals("renderRightHand")));
            assertTrue(methods.get(method).stream().anyMatch(c -> c.name.equals("renderLeftHand")));
            assertTrue(methods.get(method).stream().anyMatch(c -> c.name.equals("getSkin")), "Texture must still come from the original player");
        }
        assertTrue(methods.get("renderOneHandedMap").stream().anyMatch(c -> c.name.equals("renderPlayerArm")));
        assertEquals(2, methods.get("renderTwoHandedMap").stream().filter(c -> c.name.equals("renderMapHand")).count());
        for (String name : List.of("renderPlayerArm", "renderOneHandedMap", "renderTwoHandedMap"))
            assertTrue(methods.get("renderArmWithItem").stream().anyMatch(c -> c.name.equals(name)));
    }
    @Test void mixinRedirectIsLimitedToNativeHandAndMapRendererSelection() throws Exception {
        var targets = new HashSet<String>();var at = new ArrayList<String>();int[] require = {0};
        try (var in = getClass().getClassLoader().getResourceAsStream("dev/expertbridge/mixin/AvatarHandSubmissionMixin.class")) {
            assertNotNull(in);
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                            if (!descriptor.equals("Lorg/spongepowered/asm/mixin/injection/Redirect;")) return null;
                            return new AnnotationVisitor(Opcodes.ASM9) {
                                @Override public void visit(String name, Object value) {if (name.equals("require")) require[0] = (Integer)value;}
                                @Override public AnnotationVisitor visitArray(String name) {
                                    if (!name.equals("method")) return null;
                                    return new AnnotationVisitor(Opcodes.ASM9) {@Override public void visit(String name, Object value) {targets.add((String)value);}};
                                }
                                @Override public AnnotationVisitor visitAnnotation(String name, String descriptor) {
                                    return new AnnotationVisitor(Opcodes.ASM9) {@Override public void visit(String name, Object value) {if (name.equals("target")) at.add((String)value);}};
                                }
                            };
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        assertEquals(Set.of("renderPlayerArm", "renderMapHand"), targets);assertEquals(2, require[0]);
        assertEquals(List.of("L" + DISPATCHER + ";getPlayerRenderer" + LOOKUP), at);
        var mixin = calls("dev/expertbridge/mixin/AvatarHandSubmissionMixin");
        assertTrue(mixin.get("bridge$effectiveNativeHand").stream().anyMatch(c -> c.owner.equals("dev/expertbridge/client/ClientAvatarArmStyle") && c.name.equals("handRenderer")));
    }
    @Test void cacheIdentityIncludesEffectiveWidthEvenWithinOneFrame() throws Exception {
        var type = Class.forName("dev.expertbridge.client.ClientAvatarFreeTouchInput$PickKey");
        var ctor = type.getDeclaredConstructors()[0];ctor.setAccessible(true);UUID token = UUID.randomUUID();
        Object[] values = {1L, token, 1L, null, 0F, 0F, 0F, false, false, null, null};
        var classic = ctor.newInstance(values);values[8] = true;var slim = ctor.newInstance(values);
        assertNotEquals(classic, slim);assertEquals(slim, ctor.newInstance(values));
    }
    @Test void pickingBothPeerActorsAndDrawingCallTheSameResolver() throws Exception {
        var picker = calls("dev/expertbridge/client/ClientAvatarFreeTouchInput").get("hit");
        assertEquals(1, picker.stream().filter(c -> c.owner.equals("dev/expertbridge/client/ClientAvatarArmStyle") && c.name.equals("slim")).count());
        assertFalse(picker.stream().anyMatch(c -> c.owner.equals("net/minecraft/world/entity/player/PlayerSkin") && c.name.equals("model")));
        var peer = calls("dev/expertbridge/client/ClientAvatarPeerControl").get("apply");
        assertEquals(1, peer.stream().filter(c -> c.owner.equals("dev/expertbridge/client/ClientAvatarArmStyle") && c.name.equals("slim")).count());
        var frame = calls("dev/expertbridge/client/ClientAvatarPeerControl").get("programFrame");
        assertEquals(2, frame.stream().filter(c -> c.owner.equals("dev/expertbridge/client/ClientAvatarArmStyle") && c.name.equals("slim")).count());
        assertFalse(frame.stream().anyMatch(c -> c.owner.equals("net/minecraft/world/entity/player/PlayerSkin") && c.name.equals("model")));
        assertFalse(peer.stream().anyMatch(c -> c.owner.equals("net/minecraft/world/entity/player/PlayerSkin") && c.name.equals("model")));
        var body = calls("dev/expertbridge/client/ClientAvatarRuntime").get("extract");
        assertTrue(body.stream().anyMatch(c -> c.owner.equals("dev/expertbridge/client/ClientAvatarArmStyle") && c.name.equals("slim")));
        var hands = calls("dev/expertbridge/client/ClientAvatarArmStyle").get("handRenderer");
        assertTrue(hands.stream().anyMatch(c -> c.owner.equals("dev/expertbridge/client/ClientAvatars") && c.name.equals("profile") && c.descriptor.startsWith("(Lnet/minecraft/world/entity/LivingEntity;")));
        assertTrue(hands.stream().anyMatch(c -> c.owner.equals(DISPATCHER) && c.name.equals("getRenderer") && c.descriptor.startsWith("(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;")));
    }
}
