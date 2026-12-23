package dev.expertbridge.api;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Server-thread sequences with one start tick for the entire audience. Clients control
 * optional presentation and reduced motion. A timed server event runs independently of
 * a viewer's client capabilities and presentation preferences.
 */
public interface Cinematics {
    int VERSION = 1;
    int MAX_TICKS = 12_000;
    int MAX_CUES = 32;
    int MAX_AUDIENCE = 128;
    int MAX_VIEWER_RUNS = 4;

    boolean supported(UUID viewer);

    /** Registers the consuming plugin by its plugin name. Close the owner on disable. */
    Owner register(String pluginName);

    interface Owner extends AutoCloseable {
        /** A new run always starts from tick zero after the common lead time. */
        Run play(Program program, Set<UUID> audience, int leadTicks);

        @Override
        void close();
    }

    interface Run extends AutoCloseable {
        UUID id();
        long startTick();
        boolean active();

        /** Ends the sequence promptly and retires all of its effects. */
        @Override
        void close();
    }

    sealed interface Cue permits Caption, Screen, Environment, Audio, Particles {
        int at();
        int length();
    }

    enum Transition {
        CUT,
        FADE,
        SLIDE_UP;

        public double envelope(double age, int length) {
            double edge = Math.min(8, length / 2.0);
            return this == CUT ? 1 : Math.clamp(Math.min(age, length - age) / edge, 0, 1);
        }
    }

    /** Text position is a fraction of GUI height in percent. */
    record Caption(int at, int length, String text, int color, int screenY, Transition transition) implements Cue {
        public Caption {
            interval(at, length);
            Objects.requireNonNull(transition);
            if (text.isBlank() || text.length() > 256 || screenY < 10 || screenY > 90)
                throw new IllegalArgumentException("Invalid cinematic caption");
        }
    }

    /** Interpolates a viewer-local screen tint between two ARGB colors. */
    record Screen(int at, int length, int from, int to, Transition transition) implements Cue {
        public Screen {
            interval(at, length);
            Objects.requireNonNull(transition);
        }
    }

    /** Changes the viewer's rendered sky and horizon colors while the cue is active. */
    record Environment(int at, int length, int from, int to, Transition transition) implements Cue {
        public Environment {
            interval(at, length);
            Objects.requireNonNull(transition);
        }
    }

    enum Channel { SOUND, MUSIC }

    /** A vanilla or installed resource-pack sound event. It is stopped at the end of the cue. */
    record Audio(int at, int length, String sound, Channel channel,
                 float volume, float pitch, boolean loop) implements Cue {
        public Audio {
            interval(at, length);
            Visuals.resource(sound);
            Objects.requireNonNull(channel);
            if (!Float.isFinite(volume) || volume < 0 || volume > 1
                    || !Float.isFinite(pitch) || pitch < 0.25f || pitch > 4)
                throw new IllegalArgumentException("Invalid cinematic audio");
        }
    }

    enum ParticleShape { RING, SPIRAL, COLUMN }

    /** A client-side emitter. Retiring the cue removes the particles it spawned. */
    record Particles(int at, int length, Visuals.Vec origin, ParticleShape shape, int color,
                     float radius, float height, float scale, int count, int cadence) implements Cue {
        public Particles {
            interval(at, length);
            Objects.requireNonNull(origin);
            Objects.requireNonNull(shape);
            if (!Float.isFinite(radius) || radius < 0 || radius > 32
                    || !Float.isFinite(height) || height < 0 || height > 32
                    || !Float.isFinite(scale) || scale < 0.1f || scale > 4
                    || count < 1 || count > 24 || cadence < 2 || cadence > 200)
                throw new IllegalArgumentException("Invalid cinematic particles");
        }
    }

    record Context(UUID run, long startTick, Set<UUID> audience) {
        public Context {
            Objects.requireNonNull(run);
            audience = Set.copyOf(audience);
        }
    }

    record Event(int at, Consumer<Context> action) {
        public Event {
            if (at < 0 || at >= MAX_TICKS) throw new IllegalArgumentException("Invalid cinematic event time");
            Objects.requireNonNull(action);
        }
    }

    record View(Context context, UUID viewer, int elapsedTicks, boolean reducedMotion) {}

    @FunctionalInterface
    interface Lease extends AutoCloseable {
        @Override
        void close();
    }

    @FunctionalInterface
    interface Effect {
        /** Acquires a viewer-specific effect, for example a WorldVisuals program or an animated mesh. */
        Lease open(View view);
    }

    /** A presentation interval with deterministic cleanup on expiry, cancellation and viewer loss. */
    record Track(int at, int length, Effect effect) {
        public Track {
            interval(at, length);
            Objects.requireNonNull(effect);
        }
    }

    /**
     * The dimension fences viewer presentation. Events belong to the run and receive its
     * original audience, even when a viewer changes dimension or declines presentation.
     */
    record Program(String dimension, int length, boolean optional, List<Cue> cues,
                   List<Track> tracks, List<Event> events) {
        public Program {
            Visuals.resource(dimension);
            if (length < 1 || length > MAX_TICKS) throw new IllegalArgumentException("Invalid cinematic length");
            cues = List.copyOf(cues);
            tracks = List.copyOf(tracks);
            events = List.copyOf(events);
            if (cues.size() > MAX_CUES || tracks.size() > 16 || events.size() > 64
                    || cues.isEmpty() && tracks.isEmpty() && events.isEmpty())
                throw new IllegalArgumentException("Cinematic track budget");
            if (cues.stream().anyMatch(c -> c.at() + c.length() > length)
                    || tracks.stream().anyMatch(t -> t.at() + t.length() > length)
                    || events.stream().anyMatch(e -> e.at() >= length))
                throw new IllegalArgumentException("Cinematic track extends beyond its program");
            events = events.stream().sorted(Comparator.comparingInt(Event::at)).toList();
        }

        public Program(String dimension, int length, boolean optional, List<Cue> cues) {
            this(dimension, length, optional, cues, List.of(), List.of());
        }
    }

    private static void interval(int at, int length) {
        if (at < 0 || at >= MAX_TICKS || length < 1 || length > MAX_TICKS - at)
            throw new IllegalArgumentException("Invalid cinematic interval");
    }
}
