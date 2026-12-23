package dev.expertbridge.client;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

class VisualFrameKeysTest {
    private final UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final VisualFrameKeys keys = new VisualFrameKeys();

    @Test
    void reusesPartAddressesWhileKeepingTheirOriginalFormat() {
        var first = keys.instance(instance(1, "fixture:body", Vec.ZERO)).part("ribbon");
        var moved = keys.instance(instance(1, "fixture:body", Vec.ONE)).part("ribbon");
        assertSame(first, moved);
        assertSame(first.track(), moved.track());
        assertEquals(new VisualFrameKeys.Track(id, "ribbon"), moved.track());
        assertSame(first.first(), moved.segment(0));
        assertEquals(id + "/ribbon/0", moved.first());
        assertEquals(id + "/ribbon/23", moved.segment(23));
        assertSame(first.segment(23), moved.segment(23));
        assertEquals(id + "/ribbon/path/7", moved.path(7));
        assertSame(first.path(7), moved.path(7));
        assertEquals(id + "/ribbon/tail", moved.tail());
        assertSame(first.tail(), moved.tail());
    }

    @Test
    void replacesEntriesWhenAnInstanceIsReplacedOrLeaves() {
        var initial = keys.instance(instance(1, "fixture:body", Vec.ZERO));
        var next = keys.instance(instance(2, "fixture:body", Vec.ZERO));
        assertNotSame(initial, next);
        var changed = instance(2, "fixture:other", Vec.ZERO);
        var other = keys.instance(changed);
        assertNotSame(next, other);
        keys.retain(Set.of(id));
        assertSame(other, keys.instance(changed));
        keys.retain(Set.of());
        var retained = keys.instance(changed);
        assertNotSame(other, retained);
        keys.remove(id);
        var removed = keys.instance(changed);
        assertNotSame(retained, removed);
        keys.clear();
        assertNotSame(removed, keys.instance(changed));
    }

    private Instance instance(long generation, String asset, Vec position) {
        return new Instance(id, generation, new ActionId(asset), Attachment.world("minecraft:overworld", position),
                Transform.IDENTITY, List.of());
    }
}
