package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

import org.joml.Quaternionf;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Optional PAL boundary. No PAL classes or player references are retained outside this adapter. */
final class PlayerAnimationCompat {
    private static Pal pal;
    private static boolean reportedFailure;

    private PlayerAnimationCompat() {}

    static void initialize(boolean installed) {
        pal = null;
        if (!installed) return;
        try {
            pal = new Pal();
        } catch (ReflectiveOperationException error) {
            failed(error);
        }
    }

    static void prepare(LivingEntityRenderState state, float partial) {
        if (pal == null) return;
        try {
            Object manager = pal.manager(state);
            if (manager != null) pal.handle.invoke(manager, partial, false, false);
        } catch (ReflectiveOperationException error) {
            failed(error);
        }
    }

    /** Mirrors PAL's living-renderer body transform at the call to scale(), including its pivot. */
    static void worldTransform(LivingEntityRenderState state, PoseStack pose) {
        if (pal == null) return;
        try {
            Object manager = pal.manager(state);
            if (manager == null) return;
            Object bone = pal.transform.invoke(manager, pal.bone.newInstance("body"));
            float[] value = new float[pal.components.length];
            for (int i = 0; i < value.length; i++)
                value[i] = (float) pal.components[i].invoke(bone);
            pose.scale(-1, -1, 1);
            pose.translate(-value[0] / 16, value[1] / 16 + .75, value[2] / 16);
            pose.mulPose(new Quaternionf().rotationZYX(value[5], -value[4], -value[3]));
            pose.scale(value[6], value[7], value[8]);
            pose.translate(0, -.75, 0);
            pose.scale(-1, -1, 1);
        } catch (ReflectiveOperationException error) {
            failed(error);
        }
    }

    private static void failed(ReflectiveOperationException error) {
        if (reportedFailure) return;
        reportedFailure = true;
        LogUtils.getLogger()
                .warn(
                        "ExpertBridge: PAL body/socket adapter unavailable; native model composition remains active",
                        error);
    }

    private static final class Pal {
        final Class<?> state =
                Class.forName("com.zigythebird.playeranim.accessors.IAvatarAnimationState");
        final Class<?> manager =
                Class.forName("com.zigythebird.playeranim.animation.AvatarAnimManager");
        final Class<?> part = Class.forName("com.zigythebird.playeranimcore.bones.PlayerAnimBone");
        final Method getManager = state.getMethod("playerAnimLib$getAnimManager");
        final Method active = manager.getMethod("isActive");
        final Method handle =
                manager.getMethod("handleAnimations", float.class, boolean.class, boolean.class);
        final Method transform = manager.getMethod("get3DTransform", part);
        final Constructor<?> bone = part.getConstructor(String.class);
        final Method[] components = new Method[9];

        Pal() throws ReflectiveOperationException {
            String[] names = {
                "getPosX",
                "getPosY",
                "getPosZ",
                "getRotX",
                "getRotY",
                "getRotZ",
                "getScaleX",
                "getScaleY",
                "getScaleZ"
            };
            for (int i = 0; i < names.length; i++) components[i] = part.getMethod(names[i]);
        }

        Object manager(LivingEntityRenderState renderState) throws ReflectiveOperationException {
            if (!state.isInstance(renderState)) return null;
            Object value = getManager.invoke(renderState);
            return value != null && (boolean) active.invoke(value) ? value : null;
        }
    }
}
