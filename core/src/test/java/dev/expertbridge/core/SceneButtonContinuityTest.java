package dev.expertbridge.core;

import dev.expertbridge.api.ActorCollisions;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SceneButtonContinuityTest {
    @Test void onlySameLiveCaptureCanSurviveRenewal() {
        UUID token=UUID.randomUUID(),scene=UUID.randomUUID();
        var anchor=new ActorCollisions.Anchor(UUID.randomUUID(),UUID.randomUUID(),"a".repeat(64),1);
        var rule=new ActorCollisions.Rule("minecraft:overworld",ActorCollisions.Policy.ALL_ENTITIES,anchor,null,null);
        var old=new ActorCollisionWire.Set(7,1,token,scene,rule,1000);
        var renewal=new ActorCollisionWire.Set(7,2,token,scene,rule,1000);
        assertTrue(SceneButtonContinuity.preserves(true,true,old,255,renewal,255));
        assertFalse(SceneButtonContinuity.preserves(false,true,old,255,renewal,255));
        assertFalse(SceneButtonContinuity.preserves(true,false,old,255,renewal,255));
        assertFalse(SceneButtonContinuity.preserves(true,true,old,255,old,255));
        assertFalse(SceneButtonContinuity.preserves(true,true,old,255,renewal,1));
        assertFalse(SceneButtonContinuity.preserves(true,true,old,255,new ActorCollisionWire.Set(8,2,token,scene,rule,1000),255));
        assertFalse(SceneButtonContinuity.preserves(true,true,old,255,new ActorCollisionWire.Set(7,2,UUID.randomUUID(),scene,rule,1000),255));
        assertFalse(SceneButtonContinuity.preserves(true,true,old,255,new ActorCollisionWire.Set(7,2,token,UUID.randomUUID(),rule,1000),255));
        var other=new ActorCollisions.Rule("minecraft:the_nether",ActorCollisions.Policy.ALL_ENTITIES,anchor,null,null);
        assertFalse(SceneButtonContinuity.preserves(true,true,old,255,new ActorCollisionWire.Set(7,2,token,scene,other,1000),255));
    }
}
