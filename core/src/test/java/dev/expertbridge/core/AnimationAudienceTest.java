package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class AnimationAudienceTest {
    @Test void privatePlaybackNeverSendsItsAssetOrLayerAndRevocationStopsImmediately() {
        UUID actor = UUID.randomUUID(), ownerId = UUID.randomUUID(), observer = UUID.randomUUID();
        var now = new AtomicLong(1000);
        var output = new HashMap<UUID,List<Message>>();
        var binding = new Binding("minecraft:overworld", 10, actor);
        var service = new ServerAnimations(now::get, (viewer, data) -> {
            var packet = (Wire.AnimationData) Wire.decode(data);
            output.computeIfAbsent(viewer, ignored -> new ArrayList<>()).add(AnimationWire.decode(packet.bytes()));
        }, id -> new ServerAnimations.Tracked(Kind.PLAYER, new TargetProvider() {
            public boolean alive() { return true; }
            public Map<UUID,Binding> viewers() { return Map.of(ownerId,binding,observer,binding); }
        }), name -> true, error -> fail(error));
        var first = service.owner("Magic");
        var other = service.owner("Other");
        var target = first.track(actor);
        var secondTarget = other.track(actor);
        var clip = new Clip(new ActionId("magic:private"), Animations.HUMANOID, 1000, List.of(
                new Track("right_arm", Interpolation.LINEAR, List.of(
                new Key(0, Transform.rotate(Quaternion.axisAngle(1,0,0,1))),
                new Key(1000, Transform.rotate(Quaternion.IDENTITY))))));
        first.registerClip(clip);
        service.negotiate(ownerId, 17); service.negotiate(observer, 18);
        var allowed = new HashSet<UUID>(); allowed.add(ownerId);
        first.playTo(target, Layer.additive("cast"), clip.id(), new Playback(Loop.LOOP, 20, 1, 0, false), allowed::contains);
        var stream = other.openStream(secondTarget, Layer.additive("other"));
        stream.publish(PoseFrame.full(1, Map.of("head", Transform.rotate(Quaternion.axisAngle(0,1,0,.2f)))));
        service.tick();
        assertTrue(output.getOrDefault(observer,List.of()).stream().noneMatch(Chunk.class::isInstance));
        assertTrue(output.get(observer).stream().anyMatch(Pose.class::isInstance), "independent consumer remains public");
        var chunk = output.get(ownerId).stream().filter(Chunk.class::isInstance).map(Chunk.class::cast).findFirst().orElseThrow();
        service.assetReady(ownerId, chunk.hash()); service.tick();
        var play = output.get(ownerId).stream().filter(Play.class::isInstance).map(Play.class::cast).findFirst().orElseThrow();
        allowed.clear(); service.tick();
        assertTrue(output.get(ownerId).stream().anyMatch(message -> message instanceof Stop stop && stop.session().equals(play.session()) && stop.fadeMs() == 0));
        assertTrue(output.get(observer).stream().noneMatch(Play.class::isInstance));
        assertTrue(stream.active()); service.shutdown();
    }
}

