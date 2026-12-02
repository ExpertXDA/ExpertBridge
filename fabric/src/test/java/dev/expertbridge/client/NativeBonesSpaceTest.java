package dev.expertbridge.client;

import dev.expertbridge.api.Avatars;
import dev.expertbridge.api.Visuals.Bone;
import dev.expertbridge.avatar.mesh.BodyPhysics;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import dev.expertbridge.avatar.model.BoneTransform;
import dev.expertbridge.avatar.model.NpcBone;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static dev.expertbridge.client.AvatarForegroundTransform.Space.*;
import static org.junit.jupiter.api.Assertions.*;

/** Actual frozen-rig and cache behavior, plus consumer routing. No game/bootstrap or native IO. */
class NativeBonesSpaceTest {
    private static final double EPS = 2e-6;

    @Test void headWorldAttachmentMatchesRenderedHeadCornerWhileCameraKeepsSourceOffset() {
        var recipe = new Avatars.HumanoidRecipe(Map.of(), Avatars.RootAnchor.CENTER, 0, "", 1);
        var head = new BoneTransform(); head.rx = 17; head.ry = -23; head.rz = 9;
        var body = ImportedHumanoidProfile.create(false).evaluate(
                AvatarRecipeInputs.settings(recipe, false), Map.of("head", head),
                new BodyPhysics(), .5f, true, true, Set.of(), null, null, null, 15728880, 0);
        // This authored base-head cube corner is present in the actual frozen body mesh.
        var corner = body.pose().frame(NpcBone.HEAD).getPositionMatrix()
                .transformPosition(new Vector3f(-.25f, -.5f, -.25f));
        assertTrue(body.body().vertices().stream().anyMatch(v ->
                new Vector3f(v.x(), v.y(), v.z()).distance(corner) < EPS));
        for (boolean crouch : new boolean[]{false, true})
            for (boolean ordinary : new boolean[]{false, true})
                for (float scale : new float[]{.90234375f, 1, 1.7f}) {
                    var root = new ClientAvatarRoot.Root(1_234_567.125, 71.25, -2_345_678.875, 47, scale);
                    var transform = new AvatarForegroundTransform(root, crouch, ordinary);
                    var world = NativeBones.imported(body, transform, WORLD).get(Bone.HEAD);
                    var camera = NativeBones.imported(body, transform, BONE_CAMERA).get(Bone.HEAD);
                    var rootPosition = new Vec3(root.worldX(), root.worldY(), root.worldZ());
                    var meshCorner = transform.matrix(WORLD).transformPosition(new Vector3f(corner));
                    var attachmentCorner = new Quaternionf(world.rotation()).transform(
                            new Vector3f(.25f, .5f, -.25f).mul(world.scale()));
                    assertPosition(rootPosition.add(meshCorner.x, meshCorner.y, meshCorner.z),
                            world.position().add(attachmentCorner.x, attachmentCorner.y, attachmentCorner.z));
                    var cameraPivot = transform.matrix(BONE_CAMERA)
                            .mul(body.pose().frame(NpcBone.HEAD).getPositionMatrix()).getTranslation(new Vector3f());
                    assertPosition(rootPosition.add(cameraPivot.x, cameraPivot.y, cameraPivot.z), camera.position());
                    assertPosition(world.position().add(0, crouch ? .125 : 0, 0), camera.position());
                    assertEquals(world.rotation(), camera.rotation());
                    assertEquals(world.scale(), camera.scale());
                }
    }

