package dev.expertbridge.client;

import dev.expertbridge.api.UiBlockScene;
import java.util.List;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlockFaceInteractionTest {
    private static UiBlockScene scene(boolean article, UiBlockScene.View view) {
        return new UiBlockScene("preview", view, new UiBlockScene.Footprint(0,0,0,0),
                List.of(new UiBlockScene.Cell(0,0,0,1,"demo:port","Port",article)));
    }

    @Test void onlySingleExplicitlyMarkedModelsCanActivateOtherButtons() {
        String prefix = UiBlockScene.FACE_BUTTONS;
        var preview = scene(false, UiBlockScene.View.ORBIT);
        for (int i = 0; i < 4; i++) assertEquals(i,RemoteBlockScene.faceTurns(preview,prefix + i));
        for (var hint : List.of("",prefix,prefix+"4",prefix+"10","other",prefix+"-"))
            assertEquals(-1, RemoteBlockScene.faceTurns(preview,hint));
        assertEquals(-1,RemoteBlockScene.faceTurns(scene(true,UiBlockScene.View.ORBIT),prefix+"2"));
        assertEquals(-1,RemoteBlockScene.faceTurns(scene(false,UiBlockScene.View.NORTH_UP),prefix+"0"));
        var assembly = new UiBlockScene("pair", preview.view(),preview.footprint(),
                List.of(preview.cells().getFirst(),new UiBlockScene.Cell(0,1,0,1,"demo:port","Port",false)));
        assertEquals(-1,RemoteBlockScene.faceTurns(assembly,prefix+"2"));
    }

    @Test void worldDirectionFollowsTheModelRotationNotTheCamera() {
        for (Direction side : Direction.values()) {
            for (int turn = 0; turn < 4; turn++) {
                var vector = side.step().rotateY(turn * (float)(Math.PI / 2));
                var expected = Direction.getApproximateNearest(vector.x,vector.y,vector.z);
                assertEquals(expected,RemoteBlockScene.worldSide(side,turn));
            }
        }
    }

    @Test void ordinaryOrbitDoesNotCancelDraggingOnRender() {
        var scene = scene(false,UiBlockScene.View.ORBIT);
        var node = dev.expertbridge.api.UiNodes.node("assembly", dev.expertbridge.api.UiDocument.Kind.BLOCK_SCENE)
                .size(100,100).blockScene(scene).build();
        var renderer = new RemoteBlockScene();
        var map = java.util.Map.of("assembly",node);
        renderer.update(scene,node,map);
        renderer.press(10,10);
        renderer.update(scene,node,map);
        renderer.drag(18,18,8,8);
        assertFalse(renderer.faceMode());
        assertNull(renderer.release(18,18,0));
    }
}
