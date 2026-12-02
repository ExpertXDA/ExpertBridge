package dev.expertbridge.client;
import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import net.minecraft.client.model.geom.ModelPart.Vertex;
import org.junit.jupiter.api.Test;
class NativePoseHistoryTest {
    @Test void onlyExplicitlyVisibleMarkersOwnAnEcho(){
        assertTrue(NativePoseHistory.marker("history_hands_merge"));
        assertTrue(NativePoseHistory.marker("history_body_stop"));
        assertFalse(NativePoseHistory.marker("core"));
        assertFalse(NativePoseHistory.marker("history_unrelated"));
    }
    @Test void bothWristEdgesComeFromTheSameSkinUvAndStopAtTheSameCut(){
        var face=List.of(new Vertex(-2,-2,2,0,0),new Vertex(2,-2,2,1,0),
                new Vertex(2,10,2,1,1),new Vertex(-2,10,2,0,1));
        var slice=NativePoseHistory.belowWrist(face);
        assertEquals(4,slice.size());
        var cut=slice.stream().filter(v->v.y()==6.5f).toList();
        assertEquals(2,cut.size());
        for(var v:cut)assertEquals(8.5f/12f,v.v(),.00001f);
        assertTrue(slice.stream().allMatch(v->v.y()>=6.5f));
    }
}
