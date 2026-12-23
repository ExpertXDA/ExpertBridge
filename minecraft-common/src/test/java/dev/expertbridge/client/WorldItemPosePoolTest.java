package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorldItemPosePoolTest {
    @Test
    void keepsSeparatePosesWithMatchingNormalsUntilNextFrame() {
        var pool = new WorldItemPosePool();
        var source = new PoseStack.Pose();
        source.translate(3, 5, -2);
        source.scale(-2, 3, .5f);
        source.rotate(new Quaternionf().rotationY(.4f));
        var expected = source.copy();

        var first = pool.copy(source);
        source.setIdentity();
        source.translate(7, -1, 2);
        var second = pool.copy(source);
        assertNotSame(first, second);
        assertEquals(expected.pose(), first.pose());
        assertEquals(expected.normal(), first.normal());
        assertEquals(expected.transformNormal(0, 1, 1, new Vector3f()),
                first.transformNormal(0, 1, 1, new Vector3f()));
        assertEquals(source.pose(), second.pose());

        pool.endFrame(false);
        var reused = pool.copy(source);
        assertSame(first, reused);
        assertEquals(source.pose(), reused.pose());
        assertEquals(source.normal(), reused.normal());
        assertEquals(source.transformNormal(0, 1, 1, new Vector3f()),
                reused.transformNormal(0, 1, 1, new Vector3f()));
    }

    @Test
    void fallsBackAtCapacityAndReleasesDiscardedPoses() {
        var pool = new WorldItemPosePool();
        var source = new PoseStack.Pose();
        var first = pool.copy(source);
        for (int i = 1; i < 2048; i++) assertNotNull(pool.copy(source));
        assertNull(pool.copy(source));
        pool.endFrame(true);
        assertNotSame(first, pool.copy(source));
    }
}
