package dev.expertbridge.client;

import dev.expertbridge.api.Visuals.Animation;
import dev.expertbridge.api.Visuals.Rotation;
import dev.expertbridge.api.Visuals.Transform;
import dev.expertbridge.api.Visuals.Vec;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Coordinate conversion and interpolation used by the visual replica renderer. */
final class VisualTransforms {
    private static final Vector3fc MAX_COMPOSED_SCALE = new Vector3f(256);

    private VisualTransforms() {}

    static VisualPose offset(VisualPose pose, Vec offset) {
        return compose(pose, new Transform(offset, Rotation.IDENTITY, Vec.ONE));
    }

    static VisualPose compose(VisualPose pose, Transform transform) {
        var translated = vec(transform.position()).mul(pose.scale());
        pose.rotation().transform(translated);
        var scale = transform.scale();
        var rotation = new Quaternionf(pose.rotation());
        if (!Rotation.IDENTITY.equals(transform.rotation())) rotation.mul(quat(transform.rotation()));
        return new VisualPose(
                pose.position().add(translated.x, translated.y, translated.z),
                rotation.normalize(),
                new Vector3f(pose.scale()).mul((float) scale.x(), (float) scale.y(), (float) scale.z())
                        .min(MAX_COMPOSED_SCALE));
    }

    static Vector3f vec(Vec value) {
        return new Vector3f((float) value.x(), (float) value.y(), (float) value.z());
    }

    private static Quaternionf quat(Rotation value) {
        return new Quaternionf(value.x(), value.y(), value.z(), value.w()).normalize();
    }

    static Transform interpolate(Transform a, Transform b, float amount) {
        float t = Math.clamp(amount, 0f, 1f);
        var p = vec(a.position()).lerp(vec(b.position()), t);
        var s = vec(a.scale()).lerp(vec(b.scale()), t);
        var q = quat(a.rotation()).slerp(quat(b.rotation()), t).normalize();
        return new Transform(new Vec(p.x, p.y, p.z),
                new Rotation(q.x, q.y, q.z, q.w), new Vec(s.x, s.y, s.z));
    }

    static Transform animate(Animation animation, long time) {
        var keys = animation.frames();
        long duration = keys.getLast().millis();
        if (animation.loop()) time %= duration;
        else time = Math.min(time, duration);
        for (int i = 1; i < keys.size(); i++) {
            var end = keys.get(i);
            if (time > end.millis()) continue;
            var start = keys.get(i - 1);
            float t = (float) (time - start.millis()) / (end.millis() - start.millis());
            var a = start.transform();
            var b = end.transform();
            var p = vec(a.position()).lerp(vec(b.position()), t);
            var s = vec(a.scale()).lerp(vec(b.scale()), t);
            var q = quat(a.rotation()).slerp(quat(b.rotation()), t);
            return new Transform(
                    new Vec(p.x, p.y, p.z),
                    new Rotation(q.x, q.y, q.z, q.w),
                    new Vec(s.x, s.y, s.z));
        }
        return keys.getLast().transform();
    }
}
