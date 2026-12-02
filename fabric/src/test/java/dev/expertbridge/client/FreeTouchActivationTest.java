package dev.expertbridge.client;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.*;

class FreeTouchActivationTest {
    final AvatarContacts.BindingRef a = new AvatarContacts.BindingRef(UUID.randomUUID(), UUID.randomUUID(), "a".repeat(64), 1);
    final AvatarContacts.BindingRef b = new AvatarContacts.BindingRef(UUID.randomUUID(), UUID.randomUUID(), "b".repeat(64), 3);
    final UUID token = UUID.randomUUID();
    AvatarFreeTouches.Grant grant() {
        return new AvatarFreeTouches.Grant(token, UUID.randomUUID(), new ActionId("test:touch"), a, b, 1, 1000,
                false, AvatarFreeTouches.Settings.DEFAULT, AvatarFreeTouches.State.IDLE);
    }
    Avatars.Binding binding(UUID token, UUID actor, String hash, long revision) {return new Avatars.Binding(token, actor, hash, revision);}
    Avatars.Binding target(long revision) {return binding(b.token(), b.actor(), b.hash(), revision);}
    @AfterEach void reset() {ClientAvatarFreeTouchRender.reset();}
    @Test void onlyExactAcceptedV2TargetActivates() {
        ClientAvatarFreeTouchRender.reset();
        assertFalse(ClientAvatarFreeTouchRender.activates(target(3)));
        assertTrue(ClientAvatarFreeTouchRender.accept(grant(), 100, AvatarFreeTouches.RELEASE_VERSION));
        assertTrue(ClientAvatarFreeTouchRender.activates(target(3)));
        assertTrue(ClientAvatarFreeTouchRender.activates(target(4)), "binding renew beyond minimum revision");
        assertFalse(ClientAvatarFreeTouchRender.activates(target(2)));
        assertFalse(ClientAvatarFreeTouchRender.activates(binding(UUID.randomUUID(), b.actor(), b.hash(), 3)));
        assertFalse(ClientAvatarFreeTouchRender.activates(binding(b.token(), UUID.randomUUID(), b.hash(), 3)));
        assertFalse(ClientAvatarFreeTouchRender.activates(binding(b.token(), b.actor(), "c".repeat(64), 3)));
        assertFalse(ClientAvatarFreeTouchRender.activates(binding(a.token(), a.actor(), a.hash(), 3)), "initiator is not target");
        assertNull(ClientAvatarFreeTouchRender.sample(b.actor(), 1, 100));
        assertTrue(ClientAvatarFreeTouchRender.foreground(b.token(), 1), "idle accepted grant still owns ordinary pose");
        assertTrue(ClientAvatarFreeTouchRender.activates(target(3)));
        ClientAvatarFreeTouchRender.stop(token);
        assertFalse(ClientAvatarFreeTouchRender.activates(target(3)));
    }
    @Test void oldGrantIsRejectedBeforeActivation() {for(int version:new int[]{1,2}){ClientAvatarFreeTouchRender.reset();assertFalse(ClientAvatarFreeTouchRender.accept(grant(),100,version));assertFalse(ClientAvatarFreeTouchRender.activates(target(3)));}}
    @Test void resetAndUnrelatedReplacementDoNotBorrowOldActorSlot() {
        ClientAvatarFreeTouchRender.reset();
        ClientAvatarFreeTouchRender.accept(grant(), 100, AvatarFreeTouches.RELEASE_VERSION);
        assertFalse(ClientAvatarFreeTouchRender.activates(binding(UUID.randomUUID(), b.actor(), b.hash(), 3)));
        ClientAvatarFreeTouchRender.reset();
        assertFalse(ClientAvatarFreeTouchRender.activates(target(3)));
    }
}
