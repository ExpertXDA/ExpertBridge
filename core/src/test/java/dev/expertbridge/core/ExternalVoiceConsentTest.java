package dev.expertbridge.core;

import static dev.expertbridge.api.Multimedia.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExternalVoiceConsentTest {
    private static final class Endpoint implements MultimediaRouter.Endpoint {
        private final Provider provider;
        Endpoint(Provider provider) { this.provider = provider; }
        @Override public Provider provider() { return provider; }
        @Override public void offer(MultimediaRouter.Delivery delivery) { }
        @Override public void grant(UUID channel, Access access, Format format) { }
    }

    @Test void externalSpeechNeedsCurrentRoomConsentAtCaptureAndPublication() {
        var player = UUID.randomUUID();
        try (var router = new MultimediaRouter(unused -> { }, failure -> fail(failure))) {
            var owner = router.owner("VoiceDemo");
            var room = owner.open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
            var endpoint = new Endpoint(Provider.PLASMO_VOICE);
            var observations = new ArrayList<Publication>();
            room.subscribe(observations::add);
            room.access(player, Access.BOTH);
            router.connect(player, Medium.AUDIO, endpoint);

            assertFalse(router.allowExternalVoice(player, UUID.randomUUID()));
            assertFalse(router.externalVoiceRoom(player).sharing());
            long unconsented = router.externalVoiceToken(player, endpoint, room.id());
            assertEquals(0, unconsented);
            assertTrue(router.allowExternalVoice(player, room.id()));
            long consent = router.externalVoiceToken(player, endpoint, room.id());
            assertNotEquals(0, consent);
            assertTrue(router.publishExternalVoice(player, endpoint, room.id(), frame(1), unconsented));
            assertTrue(router.publishPlayer(player, endpoint, room.id(), frame(2), true));
            assertTrue(observations.isEmpty());
            assertTrue(router.publishExternalVoice(player, endpoint, room.id(), frame(3), consent));
            assertEquals(1, observations.size());
            assertEquals(player, observations.getFirst().player());

            router.revokeExternalVoice(player);
            assertTrue(router.allowExternalVoice(player, room.id()));
            assertTrue(router.publishExternalVoice(player, endpoint, room.id(), frame(4), consent));
            assertEquals(1, observations.size());
            long replacement = router.externalVoiceToken(player, endpoint, room.id());
            assertNotEquals(consent, replacement);
            room.access(player, new Access(false, true));
            assertFalse(router.publishExternalVoice(player, endpoint, room.id(), frame(5), replacement));
            room.access(player, Access.BOTH);
            assertFalse(router.externalVoiceRoom(player).sharing());
            assertTrue(router.publishExternalVoice(player, endpoint, room.id(), frame(6), replacement));
            assertEquals(1, observations.size());

            assertTrue(router.allowExternalVoice(player, room.id()));
            var other = new Endpoint(Provider.SIMPLE_VOICE_CHAT);
            router.connect(player, Medium.AUDIO, other);
            assertFalse(router.externalVoiceRoom(player).sharing());
            assertEquals(0, router.externalVoiceToken(player, other, room.id()));
        }
    }

    private static Frame frame(long sequence) {
        return new Frame(Format.PCM_16K_MONO, sequence, new byte[640]);
    }
}
