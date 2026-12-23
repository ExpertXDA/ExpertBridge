package dev.expertbridge.client;

import dev.expertbridge.api.Visuals.Rotation;
import dev.expertbridge.api.Visuals.Transform;
import dev.expertbridge.api.Visuals.Vec;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VisualTransformsTest {
    @Test
    void composeKeepsLocalAxesAndClampsComposedScale() {
        float quarterTurn = (float) Math.PI / 2;
        var rootRotation = new Quaternionf().rotateY(quarterTurn);
        var rootScale = new Vector3f(32, 3, 4);
        var root = new VisualPose(new Vec3(10, 20, 30), rootRotation, rootScale);
        float halfAngle = (float) Math.sin(quarterTurn / 2);
        var local = new Transform(new Vec(1, 1, 1), new Rotation(0, halfAngle, 0, halfAngle),
                new Vec(16, 2, 3));

        var result = VisualTransforms.compose(root, local);

        assertEquals(14, result.position().x(), 1e-5);
        assertEquals(23, result.position().y(), 1e-5);
        assertEquals(-2, result.position().z(), 1e-5);
        assertEquals(new Vector3f(256, 6, 12), result.scale());
        var facing = result.rotation().transform(new Vector3f(1, 0, 0));
        assertEquals(-1, facing.x(), 1e-5);
        assertEquals(0, facing.z(), 1e-5);
        assertEquals(new Quaternionf().rotateY(quarterTurn), rootRotation);
        assertEquals(new Vector3f(32, 3, 4), rootScale);
    }

    @Test
    void composeWithIdentityRotationKeepsRootDirection() {
        float quarterTurn = (float) Math.PI / 2;
        var root = new VisualPose(Vec3.ZERO, new Quaternionf().rotateY(quarterTurn), new Vector3f(1));

        var result = VisualTransforms.compose(root, Transform.IDENTITY);

        var facing = result.rotation().transform(new Vector3f(1, 0, 0));
        assertEquals(0, facing.x(), 1e-5);
        assertEquals(-1, facing.z(), 1e-5);
    }
}
