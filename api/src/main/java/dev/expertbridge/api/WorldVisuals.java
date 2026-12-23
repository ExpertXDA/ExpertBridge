package dev.expertbridge.api;

import java.util.*;
import java.util.function.Consumer;

/** Generic cosmetic primitives and bounded local programs. Never executes gameplay or arbitrary code. */
public interface WorldVisuals {
    /** Exact registered program bytes for profile declarations. */
    default java.util.Optional<String> programDigest(ActionId program) { return java.util.Optional.empty(); }
    int VERSION = 1;
    String NATIVE_FORMAT = "minecraft:1.21.11";
    int MAX_FRAME_BYTES = 256 * 1024, MAX_OPERATIONS = 4096, MAX_POINTS = 2048;
    int MAX_PARAMETERS = 64, MAX_EXPRESSIONS = 96, MAX_EMITTERS = 64;

    /** WIND_CHARGE is an explicit frame-only cosmetic projection, never a server projectile. */
    enum DisplayKind { BLOCK, ITEM, TEXT, WIND_CHARGE, PLAYER_IMPRINT, CUSTOM_BLOCK }
    enum Clock { REALTIME, SERVER_TICKS }
    enum Op {
        CONSTANT, PARAMETER, TIME, INDEX, RANDOM,
        ADD, SUBTRACT, MULTIPLY, DIVIDE, MODULO, MINIMUM, MAXIMUM,
        SIN, COS, ABS, FLOOR, SQRT, NEGATE, ATAN2, LESS, SELECT, CLAMP, EXP, SMOOTHERSTEP
    }

    /** Postfix expression: TIME is source-clock seconds, INDEX is the emitter's point index. */
    record Term(Op op, double value, int parameter) {
        public Term {
            Objects.requireNonNull(op);
            finite(value);
            if (parameter < 0 || parameter >= MAX_PARAMETERS) throw new IllegalArgumentException("Parameter index");
        }
        public static Term constant(double value) { return new Term(Op.CONSTANT, value, 0); }
        public static Term parameter(int index) { return new Term(Op.PARAMETER, 0, index); }
        public static Term operation(Op op) { return new Term(op, 0, 0); }
    }

    record Expr(List<Term> terms) {
        public Expr {
            terms = List.copyOf(terms);
            if (terms.isEmpty() || terms.size() > MAX_EXPRESSIONS) throw new IllegalArgumentException("Expression bounds");
            int stack = 0;
            for (Term term : terms) {
                int inputs = switch (term.op()) {
                    case CONSTANT, PARAMETER, TIME, INDEX, RANDOM -> 0;
                    case SIN, COS, ABS, FLOOR, SQRT, NEGATE, EXP, SMOOTHERSTEP -> 1;
                    case SELECT, CLAMP -> 3;
                    default -> 2;
                };
                if (stack < inputs) throw new IllegalArgumentException("Expression stack underflow");
                stack += 1 - inputs;
                if (stack > 32) throw new IllegalArgumentException("Expression stack limit");
            }
            if (stack != 1) throw new IllegalArgumentException("Expression must return one value");
        }
        public static Expr constant(double value) { return new Expr(List.of(Term.constant(value))); }
        public static Expr parameter(int index) { return new Expr(List.of(Term.parameter(index))); }
    }

    record Point(Expr x, Expr y, Expr z) {
        public Point { Objects.requireNonNull(x); Objects.requireNonNull(y); Objects.requireNonNull(z); }
        public static Point fixed(double x, double y, double z) {
            return new Point(Expr.constant(x), Expr.constant(y), Expr.constant(z));
        }
    }

    record Quaternion(Expr x, Expr y, Expr z, Expr w) {
        public Quaternion {
            Objects.requireNonNull(x); Objects.requireNonNull(y); Objects.requireNonNull(z); Objects.requireNonNull(w);
        }
        public static Quaternion identity() {
            return new Quaternion(Expr.constant(0), Expr.constant(0), Expr.constant(0), Expr.constant(1));
        }
    }

    record Pose(Point translation, Quaternion left, Point scale, Quaternion right, boolean centered) {
        public Pose(Point translation, Quaternion left, Point scale, Quaternion right) {
            this(translation, left, scale, right, false);
        }
        public Pose {
            Objects.requireNonNull(translation); Objects.requireNonNull(left);
            Objects.requireNonNull(scale); Objects.requireNonNull(right);
        }
        public static Pose identity() {
            return new Pose(Point.fixed(0,0,0), Quaternion.identity(), Point.fixed(1,1,1), Quaternion.identity());
        }
    }

