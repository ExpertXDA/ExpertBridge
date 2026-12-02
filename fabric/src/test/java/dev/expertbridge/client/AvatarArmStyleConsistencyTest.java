package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import dev.expertbridge.avatar.contact.SceneTouchArm;
import dev.expertbridge.avatar.freetouch.*;
import dev.expertbridge.avatar.peer.*;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import dev.expertbridge.avatar.model.BoneTransform;
import static org.junit.jupiter.api.Assertions.*;

/** Pure model/math and actual bounded registry tests. Does not start Minecraft or a render backend. */
class AvatarArmStyleConsistencyTest {
    private static Avatars.Profile profile(String name, Avatars.Mode mode, int arms) {
        return new Avatars.Profile(name, mode, Set.of(), List.of(), new Avatars.HumanoidRecipe(
                Map.of(Avatars.Parameter.ARM_STYLE, (double) arms, Avatars.Parameter.FIRST_PERSON_VIEW, 1D),
                Avatars.RootAnchor.CENTER, 0, "", 1));
    }
    private record Texture(Identifier id, Identifier texturePath) implements ClientAsset.Texture {}
    private static PlayerSkin skin(boolean slim, boolean secure) {
        return new PlayerSkin(new Texture(Identifier.parse("test:body"), Identifier.parse("test:textures/body.png")),
                new Texture(Identifier.parse("test:cape"), Identifier.parse("test:textures/cape.png")),
                new Texture(Identifier.parse("test:elytra"), Identifier.parse("test:textures/elytra.png")),
                slim ? PlayerModelType.SLIM : PlayerModelType.WIDE, secure);
    }
    @Test void modelOnlyChangesPreserveTextureCapeElytraAndSecurityIdentity() {
        for (boolean original : new boolean[]{false, true}) for (boolean secure : new boolean[]{false, true}) {
            var skin = skin(original, secure);
            assertSame(skin, ClientAvatarArmStyle.skin(null, skin));
            for (int arms = 0; arms <= 2; arms++) {
                boolean expected = arms == 0 ? original : arms == 2;
                var changed = ClientAvatarArmStyle.skin(profile("native", Avatars.Mode.NATIVE_APPEARANCE, arms), skin);
                assertEquals(expected, changed.model() == PlayerModelType.SLIM);
                assertSame(skin.body(), changed.body());assertSame(skin.cape(), changed.cape());assertSame(skin.elytra(), changed.elytra());
                assertEquals(secure, changed.secure());assertEquals(original, skin.model() == PlayerModelType.SLIM);
                if (original == expected) assertSame(skin, changed);
            }
        }
        assertNull(ClientAvatarArmStyle.skin(profile("native", Avatars.Mode.NATIVE_APPEARANCE, 2), null));
    }
    @Test void activeForegroundWinsParkedNativeThenExpiryUnbindAndResetRestoreFallback() throws Exception {
        Field allowed = ClientBridge.class.getDeclaredField("allowed");allowed.setAccessible(true);
        boolean wasAllowed = allowed.getBoolean(null);var oldState = ClientBridge.state;
        Field field = ClientAvatars.class.getDeclaredField("bindings");field.setAccessible(true);
        @SuppressWarnings("unchecked") Map<UUID, Object> bindings = (Map<UUID, Object>) field.get(null);
        Class<?> live = Class.forName("dev.expertbridge.client.ClientAvatars$Live");
        Constructor<?> ctor = live.getDeclaredConstructor(Avatars.Binding.class, long.class);ctor.setAccessible(true);
        Method asset = ClientAvatars.class.getDeclaredMethod("asset", AvatarWire.Asset.class);asset.setAccessible(true);
        Method bind = ClientAvatars.class.getDeclaredMethod("bind", AvatarWire.Bind.class);bind.setAccessible(true);
        UUID actor = UUID.randomUUID(), other = UUID.randomUUID(), nativeToken = UUID.randomUUID(), foregroundToken = UUID.randomUUID();
        var place = new Avatars.Placement("test:world", 0, 0, 0, 0, .9375f);
        try {
            ClientAvatars.reset();allowed.setBoolean(null, true);ClientBridge.state = ClientState.ACTIVE;
            var nativeProfile = profile("native", Avatars.Mode.NATIVE_APPEARANCE, 2);
            var foreground = profile("foreground", Avatars.Mode.REPLACE, 1);
            var automatic = profile("automatic", Avatars.Mode.REPLACE, 0);
            var updatedNative = profile("native-update", Avatars.Mode.NATIVE_APPEARANCE, 0);
            for (var p : List.of(nativeProfile, foreground, automatic, updatedNative)) {
                byte[] bytes = AvatarProfiles.encode(p);String hash = AvatarProfiles.hash(bytes);
                asset.invoke(null, new AvatarWire.Asset(0, hash, bytes.length, 0, bytes));
            }
            String n = AvatarProfiles.hash(AvatarProfiles.encode(nativeProfile)), f = AvatarProfiles.hash(AvatarProfiles.encode(foreground)), a = AvatarProfiles.hash(AvatarProfiles.encode(automatic));
            var nativeBinding = new Avatars.Binding(nativeToken, actor, n, 1, place);
            var foregroundBinding = new Avatars.Binding(foregroundToken, actor, f, 1, place);
            bind.invoke(null, new AvatarWire.Bind(0, nativeBinding, 10000));
            assertTrue(ClientAvatarArmStyle.slim(actor, skin(false, true)));
            bind.invoke(null, new AvatarWire.Bind(0, foregroundBinding, 10000));
            assertFalse(ClientAvatarArmStyle.slim(actor, skin(true, true)));
            assertTrue(ClientAvatars.contactBinding(foregroundToken, actor, f, 1));
            assertFalse(ClientAvatars.contactBinding(nativeToken, actor, n, 1));
            // A different participant with its own selected profile must not inherit the first actor's width.
            bind.invoke(null, new AvatarWire.Bind(0, new Avatars.Binding(UUID.randomUUID(), other, n, 1, place), 10000));
            assertTrue(ClientAvatarArmStyle.slim(other, skin(false, true)));
            // A hot native-appearance update stays parked while the immutable foreground recipe owns this actor.
            String u = AvatarProfiles.hash(AvatarProfiles.encode(updatedNative));UUID updatedToken = UUID.randomUUID();
            bind.invoke(null, new AvatarWire.Bind(0, new Avatars.Binding(updatedToken, actor, u, 1, place), 10000));
            assertFalse(ClientAvatarArmStyle.slim(actor, skin(true, true)));
            assertSame(ClientAvatars.profile(f), ClientAvatars.profile(actor));
            assertTrue(ClientAvatars.contactBinding(foregroundToken, actor, f, 1));
            assertFalse(ClientAvatars.contactBinding(nativeToken, actor, n, 1));
            bindings.put(foregroundToken, ctor.newInstance(foregroundBinding, 0));
            assertFalse(ClientAvatarArmStyle.slim(actor, skin(false, true)));
            assertTrue(ClientAvatarArmStyle.slim(actor, skin(true, true)));
            assertTrue(ClientAvatars.contactBinding(updatedToken, actor, u, 1));
            bind.invoke(null, new AvatarWire.Bind(0, new Avatars.Binding(nativeToken, actor, n, 2, place), 10000));
            assertTrue(ClientAvatarArmStyle.slim(actor, skin(false, true)));
            assertFalse(ClientAvatars.contactBinding(foregroundToken, actor, f, 1));
            assertTrue(ClientAvatars.contactBinding(nativeToken, actor, n, 1));
            UUID autoToken = UUID.randomUUID();
            bind.invoke(null, new AvatarWire.Bind(0, new Avatars.Binding(autoToken, actor, a, 1, place), 10000));
            assertFalse(ClientAvatarArmStyle.slim(actor, skin(false, true)));
            assertTrue(ClientAvatarArmStyle.slim(actor, skin(true, true)));
            ClientAvatars.receive(AvatarWire.encode(new AvatarWire.Stop(ClientBridge.epoch(), autoToken)));
            assertTrue(ClientAvatarArmStyle.slim(actor, skin(false, true)));
            allowed.setBoolean(null, false);assertFalse(ClientAvatarArmStyle.slim(actor, skin(false, true)));
            allowed.setBoolean(null, true);ClientAvatars.reset();
            assertNull(ClientAvatars.profile(actor));assertNull(ClientAvatars.profile(other));
            assertFalse(ClientAvatarArmStyle.slim(actor, skin(false, true)));assertTrue(ClientAvatarArmStyle.slim(actor, skin(true, true)));
        } finally {ClientAvatars.reset();allowed.setBoolean(null, wasAllowed);ClientBridge.state = oldState;}
    }
    @Test void armEdgeRaysUseEffectiveWidthOnBothSides() {
        for (boolean raw : new boolean[]{false, true}) for (int arms = 0; arms <= 2; arms++) {
            boolean effective = AvatarArmStyle.slim(profile("touch", Avatars.Mode.REPLACE, arms), raw);
            for (int side : new int[]{-1, 1}) {
                var edge = TouchZones.pick(new TouchVec(0, 0, 0), 0, 0, 0, false, effective, Map.of(),
                        new TouchVec(side * 7.5 * .05859375, 1.30, 2), new TouchVec(0, 0, -1));
                if (effective) assertNull(edge);else {assertNotNull(edge);assertEquals(1, edge.zone());}
                var inside = TouchZones.pick(new TouchVec(0, 0, 0), 0, 0, 0, false, effective, Map.of(),
                        new TouchVec(side * 6.5 * .05859375, 1.30, 2), new TouchVec(0, 0, -1));
                assertNotNull(inside);assertEquals(1, inside.zone());
            }
        }
    }
    private static Vector3f palm(Map<String, BoneTransform> pose, Vec3d pos, boolean slim, boolean left) {
        var arm = new SceneTouchArm(left);arm.begin(pose, (float)pos.x, (float)pos.y, (float)pos.z, 0, slim, 0, PeerKinematics.shoulder(pose, slim, left));
        return new Vector3f(arm.palm);
    }
    @Test void handHoldBothParticipantsAndCarryUseTheDrawnRigWidth() throws Exception {
        var leader = new Vec3d(0, 0, 0);var follower = new Vec3d(-.76, 0, 0);
        var reference = CarryPose.playerArms();
        boolean changedCarry = false, changedHold = false;
        for (boolean rawA : new boolean[]{false, true}) for (boolean rawB : new boolean[]{false, true})
            for (int styleA = 0; styleA <= 2; styleA++) for (int styleB = 0; styleB <= 2; styleB++) {
                boolean a = AvatarArmStyle.slim(styleA, rawA), b = AvatarArmStyle.slim(styleB, rawB);
                var target = HandHoldPose.target(leader, 0, a, follower, 0, b);
                boolean expectedA = styleA == 0 ? rawA : styleA == 2, expectedB = styleB == 0 ? rawB : styleB == 2;
                assertEquals(HandHoldPose.target(leader, 0, expectedA, follower, 0, expectedB), target);
                var pa = HandHoldPose.apply(Map.of(), leader, 0, a, false, target, 1);
                var pb = HandHoldPose.apply(Map.of(), follower, 0, b, true, target, 1);
                assertEquals(palm(pa, leader, expectedA, false), palm(pa, leader, a, false));
                assertEquals(palm(pb, follower, expectedB, true), palm(pb, follower, b, true));
                assertTrue(Float.isFinite(palm(pa, leader, a, false).length()));assertTrue(Float.isFinite(palm(pb, follower, b, true).length()));
                if (a != rawA || b != rawB) changedHold |= target.distance(HandHoldPose.target(leader, 0, rawA, follower, 0, rawB)) > .001;
                Map<String,BoneTransform> pose = Map.of();
                for(boolean left:new boolean[]{false,true}){
                    String upper=left?"left_arm":"right_arm", lower=left?"left_forearm":"right_forearm";
                    var upperRef=reference.get(upper);var lowerRef=reference.get(lower);
                    var ref=new PeerPoseProgram.ArmReference(left?PeerPoseProgram.Side.LEFT:PeerPoseProgram.Side.RIGHT,upperRef.rx,upperRef.ry,upperRef.rz,lowerRef.rx,lowerRef.ry,lowerRef.rz);
                    pose=ClientPeerArmGoal.apply(pose,a,new PeerPoseProgram.ArmGoal(ref,0,left?1.04f:.9f,left?.43f:.34f,PeerPoseProgram.ArmGoal.KEEP_X,18),18);
                }
                for (boolean left : new boolean[]{false, true}) {
                    var endpoint = palm(pose, leader, a, left);assertTrue(Float.isFinite(endpoint.length()));
                    assertEquals(palm(pose, leader, expectedA, left), endpoint);
                    if (a != rawA) changedCarry |= endpoint.distance(palm(pose, leader, rawA, left)) > .001;
                }
            }
        assertTrue(changedHold, "Handhold fixture must detect an ignored style override");
        assertTrue(changedCarry, "Carry fixture must detect a pose applied to the wrong width");
    }
}
