package dev.expertbridge.core;

import static dev.expertbridge.api.Multimedia.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExternalVoiceConsentTest {
    private static final class Endpoint implements MultimediaRouter.Endpoint {
        private final Provider provider;
        private final ArrayList<MultimediaRouter.Delivery> received = new ArrayList<>();
        private final boolean fullBand;
        private Format granted;
        Endpoint(Provider provider) { this(provider, false); }
        Endpoint(Provider provider, boolean fullBand) {
            this.provider = provider;
            this.fullBand = fullBand;
        }
        @Override public Provider provider() { return provider; }
        @Override public boolean supportsPcm48() { return fullBand; }
        @Override public void offer(MultimediaRouter.Delivery delivery) { received.add(delivery); }
        @Override public void grant(UUID channel, Access access, Format format) { granted = format; }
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

    @Test void delegatedSpeechRequiresRoomAndObserverConsent() {
        var player = UUID.randomUUID();
        try (var router = new MultimediaRouter(unused -> {}, failure -> fail(failure))) {
            var room = router.owner("Rooms").open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
            var observer = router.owner("Recognizer");
            var external = new Endpoint(Provider.SIMPLE_VOICE_CHAT);
            var received = new ArrayList<Publication>();
            try (var subscription = observer.observeSpeech(received::add)) {
                room.access(player, Access.BOTH);
                router.connect(player, Medium.AUDIO, external);
                assertTrue(router.allowExternalVoice(player, room.id()));
                long token = router.externalVoiceToken(player, external, room.id());
                assertTrue(router.publishExternalVoice(player, external, room.id(), frame(1), token));
                assertTrue(received.isEmpty());
                room.speechDelegates(Set.of("Recognizer"));
                assertTrue(router.publishExternalVoice(player, external, room.id(), frame(2), token));
                observer.speechConsent(player, true);
                assertTrue(router.publishExternalVoice(player, external, room.id(), frame(3), 0));
                assertTrue(received.isEmpty());
                assertTrue(router.publishExternalVoice(player, external, room.id(), frame(4), token));
                assertEquals(1, received.size());
                assertEquals(player, received.getFirst().player());
                observer.speechConsent(player, false);
                assertTrue(router.publishExternalVoice(player, external, room.id(), frame(5), token));
                observer.speechConsent(player, true);
                room.speechDelegates(Set.of());
                assertTrue(router.publishExternalVoice(player, external, room.id(), frame(6), token));
                assertEquals(1, received.size());
            }
        }
    }

    @Test void processorsReceiveOnlyEligibleUnmutedPlayersWithoutRawSharing() {
        var player = UUID.randomUUID();
        try (var router = new MultimediaRouter(unused -> {}, failure -> fail(failure))) {
            var owner = router.owner("Rooms");
            var room = owner.open(new Policy(Format.PCM_16K_MONO, Routing.SPATIAL, Category.SPEECH, 16, 1));
            var processor = router.owner("Recognizer");
            var unrelated = router.owner("Unrelated");
            var processed = new ArrayList<Publication>();
            var raw = new ArrayList<Publication>();
            room.subscribe(raw::add);
            processor.observeSpeech(processed::add);
            unrelated.observeSpeech(raw::add);
            room.speechProcessors(Set.of("Recognizer"));
            room.access(player, Access.BOTH);
            var external = new Endpoint(Provider.SIMPLE_VOICE_CHAT);
            router.connect(player, Medium.AUDIO, external);
            unrelated.speechEligible(player, true);
            router.position(player, new Position("minecraft:overworld", 0, 64, 0));

            assertTrue(router.publishExternalVoice(player, external, room.id(), frame(1), 0));
            assertTrue(processed.isEmpty());
            processor.speechEligible(player, true);
            assertTrue(router.publishExternalVoice(player, external, room.id(), frame(2), 0));
            assertEquals(1, processed.size());
            assertTrue(raw.isEmpty());

            router.controls(player, true, false);
            assertFalse(router.publishExternalVoice(player, external, room.id(), frame(3), 0));
            router.controls(player, false, false);
            var nativeClient = new Endpoint(Provider.NATIVE);
            router.connect(player, Medium.AUDIO, nativeClient);
            assertTrue(router.publishPlayer(player, nativeClient, room.id(), frame(4), false));
            assertEquals(2, processed.size());
            processor.speechEligible(player, false);
            assertTrue(router.publishPlayer(player, nativeClient, room.id(), frame(5), false));
            assertEquals(2, processed.size());
            assertTrue(raw.isEmpty());
        }
    }

    @Test void excludingAPlayerDropsQueuedVoiceOnlyForThatListenerAndChannel() {
        var speaker = UUID.randomUUID();
        var listener = UUID.randomUUID();
        var bystander = UUID.randomUUID();
        var send = new Endpoint(Provider.NATIVE);
        var hear = new Endpoint(Provider.PLASMO_VOICE);
        var other = new Endpoint(Provider.SIMPLE_VOICE_CHAT);
        var policy = new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1);
        try (var router = new MultimediaRouter(unused -> { }, failure -> fail(failure))) {
            var owner = router.owner("VoiceDemo");
            var room = owner.open(policy);
            var separate = router.owner("OtherPlugin").open(policy);
            router.connect(speaker, Medium.AUDIO, send);
            router.connect(listener, Medium.AUDIO, hear);
            router.connect(bystander, Medium.AUDIO, other);
            for (var channel : java.util.List.of(room, separate)) {
                channel.access(speaker, Access.BOTH);
                channel.access(listener, Access.BOTH);
                channel.access(bystander, Access.BOTH);
            }
            assertTrue(router.publishPlayer(speaker, send, room.id(), frame(1), false));
            var queued = hear.received.getLast();
            var unrelated = other.received.getLast();
            room.access(listener, Access.BOTH, Set.of(speaker));
            assertFalse(router.canDeliver(listener, hear, queued));
            assertTrue(router.canDeliver(bystander, other, unrelated));
            assertTrue(router.publishPlayer(speaker, send, room.id(), frame(2), false));
            assertEquals(1, hear.received.size());
            assertEquals(2, other.received.size());
            assertTrue(router.publishPlayer(speaker, send, separate.id(), frame(3), false));
            assertEquals(separate.id(), hear.received.getLast().channel());

            room.access(listener, Access.BOTH, Set.of());
            assertFalse(router.canDeliver(listener, hear, queued));
            assertTrue(router.publishPlayer(speaker, send, room.id(), frame(4), false));
            assertTrue(router.canDeliver(listener, hear, hear.received.getLast()));
        }
    }

    @Test void speakingFollowsAudibleRoomMembershipAndExpires() {
        var time = new java.util.concurrent.atomic.AtomicLong();
        var speaker = UUID.randomUUID();
        var listener = UUID.randomUUID();
        var stranger = UUID.randomUUID();
        var send = new Endpoint(Provider.PLASMO_VOICE);
        var receive = new Endpoint(Provider.SIMPLE_VOICE_CHAT);
        try (var router = new MultimediaRouter(unused -> { }, failure -> fail(failure), time::get)) {
            var room = router.owner("VoiceDemo").open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
            room.trackSpeaking(true);
            router.connect(speaker, Medium.AUDIO, send);
            router.connect(listener, Medium.AUDIO, receive);
            room.access(speaker, Access.BOTH);
            room.access(listener, Access.BOTH);
            assertTrue(router.publishPlayer(speaker, send, room.id(), frame(1), false));
            assertTrue(room.activeSpeakers(listener).isEmpty());

            time.set(100_000_000L);
            byte[] wave = new byte[Format.PCM_16K_MONO.limit()];
            for (int i = 1; i < wave.length; i += 2) wave[i] = 4;
            assertTrue(router.publishExternalVoice(speaker, send, room.id(), new Frame(Format.PCM_16K_MONO, 2, wave), 0));
            assertEquals(Set.of(speaker), room.activeSpeakers(listener));
            assertTrue(room.activeSpeakers(stranger).isEmpty());

            room.access(listener, Access.BOTH, Set.of(speaker));
            assertTrue(room.activeSpeakers(listener).isEmpty());
            assertEquals(Set.of(speaker), room.activeSpeakers(speaker));
            room.access(listener, Access.BOTH, Set.of());
            assertEquals(Set.of(speaker), room.activeSpeakers(listener));
            time.set(800_000_000L);
            assertTrue(room.activeSpeakers(listener).isEmpty());

            assertTrue(router.publishExternalVoice(speaker, send, room.id(), new Frame(Format.PCM_16K_MONO, 3, wave), 0));
            room.access(speaker, new Access(false, true));
            assertTrue(room.activeSpeakers(listener).isEmpty());
        }
    }

    @Test void restrictedVideoKindsAreDeniedBeforeDistribution() {
        var publisher = UUID.randomUUID();
        var viewer = UUID.randomUUID();
        var sender = new Endpoint(Provider.NATIVE);
        var receiver = new Endpoint(Provider.NATIVE);
        try (var router = new MultimediaRouter(unused -> {}, error -> fail(error))) {
            var room = router.owner("VideoDemo").open(new Policy(Format.JPEG, Routing.DIRECT, Category.PRESENTATION, 0, 1));
            router.connect(publisher, Medium.VIDEO, sender);
            router.connect(viewer, Medium.VIDEO, receiver);
            room.access(publisher, Access.BOTH);
            room.access(viewer, Access.BOTH);
            var frame = new Frame(Format.JPEG, 1, new byte[] {1});
            assertTrue(router.publishVideo(publisher, sender, room.id(), frame, false, VideoInput.CAMERA));
            var queued = receiver.received.getLast();
            room.videoAccess(publisher, Access.BOTH, Set.of(VideoInput.SCREEN), Set.of());
            assertFalse(router.canDeliver(viewer, receiver, queued));
            var next = new Frame(Format.JPEG, 2, new byte[] {1});
            assertFalse(router.publishPlayer(publisher, sender, room.id(), next, false));
            assertFalse(router.publishVideo(publisher, sender, room.id(), next, false, VideoInput.CAMERA));
            assertFalse(router.publishVideo(publisher, sender, room.id(), next, false, VideoInput.OTHER));
            assertTrue(router.publishVideo(publisher, sender, room.id(), next, false, VideoInput.SCREEN));
            assertEquals(2, receiver.received.size());
        }
    }

    @Test void stockVoiceGroupModesKeepTheirProximityBoundaries() {
        var publisher = UUID.randomUUID();
        var member = UUID.randomUUID();
        var neighbor = UUID.randomUUID();
        var source = new Endpoint(Provider.SIMPLE_VOICE_CHAT);
        var listener = new Endpoint(Provider.SIMPLE_VOICE_CHAT);
        var outsider = new Endpoint(Provider.PLASMO_VOICE);
        try (var router = new MultimediaRouter(unused -> {}, error -> fail(error))) {
            var owner = router.owner("VoiceDemo");
            var spatial = owner.open(new Policy(Format.PCM_16K_MONO, Routing.SPATIAL, Category.SPEECH, 48, 1));
            router.connect(publisher, Medium.AUDIO, source);
            router.connect(member, Medium.AUDIO, listener);
            router.connect(neighbor, Medium.AUDIO, outsider);
            for (var player : java.util.List.of(publisher, member, neighbor)) {
                spatial.access(player, Access.BOTH);
                router.position(player, new Position("minecraft:overworld", 0, 0, 0));
            }
            long sequence = 0;
            for (var mode : MultimediaRouter.CompatibilityGroup.values()) {
                listener.received.clear();
                outsider.received.clear();
                try (var group = router.openCompatibilityGroup(owner, mode)) {
                    group.access(publisher, Access.BOTH);
                    group.access(member, Access.BOTH);
                    assertTrue(router.publishExternalVoice(publisher, source, group.id(), frame(++sequence), 0));
                    assertEquals(java.util.List.of(group.id()), listener.received.stream().map(MultimediaRouter.Delivery::channel).toList());
                    assertEquals(mode == MultimediaRouter.CompatibilityGroup.OPEN ? 1 : 0, outsider.received.size());

                    var pending = listener.received.getFirst();
                    assertTrue(router.publishExternalVoice(neighbor, outsider, spatial.id(), frame(++sequence), 0));
                    assertEquals(mode == MultimediaRouter.CompatibilityGroup.ISOLATED ? 1 : 2, listener.received.size());
                    assertFalse(router.publishExternalVoice(publisher, source, spatial.id(), frame(++sequence), 0));

                    try (var call = owner.open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1))) {
                        call.access(publisher, Access.BOTH);
                        assertEquals(call.id(), router.selectedAudioChannel(publisher, source));
                        assertFalse(router.canDeliver(member, listener, pending));
                    }
                }
            }
        }
    }

    @Test void fullBandVoiceKeepsSamplesAndAdaptsToLegacyReceiversAndObservers() {
        var speaker = UUID.randomUUID();
        var listener = UUID.randomUUID();
        var fallback = UUID.randomUUID();
        var source = new Endpoint(Provider.NATIVE, true);
        var upgraded = new Endpoint(Provider.PLASMO_VOICE, true);
        var legacy = new Endpoint(Provider.NATIVE);
        var raw = new ArrayList<Publication>();
        try (var router = new MultimediaRouter(unused -> {}, failure -> fail(failure))) {
            var owner = router.owner("Voices");
            var channel = owner.open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
            channel.subscribe(raw::add);
            router.connect(speaker, Medium.AUDIO, source);
            router.connect(listener, Medium.AUDIO, upgraded);
            router.connect(fallback, Medium.AUDIO, legacy);
            for (var player : Set.of(speaker, listener, fallback)) channel.access(player, Access.BOTH);
            assertEquals(Format.PCM_48K_MONO, source.granted);
            assertEquals(Format.PCM_16K_MONO, legacy.granted);

            short[] samples = new short[960];
            for (int i = 0; i < samples.length; i++) samples[i] = (short) Math.round(12_000 * Math.sin(i * 2 * Math.PI * 10_000 / 48_000));
            var encoded = VoicePcm.encode48k(samples, 1);
            for (int i = 0; i < 50; i++)
                assertTrue(router.publishPlayer(speaker, source, channel.id(), new Frame(Format.PCM_48K_MONO, i, encoded), true));
            var high = upgraded.received.getLast().publication().frame();
            assertEquals(Format.PCM_48K_MONO, high.format());
            assertArrayEquals(samples, VoicePcm.decode48k(high, 1));
            var downsampled = legacy.received.getLast().publication().frame();
            assertEquals(Format.PCM_16K_MONO, downsampled.format());
            assertArrayEquals(VoicePcm.legacy(high).payload(), downsampled.payload());
            assertArrayEquals(downsampled.payload(), raw.getLast().frame().payload());
            assertFalse(router.publishPlayer(fallback, legacy, channel.id(), new Frame(Format.PCM_48K_MONO, 0, encoded), true));
        }
    }

    private static Frame frame(long sequence) {
        return new Frame(Format.PCM_16K_MONO, sequence, new byte[640]);
    }
}
