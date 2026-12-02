package dev.expertbridge.client;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.*;

class FreeTouchBindingIsolationTest {
    final AvatarContacts.BindingRef actor = new AvatarContacts.BindingRef(UUID.randomUUID(), UUID.randomUUID(), "a".repeat(64), 2);
    final AvatarContacts.BindingRef target = new AvatarContacts.BindingRef(UUID.randomUUID(), UUID.randomUUID(), "b".repeat(64), 3);
    final UUID token = UUID.randomUUID();
    Avatars.Binding binding(AvatarContacts.BindingRef ref, long revision) {return new Avatars.Binding(ref.token(), ref.actor(), ref.hash(), revision);}
    Avatars.Binding changed(AvatarContacts.BindingRef ref, UUID token, UUID actor, String hash, long revision) {return new Avatars.Binding(token, actor, hash, revision);}
    void accept(int version) {
        ClientAvatarFreeTouchRender.reset();
        var active = new AvatarFreeTouches.State(1, 1, 7, 1, 0, true, 0, 0, 0, 0, 0, 0, 0, 0, 0).withProgram(ReactionTestPrograms.PULSE);
        assertTrue(ClientAvatarFreeTouchRender.accept(new AvatarFreeTouches.Grant(token, UUID.randomUUID(), new ActionId("test:touch"), actor, target, 1, 1000, false, AvatarFreeTouches.Settings.DEFAULT, active), 100, version));
    }
    @AfterEach void reset() {ClientAvatarFreeTouchRender.reset();}
    @Test void exactSelectedBindingsPreserveCurrentBehavior() {
        for (int version : new int[]{AvatarFreeTouches.VERSION}) {
            accept(version);
            assertTrue(ClientAvatarFreeTouchRender.interested(binding(actor, 2)));
            assertTrue(ClientAvatarFreeTouchRender.interested(binding(target, 3)));
            assertTrue(ClientAvatarFreeTouchRender.interested(binding(target, 4)), "renew beyond minimum revision");
            assertNull(ClientAvatarFreeTouchRender.sample(binding(actor, 2), 1, 100), "initiator has ordinary base but no target reaction");
            var first = ClientAvatarFreeTouchRender.sample(binding(target, 3), 1, 100);
            assertNotNull(first);
            assertSame(first, ClientAvatarFreeTouchRender.sample(binding(target, 4), 1, 100.25), "renew keeps one frame sample");
            for (var ref : List.of(actor, target)) for (var mismatch : List.of(
                    changed(ref, UUID.randomUUID(), ref.actor(), ref.hash(), ref.revision()),
                    changed(ref, ref.token(), UUID.randomUUID(), ref.hash(), ref.revision()),
                    changed(ref, ref.token(), ref.actor(), "c".repeat(64), ref.revision()),
                    binding(ref, ref.revision() - 1))) {
                assertFalse(ClientAvatarFreeTouchRender.interested(mismatch));
                assertNull(ClientAvatarFreeTouchRender.sample(mismatch, 2, 100.25));
            }
        }
    }
    @Test void mismatchedBindingCannotAdvanceClearOrRetireExistingSample() {
        accept(AvatarFreeTouches.VERSION);var exact = binding(target, 3);
        var first = ClientAvatarFreeTouchRender.sample(exact, 1, 100);
        var takeover = changed(target, UUID.randomUUID(), target.actor(), target.hash(), 3);
        assertNull(ClientAvatarFreeTouchRender.sample(takeover, 0, 100), "older wrong frame must not clear history");
        assertSame(first, ClientAvatarFreeTouchRender.sample(exact, 1, 100));
        int[] retired = {0};ClientAvatarFreeTouchRender.release(token, 100, () -> retired[0]++);
        var released = ClientAvatarFreeTouchRender.sample(exact, 1, 100);
        assertNull(ClientAvatarFreeTouchRender.sample(takeover, 999, 300), "newer wrong frame must not expire old tail");
        assertSame(released, ClientAvatarFreeTouchRender.sample(exact, 1, 100));
        assertEquals(0, retired[0]);assertTrue(ClientAvatarFreeTouchRender.visualTail(target.token()));
        assertFalse(ClientAvatarFreeTouchRender.interested(binding(actor, 2)), "released initiator loses ordinary authority");
        assertTrue(ClientAvatarFreeTouchRender.interested(exact), "exact released target retains visual history");
    }
    @Test void bindingAwareTailKeepsInactiveAndReboundPolicy() {
        accept(AvatarFreeTouches.VERSION);var exact = binding(target, 3);ClientAvatarFreeTouchRender.sample(exact, 1, 100);
        int[] retired = {0};ClientAvatarFreeTouchRender.release(token, 100, () -> retired[0]++);
        boolean inactive = false, rebound = false;
        for (int frame = 2; frame < 75; frame++) {
            var sample = ClientAvatarFreeTouchRender.sample(exact, frame, 100 + (frame - 2) * .25);
            assertEquals(sample != null, ClientAvatarFreeTouchRender.foreground(target.token(), frame));
            assertSame(sample, ClientAvatarFreeTouchRender.sample(exact, frame, 100 + (frame - 2) * .25 + .1));
            if (sample == null) inactive = true;else if (inactive) rebound = true;
        }
        assertTrue(inactive);assertTrue(rebound);assertEquals(0, retired[0]);
    }
}
