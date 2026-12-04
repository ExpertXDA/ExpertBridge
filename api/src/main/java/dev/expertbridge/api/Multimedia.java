package dev.expertbridge.api;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Live media managed by a server plugin. Published payloads are defensive copies. */
public interface Multimedia {
    enum Medium { AUDIO, VIDEO }

    /** Declared by the client. A server cannot inspect the client's capture device. */
    enum VideoInput { CAMERA, SCREEN, OTHER }
    enum Routing { DIRECT, SPATIAL, BROADCAST }
    enum Provider { NATIVE, SIMPLE_VOICE_CHAT, PLASMO_VOICE }
    enum Category { SPEECH, MUSIC, EFFECT, PRESENTATION }

    enum Format {
        PCM_16K_MONO(Medium.AUDIO, 640),
        JPEG(Medium.VIDEO, 192 * 1024);

        private final Medium medium;
        private final int limit;

        Format(Medium medium, int limit) {
            this.medium = medium;
            this.limit = limit;
        }

        public Medium medium() { return medium; }
        public int limit() { return limit; }
    }

    record Capabilities(Set<Provider> availableAudio, Provider activeAudio, boolean video) {
        public Capabilities { availableAudio = Set.copyOf(availableAudio); }
    }

    record Policy(Format format, Routing routing, Category category, double radius, float gain) {
        public Policy {
            Objects.requireNonNull(format);
            Objects.requireNonNull(routing);
            Objects.requireNonNull(category);
            if (!Double.isFinite(radius) || radius < 0 || radius > 256 || !Float.isFinite(gain) || gain < 0 || gain > 2
                    || (routing == Routing.SPATIAL) != (radius > 0) || format.medium() == Medium.VIDEO && routing == Routing.SPATIAL)
                throw new IllegalArgumentException("Invalid multimedia channel policy");
        }
    }

    record Access(boolean publish, boolean receive) {
        public static final Access NONE = new Access(false, false);
        public static final Access BOTH = new Access(true, true);
    }

    record Position(String dimension, double x, double y, double z) {
        public Position {
            Objects.requireNonNull(dimension);
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("Invalid multimedia position");
        }
    }

    /** PCM is signed little endian mono, with one 20 ms frame per publication. */
    record Frame(Format format, long sequence, byte[] payload) {
        public Frame {
            Objects.requireNonNull(format);
            Objects.requireNonNull(payload);
            if (sequence < 0 || payload.length == 0 || payload.length > format.limit()
                    || format == Format.PCM_16K_MONO && payload.length != format.limit())
                throw new IllegalArgumentException("Invalid multimedia frame");
            payload = payload.clone();
        }

        @Override public byte[] payload() { return payload.clone(); }
        public int size() { return payload.length; }
    }

    record Publication(UUID source, UUID player, Frame frame) { }

    interface Owner extends AutoCloseable {
        Channel open(Policy policy);
        @Override void close();
    }

    interface Channel extends AutoCloseable {
        UUID id();
        Policy policy();
        void access(UUID player, Access access);

        /** Updates a viewer's grants and excluded player publishers for this channel together. */
        default void access(UUID player, Access access, Set<UUID> excludedPublishers) {
            if (!excludedPublishers.isEmpty()) throw new UnsupportedOperationException("Publisher exclusion unavailable");
            access(player, access);
        }
        /** Atomically sets video permissions and the viewer's exclusions. */
        default void videoAccess(UUID player, Access access, Set<VideoInput> allowedInputs, Set<UUID> excludedPublishers) {
            access(player, new Access(access.publish() && Set.copyOf(allowedInputs).equals(Set.of(VideoInput.values())),
                    access.receive()), excludedPublishers);
        }

        Source source();

        /**
         * Receives programmatic frames and frames explicitly shared by their author for this channel.
         * The callback runs on the publishing thread. Queue slow work and schedule all world access
         * on the platform's owning thread.
         */
        Subscription subscribe(Consumer<Publication> consumer);
        @Override void close();
    }

    interface Source extends AutoCloseable {
        UUID id();
        void position(Position position);
        boolean publish(Frame frame);
        @Override void close();
    }

    Capabilities capabilities(UUID player);
    Owner owner(String pluginName);
}
