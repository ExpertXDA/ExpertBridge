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

    enum ScreenFace {
        NORTH, SOUTH, EAST, WEST, UP, DOWN;

        /** Direction toward the viewer's right when looking at the front of the screen. */
        public ScreenFace right() {
            return switch (this) {
                case NORTH -> WEST;
                case EAST -> NORTH;
                case WEST -> SOUTH;
                case SOUTH, UP, DOWN -> EAST;
            };
        }

        public ScreenFace up() {
            return switch (this) {
                case UP -> NORTH;
                case DOWN -> SOUTH;
                default -> UP;
            };
        }
    }

    /**
     * The origin is the lower-left backing block, seen from the front. Width and height
     * are measured along the face's right and up directions. Depth is measured across
     * each block along its outward normal. Use 1 for a full block's outer face.
     */
    record BlockScreen(String dimension, int x, int y, int z, ScreenFace face,
                       int width, int height, double depth) {
        public BlockScreen(String dimension, int x, int y, int z, ScreenFace face, int width, int height) {
            this(dimension, x, y, z, face, width, height, 1);
        }

        public BlockScreen {
            Objects.requireNonNull(face);
            Visuals.resource(dimension);
            if (Math.abs((long) x) > 30_000_000 || Math.abs((long) z) > 30_000_000 || y < -4096 || y > 4096
                    || width < 1 || height < 1 || width > 32 || height > 32 || width * height > 256
                    || !Double.isFinite(depth) || depth < 0 || depth > 1)
                throw new IllegalArgumentException("Invalid block screen");
        }
    }

    /** A model node of an existing authored Visuals instance, rendered with its mesh UVs. */
    record MeshScreen(UUID instance, String node) {
        public MeshScreen {
            Objects.requireNonNull(instance);
            Visuals.key(node);
        }
    }

    enum Format {
        PCM_16K_MONO(Medium.AUDIO, 640),
        JPEG(Medium.VIDEO, 192 * 1024),
        /** An independent H.264 IDR access unit negotiated for native capture. */
        H264_IDR(Medium.VIDEO, 192 * 1024),
        PCM_48K_MONO(Medium.AUDIO, 1920);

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
            if (format == Format.H264_IDR || format == Format.PCM_48K_MONO || !Double.isFinite(radius) || radius < 0 || radius > 256 || !Float.isFinite(gain) || gain < 0 || gain > 2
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
                    || format.medium() == Medium.AUDIO && payload.length != format.limit())
                throw new IllegalArgumentException("Invalid multimedia frame");
            payload = payload.clone();
        }

        @Override public byte[] payload() { return payload.clone(); }
        public int size() { return payload.length; }
    }

    record Publication(UUID source, UUID player, Frame frame) { }

    interface Owner extends AutoCloseable {
        Channel open(Policy policy);

        /**
         * Receives microphone frames only from speech channels that delegate to this owner,
         * for players who explicitly grant both this observer and their current voice channel.
         */
        default Subscription observeSpeech(Consumer<Publication> consumer) {
            throw new UnsupportedOperationException("Shared speech observers unavailable");
        }

        /**
         * Marks a player eligible for configured server speech processing. Independent of raw
         * sharing consent. Applies only to channels that name this processor and clears on disconnect.
         */
        default void speechEligible(UUID player, boolean eligible) {
            throw new UnsupportedOperationException("Managed speech processing unavailable");
        }

        /** Sets a player's separate consent for this observer. Consent is cleared on disconnect. */
        default void speechConsent(UUID player, boolean allowed) {
            throw new UnsupportedOperationException("Shared speech observers unavailable");
        }
        @Override void close();
    }

    /** Server-thread admission for presenting an existing audio room in a provider menu. */
    interface VoiceMenu {
        String label();
        boolean visible(UUID viewer);
        boolean joined(UUID viewer);
        boolean join(UUID viewer);
        boolean leave(UUID viewer);
    }

    interface Channel extends AutoCloseable {
        UUID id();
        Policy policy();
        void access(UUID player, Access access);

        /** A null value withdraws the entry. The provider must recheck visibility before joining. */
        default void voiceMenu(VoiceMenu menu) {
            throw new UnsupportedOperationException("Provider room menus unavailable");
        }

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

        /** Enables short-lived speech activity for a direct voice channel. No audio is exposed. */
        default void trackSpeaking(boolean enabled) { }

        /** Returns active publishers audible to the viewer, plus their own voice activity. */
        default Set<UUID> activeSpeakers(UUID viewer) { return Set.of(); }

        /** Returns effective audio permissions, or null when this channel cannot report the endpoint state. */
        default Access effectiveAudioAccess(UUID player) { return null; }

        /**
         * Enables configured server-side processing by named plugins for their eligible players.
         * Microphone mute, publish access and transport selection still apply.
         */
        default void speechProcessors(Set<String> plugins) {
            throw new UnsupportedOperationException("Managed speech processing unavailable");
        }

        /** Allows named server plugins to receive separately authorized microphone frames. */
        default void speechDelegates(Set<String> plugins) {
            throw new UnsupportedOperationException("Shared speech observers unavailable");
        }

        /**
         * Presents this video channel on blocks. A null source selects the first visible
         * publisher. Presentation does not change grants. Closing the channel removes the screen.
         */
        default Screen screen(BlockScreen placement, UUID source) {
            throw new UnsupportedOperationException("Block screens unavailable on this adapter");
        }

        /**
         * Replaces the authored texture on one rendered mesh node while video is available.
         * A null source selects the first visible publisher. Presentation does not change grants.
         * Closing the returned handle or its channel restores the authored texture.
         */
        default Screen meshScreen(MeshScreen target, UUID source) {
            throw new UnsupportedOperationException("Mesh screens unavailable on this adapter");
        }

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

    interface Screen extends AutoCloseable {
        UUID id();
        @Override void close();
    }

    Capabilities capabilities(UUID player);
    Owner owner(String pluginName);
}
