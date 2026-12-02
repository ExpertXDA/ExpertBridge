package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.block.model.ItemTransform;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the actual Minecraft neutral item transform, including its implicit origin shift. */
class MeshOriginContractTest {
    @Test void neutralItemDisplayAndMeshBridgePreserveAuthoredOriginAndAxes() {
        var pose = new PoseStack();
        // DisplayRenderer.ItemDisplayRenderer.submitInner.
        pose.mulPose(Axis.YP.rotation((float)Math.PI));
        // ItemStackRenderState.LayerRenderState.submit: NO_TRANSFORM is NOT a no-op.
        ItemTransform.NO_TRANSFORM.apply(false, pose.last());
        // NativeVisualMesh.RENDERER.submit.
        pose.translate(.5,.5,.5);
        pose.mulPose(Axis.YP.rotation((float)Math.PI));
        for (var vertex : new Vector3f[] {new Vector3f(), new Vector3f(1,0,0),
                new Vector3f(0,1,0),new Vector3f(0,0,1),new Vector3f(.125f,-.75f,.133f)}) {
            var actual = pose.last().pose().transformPosition(new Vector3f(vertex));
            assertEquals(vertex.x,actual.x,1e-6);
            assertEquals(vertex.y,actual.y,1e-6);
            assertEquals(vertex.z,actual.z,1e-6);
        }
    }
}
