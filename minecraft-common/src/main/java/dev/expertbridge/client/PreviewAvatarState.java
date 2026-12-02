package dev.expertbridge.client;

import dev.expertbridge.core.UiEntityMotion;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/** Marker state extracted solely for an isolated GUI scene, never assigned to an entity. */
public final class PreviewAvatarState extends AvatarRenderState {
    public UiEntityMotion.Frame reaction;
    public boolean handsForward;
    public boolean conjuring;
    public dev.expertbridge.core.UiAimMotion.Frame aim;
    public net.minecraft.world.entity.HumanoidArm aimArm =
            net.minecraft.world.entity.HumanoidArm.RIGHT;
    public int poseCalls;
    public int itemAimCalls;
    public float itemWristDegrees;
    public float posedRightArmX, posedLeftArmX, posedRightArmY, posedLeftArmY, posedHeadZ;
}