    /** Exact ClientboundLevelParticlesPacket body encoded by the matching native registry codec. */
    record Particle(byte[] payload) {
        public Particle { payload = bytes(payload, 8192); }
        @Override public byte[] payload() { return payload.clone(); }
    }

    /** Exact display entity-data packet; original network entity ID is ignored, metadata is allowlisted. */
    record DisplayTemplate(DisplayKind kind, byte[] metadata) {
        public DisplayTemplate { Objects.requireNonNull(kind); metadata = bytes(metadata, 65_536); }
        @Override public byte[] metadata() { return metadata.clone(); }
    }

    record Display(UUID id, DisplayTemplate template, Visuals.Vec position, float yaw, float pitch,
                   boolean interpolate) {
        public Display {
            Objects.requireNonNull(id); Objects.requireNonNull(template); Objects.requireNonNull(position);
            finite(yaw); finite(pitch);
            if (template.kind() == DisplayKind.CUSTOM_BLOCK && (interpolate || yaw != 0 || pitch != 0
                    || position.x() != Math.floor(position.x()) + .5 || position.y() != Math.floor(position.y()) + .5
                    || position.z() != Math.floor(position.z()) + .5))
                throw new IllegalArgumentException("A custom block model must stay centred on one block");
        }
    }

    /** One logical frame; rejection is atomic and the caller retains its vanilla fallback. */
    record Frame(UUID scope, long generation, long tick, String dimension, boolean replace,
                 List<Particle> particles, List<Display> displays, List<UUID> removals, int leaseMillis) {
        public Frame {
            Objects.requireNonNull(scope); identity(generation); Visuals.resource(dimension);
            if (tick < 0) throw new IllegalArgumentException("Frame tick");
            particles = List.copyOf(particles); displays = List.copyOf(displays); removals = List.copyOf(removals);
            lease(leaseMillis);
            if (particles.size() + displays.size() + removals.size() > MAX_OPERATIONS)
                throw new IllegalArgumentException("Frame operation limit");
            Set<UUID> ids = new HashSet<>();
            for (Display display : displays) if (!ids.add(display.id())) throw new IllegalArgumentException("Duplicate display");
            for (UUID id : removals) if (!ids.add(id)) throw new IllegalArgumentException("Conflicting display operation");
        }
    }

    sealed interface Emitter permits ParticleEmitter, DisplayEmitter, LineEmitter {
        int points();
        Expr enabled();
    }

    /** Palette entry retains native count/offset/speed unless an override expression is supplied. */
    record ParticleEmitter(int points, int everyTicks, Expr enabled, Expr palette,
                           Point position, Point offsets, Expr count, Expr speed) implements Emitter {
        public ParticleEmitter {
            WorldVisuals.points(points); Objects.requireNonNull(enabled); Objects.requireNonNull(palette); Objects.requireNonNull(position);
            if (everyTicks < 1 || everyTicks > 1200) throw new IllegalArgumentException("Particle cadence");
        }
    }

    record DisplayEmitter(int points, Expr enabled, Expr palette, Point position, Pose transform, int everyTicks)
            implements Emitter {
        public DisplayEmitter(int points, Expr enabled, Expr palette, Point position, Pose transform) {
            this(points, enabled, palette, position, transform, 2);
        }
        public DisplayEmitter {
            WorldVisuals.points(points); Objects.requireNonNull(enabled); Objects.requireNonNull(palette);
            Objects.requireNonNull(position); Objects.requireNonNull(transform);
            if (everyTicks < 1 || everyTicks > 1200) throw new IllegalArgumentException("Display cadence");
        }
    }

    /** A native display aligned between two endpoints, with explicitly supplied overlap and width. */
    record LineEmitter(int points, Expr enabled, Expr palette, Point from, Point to, Expr width,
                       double overlap, int everyTicks) implements Emitter {
        public LineEmitter(int points, Expr enabled, Expr palette, Point from, Point to, Expr width, double overlap) {
            this(points, enabled, palette, from, to, width, overlap, 2);
        }
        public LineEmitter {
            WorldVisuals.points(points); Objects.requireNonNull(enabled); Objects.requireNonNull(palette);
            Objects.requireNonNull(from); Objects.requireNonNull(to); Objects.requireNonNull(width);
            finite(overlap);
            if (Math.abs(overlap) > 1) throw new IllegalArgumentException("Line overlap");
            if (everyTicks < 1 || everyTicks > 1200) throw new IllegalArgumentException("Line cadence");
        }
    }