    @Test void cachesAreSeparateInEitherRequestOrderAndSocketUpgradesDoNotReplaceOtherSpace() {
        UUID actor = UUID.randomUUID(), otherActor = UUID.randomUUID();
        var world = marker(1); var camera = marker(2); var upgraded = marker(3); var hand = marker(4);
        for (var order : List.of(List.of(WORLD, BONE_CAMERA), List.of(BONE_CAMERA, WORLD))) {
            NativeBones.begin();
            var worldReads = new AtomicInteger(); var cameraReads = new AtomicInteger();
            Function<Boolean, Map<Bone, NativeBones.Frame>> worldExtract = equipment -> {
                worldReads.incrementAndGet();
                return equipment ? Map.of(Bone.HEAD, upgraded, Bone.LEFT_HAND, hand) : Map.of(Bone.HEAD, world);
            };
            Function<Boolean, Map<Bone, NativeBones.Frame>> cameraExtract = equipment -> {
                cameraReads.incrementAndGet(); return Map.of(Bone.HEAD, camera);
            };
            for (var space : order) {
                var expected = space == WORLD ? world : camera;
                var extract = space == WORLD ? worldExtract : cameraExtract;
                assertSame(expected, NativeBones.cached(actor, Bone.HEAD, space, extract));
                assertSame(expected, NativeBones.cached(actor, Bone.HEAD, space, extract));
            }
            assertEquals(1, worldReads.get()); assertEquals(1, cameraReads.get());
            assertSame(hand, NativeBones.cached(actor, Bone.LEFT_HAND, WORLD, worldExtract));
            assertEquals(2, worldReads.get());
            assertSame(upgraded, NativeBones.cached(actor, Bone.HEAD, WORLD, worldExtract));
            assertSame(camera, NativeBones.cached(actor, Bone.HEAD, BONE_CAMERA, cameraExtract));
            assertEquals(1, cameraReads.get());
            assertSame(world, NativeBones.cached(otherActor, Bone.HEAD, WORLD, worldExtract));
            assertEquals(3, worldReads.get());
            NativeBones.begin();
            assertSame(world, NativeBones.cached(actor, Bone.HEAD, WORLD, worldExtract));
            assertSame(camera, NativeBones.cached(actor, Bone.HEAD, BONE_CAMERA, cameraExtract));
            assertEquals(4, worldReads.get()); assertEquals(2, cameraReads.get());
        }
        NativeBones.begin();
    }

    @Test void actualCameraConsumersOptInAndGenericVisualConsumersKeepWorldDefault() throws Exception {
        var bones = read("NativeBones");
        String desc = "(Lnet/minecraft/world/entity/Entity;Ldev/expertbridge/api/Visuals$Bone;F)Ldev/expertbridge/client/NativeBones$Frame;";
        for (var entry : Map.of("get", "WORLD", "camera", "BONE_CAMERA").entrySet()) {
            var method = bones.methods.stream().filter(m -> m.name.equals(entry.getKey()) && m.desc.equals(desc)).findFirst().orElseThrow();
            var fields = new ArrayList<String>();
            for (var instruction : method.instructions)
                if (instruction instanceof FieldInsnNode field && field.owner.endsWith("AvatarForegroundTransform$Space")) fields.add(field.name);
            assertEquals(List.of(entry.getValue()), fields);
        }
        assertBoneCalls("ClientCameras", "camera", 2); // actual camera and FOV evaluation warmup
        assertBoneCalls("ClientVisuals", "get", 1); // generic entity attachments
        assertBoneCalls("VisualRibbons", "get", 1); // HEAD/TORSO body avoidance
        assertBoneCalls("ClientCameraConstraints", "get", 1); // evaluation warmup, return value unused
        var key = read("NativeBones$CacheKey");
        assertTrue(key.fields.stream().anyMatch(f -> f.name.equals("space") && f.desc.endsWith("AvatarForegroundTransform$Space;")));
    }

    private static NativeBones.Frame marker(int x) {
        return new NativeBones.Frame(new Vec3(x, 0, 0), new Quaternionf(), new Vector3f(1));
    }
    private static void assertPosition(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x, actual.x, EPS); assertEquals(expected.y, actual.y, EPS); assertEquals(expected.z, actual.z, EPS);
    }
    private static ClassNode read(String name) throws Exception {
        var node = new ClassNode();
        try (var in = NativeBonesSpaceTest.class.getClassLoader().getResourceAsStream("dev/expertbridge/client/" + name + ".class")) {
            assertNotNull(in, name); new ClassReader(in).accept(node, 0);
        }
        return node;
    }
    private static void assertBoneCalls(String consumer, String expectedMethod, int count) throws Exception {
        var names = new ArrayList<String>();
        for (var method : read(consumer).methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.owner.equals("dev/expertbridge/client/NativeBones") && !call.name.equals("begin")) names.add(call.name);
        assertEquals(Collections.nCopies(count, expectedMethod), names, consumer);
    }
}
