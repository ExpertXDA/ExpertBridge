package dev.expertbridge.client;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.Visuals.Bone;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;

class FirstPersonArmMeshesTest {
    @Test void freeFloatingManuscriptLeavesTwoNativeArmsWithoutStealingShieldSwordOrMap() {
        assertTrue(FirstPersonArmMeshes.freeArm(false,true,false,true));
        assertTrue(FirstPersonArmMeshes.freeArm(true,false,false,true));
        assertFalse(FirstPersonArmMeshes.freeArm(false,false,false,true));
        assertFalse(FirstPersonArmMeshes.freeArm(false,false,false,false));
        assertFalse(FirstPersonArmMeshes.freeArm(true,false,false,false));
        assertTrue(FirstPersonArmMeshes.freeArm(true,false,true,false));
    }
    @Test void onlyAnExplicitArmNodeUsesTheHandPass() {
        assertSame(HumanoidArm.LEFT, FirstPersonArmMeshes.socket("fp_arm_kfloop_3200_3b0", Bone.LEFT_ARM));
        assertSame(HumanoidArm.RIGHT, FirstPersonArmMeshes.socket("fp_arm_kfloop_3200_2b0", Bone.RIGHT_ARM));
        assertNull(FirstPersonArmMeshes.socket("kfloop_3200_2b0", Bone.RIGHT_ARM));
        assertNull(FirstPersonArmMeshes.socket("fp_arm_kfloop_3200_1b0", Bone.HEAD));
        assertNull(FirstPersonArmMeshes.socket("history_hands", Bone.RIGHT_ARM));
    }

    @Test void firstPersonSocketPreservesTheLocalAnimatedMeshAfterWorldYawScaleAndNodeOffsets() {
        var origin = new Vec3(30_000_021.25, 93.9375, -29_999_913.75);
        var rotation = new Quaternionf().rotationXYZ(.31f, 2.2f, -.19f);
        var scale = new Vector3f(.9375f, 1.5f, .81f);
        var local = new Vector3f(-.07f, -.46f, -.13f);
        var animated = new Quaternionf().rotationZ(.21f);
        var size = new Vector3f(.77f, .93f, .88f);
        var offset = rotation.transform(new Vector3f(local).mul(scale), new Vector3f());
        var result = FirstPersonArmMeshes.relative(new VisualPose(origin, rotation, scale), new VisualPose(
                origin.add(offset.x, offset.y, offset.z), new Quaternionf(rotation).mul(animated),
                new Vector3f(size).mul(scale)));
        assertEquals(local.x, result.position().x, 2e-6);
        assertEquals(local.y, result.position().y, 2e-6);
        assertEquals(local.z, result.position().z, 2e-6);
        assertTrue(result.rotation().equals(animated, 1e-6f));
        assertTrue(result.scale().equals(size, 1e-6f));
    }

    @Test void losingActorOrMeshNeverClaimsTheNodeFromTheWorldRenderer() {
        FirstPersonArmMeshes.reset();
        assertFalse(FirstPersonArmMeshes.available(HumanoidArm.RIGHT));
        assertFalse(FirstPersonArmMeshes.queue(HumanoidArm.LEFT, null, null, null));
        var bone = new VisualPose(Vec3.ZERO, new Quaternionf(), new Vector3f(1));
        assertFalse(FirstPersonArmMeshes.queue(HumanoidArm.LEFT, bone, bone, null));
    }

    private static List<String> calls(String type, String method) throws IOException {
        var calls = new ArrayList<String>();
        try (var input = FirstPersonArmMeshesTest.class.getClassLoader().getResourceAsStream(type + ".class")) {
            assertNotNull(input, type);
            new ClassReader(input).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String sig, String[] ex) {
                    if (!method.equals(name)) return null;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
                            calls.add(owner + "." + name);
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return calls;
    }

    @Test void vanillaSkinHandsAndBothManuscriptHandsUseTheSameRenderer() throws IOException {
        String hands = "net/minecraft/client/renderer/ItemInHandRenderer";
        String avatar = "net/minecraft/client/renderer/entity/player/AvatarRenderer";
        List<String> book = calls("dev/expertbridge/mixin/TwoHandVisualMixin", "bridge$twoNativeHands");
        assertTrue(book.contains("dev/expertbridge/mixin/TwoHandVisualMixin.bridge$nativeSkinHand"));
        for (String route : List.of("renderPlayerArm", "renderMapHand")) {
            assertTrue(calls(hands, route).contains(avatar + ".renderRightHand"));
            assertTrue(calls(hands, route).contains(avatar + ".renderLeftHand"));
        }
        assertTrue(calls(avatar, "renderRightHand").contains(avatar + ".renderHand"));
        assertTrue(calls(avatar, "renderLeftHand").contains(avatar + ".renderHand"));
        assertTrue(calls(avatar, "renderHand").stream().anyMatch(c -> c.endsWith(".submitModelPart")));
        assertTrue(calls("dev/expertbridge/mixin/FirstPersonArmMeshMixin", "bridge$submittedHand")
                .contains("dev/expertbridge/client/FirstPersonArmMeshes.submitted"));
        assertTrue(calls("dev/expertbridge/client/FirstPersonArmMeshes", "submitted")
                .contains("dev/expertbridge/client/NativeVisualMesh.submitLocal"));
        assertTrue(calls("dev/expertbridge/mixin/FirstPersonArmPassMixin", "bridge$freeArms")
                .contains("dev/expertbridge/mixin/FirstPersonArmPassMixin.bridge$freeSkinArm"));
        assertTrue(calls(hands,"renderHandsWithItems").contains("net/minecraft/client/renderer/feature/FeatureRenderDispatcher.renderAllFeatures"));
    }
}
