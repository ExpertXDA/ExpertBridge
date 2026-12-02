package dev.expertbridge.client;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Horizontal, body-facing feet anchor. Head, limbs and swimming poses cannot tip a ground seal. */
final class NativeBodyRoot {
    static VisualPose resolve(Entity entity, float partial) {
        float yaw = entity instanceof LivingEntity living
                ? Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot)
                : entity.getYRot(partial);
        float scale = entity instanceof LivingEntity living ? living.getScale() : 1;
        var position = entity.getPosition(partial);
        // A teleport is a new anchor, not a ribbon stretched across the previous location.
        if (position.distanceToSqr(entity.position()) > 64) position = entity.position();
        return new VisualPose(position,
                new Quaternionf().rotateY((float) (Math.PI - Math.toRadians(yaw))),
                new Vector3f(scale));
    }

    private NativeBodyRoot() {}
}
