package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Directional GM3/vanish policy is applied before a provider queue receives a frame. */
class MultimediaAudienceTest {
    @Test
    void spectatorSourceIsOnlyHeardBySpectatorAndHiddenSourceIsDenied() {
        UUID source = UUID.randomUUID();
        UUID spectator = UUID.randomUUID();
        UUID ordinary = UUID.randomUUID();
        var sourceEndpoint = new Endpoint();
        var spectatorEndpoint = new Endpoint();
        var ordinaryEndpoint = new Endpoint();
        try (var router = new MultimediaRouter(ignored -> { }, error -> { throw error; });
             var owner = router.owner("audience-test")) {
            router.connect(source, Multimedia.Medium.AUDIO, sourceEndpoint);
            router.connect(spectator, Multimedia.Medium.AUDIO, spectatorEndpoint);
            router.connect(ordinary, Multimedia.Medium.AUDIO, ordinaryEndpoint);
            var sourceState = new MultimediaRouter.AudienceState(true, Set.of(source));
            var ordinaryState = new MultimediaRouter.AudienceState(false, Set.of(source, ordinary));
            router.replaceVoiceAudience(Map.of(source, sourceState, ordinary, ordinaryState,
                    spectator, new MultimediaRouter.AudienceState(true, Set.of(source, spectator, ordinary))));
            var channel = owner.open(new Multimedia.Policy(Multimedia.Format.PCM_16K_MONO,
                    Multimedia.Routing.DIRECT, Multimedia.Category.SPEECH, 0, 1));
            channel.access(source, new Multimedia.Access(true, false));
            channel.access(spectator, new Multimedia.Access(false, true));
            channel.access(ordinary, new Multimedia.Access(false, true));

            assertTrue(router.publishPlayer(source, sourceEndpoint, channel.id(),
                    new Multimedia.Frame(Multimedia.Format.PCM_16K_MONO, 0, new byte[640]), false));
            assertEquals(1, spectatorEndpoint.offers.size());
            assertTrue(ordinaryEndpoint.offers.isEmpty());

            // Revoking visibility invalidates queued deliveries and blocks new ones.
            var queued = spectatorEndpoint.offers.getFirst();
            router.replaceVoiceAudience(Map.of(source, sourceState, ordinary, ordinaryState,
                    spectator, new MultimediaRouter.AudienceState(true, Set.of(spectator))));
            assertFalse(router.canDeliver(spectator, spectatorEndpoint, queued));
            assertTrue(router.publishPlayer(source, sourceEndpoint, channel.id(),
                    new Multimedia.Frame(Multimedia.Format.PCM_16K_MONO, 1, new byte[640]), false));
            assertEquals(1, spectatorEndpoint.offers.size());
        }
    }

    @Test
    void mutedCallDoesNotReturnMicrophoneToProximity() {
        UUID player = UUID.randomUUID();
        var endpoint = new Endpoint();
        try (var router = new MultimediaRouter(ignored -> { }, error -> { throw error; });
             var owner = router.owner("audience-test")) {
            router.connect(player, Multimedia.Medium.AUDIO, endpoint);
            var nearby = owner.open(new Multimedia.Policy(Multimedia.Format.PCM_16K_MONO,
                    Multimedia.Routing.SPATIAL, Multimedia.Category.SPEECH, 16, 1));
            var call = owner.open(new Multimedia.Policy(Multimedia.Format.PCM_16K_MONO,
                    Multimedia.Routing.DIRECT, Multimedia.Category.SPEECH, 0, 1));
            nearby.access(player, Multimedia.Access.BOTH);
            assertEquals(nearby.id(), router.selectedAudioChannel(player, endpoint));
            call.access(player, new Multimedia.Access(false, true));
            assertTrue(router.inManagedVoiceCall(player, endpoint));
            assertNull(router.selectedAudioChannel(player, endpoint));
            call.access(player, Multimedia.Access.BOTH);
            assertEquals(call.id(), router.selectedAudioChannel(player, endpoint));
            call.access(player, Multimedia.Access.NONE);
            assertEquals(nearby.id(), router.selectedAudioChannel(player, endpoint));
        }
    }

    @Test
    void spectatorListenerStillReceivesOrdinarySource() {
        UUID source = UUID.randomUUID();
        UUID spectator = UUID.randomUUID();
        var sourceEndpoint = new Endpoint();
        var spectatorEndpoint = new Endpoint();
        try (var router = new MultimediaRouter(ignored -> { }, error -> { throw error; });
             var owner = router.owner("audience-test")) {
            router.connect(source, Multimedia.Medium.AUDIO, sourceEndpoint);
            router.connect(spectator, Multimedia.Medium.AUDIO, spectatorEndpoint);
            router.replaceVoiceAudience(Map.of(source, new MultimediaRouter.AudienceState(false, Set.of(source)),
                    spectator, new MultimediaRouter.AudienceState(true, Set.of(source, spectator))));
            var channel = owner.open(new Multimedia.Policy(Multimedia.Format.PCM_16K_MONO,
                    Multimedia.Routing.DIRECT, Multimedia.Category.SPEECH, 0, 1));
            channel.access(source, new Multimedia.Access(true, false));
            channel.access(spectator, new Multimedia.Access(false, true));
            assertTrue(router.publishPlayer(source, sourceEndpoint, channel.id(),
                    new Multimedia.Frame(Multimedia.Format.PCM_16K_MONO, 0, new byte[640]), false));
            assertEquals(1, spectatorEndpoint.offers.size());
        }
    }

    private static final class Endpoint implements MultimediaRouter.Endpoint {
        final List<MultimediaRouter.Delivery> offers = new ArrayList<>();
        @Override public Multimedia.Provider provider() { return Multimedia.Provider.NATIVE; }
        @Override public void offer(MultimediaRouter.Delivery value) { offers.add(value); }
        @Override public void grant(UUID channel, Multimedia.Access access, Multimedia.Format format) { }
    }
}