    record Program(ActionId id, List<Particle> particles, List<DisplayTemplate> displays,
                   List<Emitter> emitters) {
        public Program {
            Objects.requireNonNull(id); particles = List.copyOf(particles); displays = List.copyOf(displays);
            emitters = List.copyOf(emitters);
            if (particles.size() > 64 || displays.size() > 64 || emitters.isEmpty() || emitters.size() > MAX_EMITTERS)
                throw new IllegalArgumentException("Program bounds");
            if(displays.stream().anyMatch(template->template.kind()==DisplayKind.WIND_CHARGE
                    || template.kind()==DisplayKind.PLAYER_IMPRINT || template.kind()==DisplayKind.CUSTOM_BLOCK))
                throw new IllegalArgumentException("Cosmetic entity projections are frame-only");
            if (emitters.stream().mapToInt(Emitter::points).sum() > MAX_OPERATIONS)
                throw new IllegalArgumentException("Program primitive budget");
        }
    }

    /** State is authoritative source time. Updating it never creates another gameplay activation. */
    record State(UUID instance, long generation, ActionId program, String dimension,
                 Visuals.Vec anchor, Visuals.Rotation rotation, long elapsedMillis,
                 double rate, Clock clock, long seed, List<Double> parameters, int leaseMillis, Visuals.Attachment attachment) {
        public State(UUID instance, long generation, ActionId program, String dimension,
                Visuals.Vec anchor, Visuals.Rotation rotation, long elapsedMillis, double rate,
                Clock clock, long seed, List<Double> parameters, int leaseMillis) {
            this(instance, generation, program, dimension, anchor, rotation, elapsedMillis,
                    rate, clock, seed, parameters, leaseMillis, null);
        }
        public State {
            Objects.requireNonNull(instance); identity(generation); Objects.requireNonNull(program);
            Visuals.resource(dimension); Objects.requireNonNull(anchor); Objects.requireNonNull(rotation);
            if (elapsedMillis < 0) throw new IllegalArgumentException("Negative program age");
            finite(rate); if (rate < 0 || rate > 32) throw new IllegalArgumentException("Program clock rate");
            Objects.requireNonNull(clock); parameters = List.copyOf(parameters); lease(leaseMillis);
            if (parameters.size() > MAX_PARAMETERS) throw new IllegalArgumentException("Parameter count");
            parameters.forEach(WorldVisuals::finite);
            if (attachment != null && (attachment.target() != Visuals.Target.ENTITY
                    || !attachment.dimension().equals(dimension)))
                throw new IllegalArgumentException("Program attachment must reference an entity in its dimension");
        }
    }

    record Failure(UUID viewer, UUID scope, long generation, long ticket, String reason) {}

    /** Conservative camera policy for older clients. Cosmetic only, never gameplay authority. */
    default boolean firstPerson(UUID viewer) { return true; }

    boolean ready(UUID viewer);
    default boolean playerImprints(UUID viewer) { return false; }
    default boolean blockModels(UUID viewer) { return false; }
    /** Whether the viewer keeps server-authorized block projections through gaps in lease delivery. */
    default boolean blockModelResidency(UUID viewer) { return false; }
    default boolean blockAnimations(UUID viewer) { return false; }
    default boolean blockDetails(UUID viewer) { return false; }

    /** Milliseconds on the local backend tick clock, which advances by 50 each server tick. */
    default long serverTickMillis() { return 0; }
    boolean submit(UUID viewer, Frame frame);
    boolean register(Program program);
    void unregister(ActionId program);
    boolean prepare(UUID viewer, ActionId program);
    boolean ready(UUID viewer, ActionId program);
    boolean state(UUID viewer, State state);
    void stop(UUID viewer, UUID instance);
    void clear(UUID viewer, UUID scope);
    boolean lease(UUID viewer, Collection<UUID> scopes, int timeoutMillis);
    Subscription onFailure(Consumer<Failure> listener);
    Map<String, Long> diagnostics();

    private static byte[] bytes(byte[] value, int max) {
        Objects.requireNonNull(value);
        if (value.length == 0 || value.length > max) throw new IllegalArgumentException("Native payload bounds");
        return value.clone();
    }
    private static void points(int points) {
        if (points < 1 || points > MAX_POINTS) throw new IllegalArgumentException("Emitter point count");
    }
    private static void identity(long generation) {
        if (generation < 1) throw new IllegalArgumentException("Generation");
    }
    private static void lease(int millis) {
        if (millis < 1000 || millis > 30_000) throw new IllegalArgumentException("Lease bounds");
    }
    private static void finite(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite value");
    }
}
