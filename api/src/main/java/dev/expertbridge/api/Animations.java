package dev.expertbridge.api;

import java.util.*;

/** Server-thread API. All value types may be constructed on a worker and handed to the server thread. */
public interface Animations {
    int MIN_SCHEMA = 2;
    int SCHEMA = 11;
    /** Explicit typed binary32 capability, advertised by the matching preview2 client. */
    int BINARY32_SCHEMA = 11;
    int MAX_CLIPS = 128;
    int MAX_BONES = 64;
    int MAX_KEYS = 20_000;
    /** Historical schema-8 aggregate key contract; never broaden for older peers. */
    int MAX_COMPACT_KEYS = 200_000;
    int MAX_COMPACT_TRACK_KEYS = 65_535;
    int MAX_CLIP_ENCODED_BYTES = 2 * 1024 * 1024;
    long MAX_CLIP_DECODED_BYTES = 8L * 1024 * 1024;
    /** Absolute packed allocation ceiling. Mandatory metadata reduces the actual
     * admissible count through the full decoded-byte charge below. */
    int MAX_PACKED_SCALAR_KEYS = (int) (MAX_CLIP_DECODED_BYTES / 24L);
    long MAX_CACHED_DECODED_BYTES = 64L * 1024 * 1024;
    int MAX_DURATION = 600_000;

    enum Kind {
        PLAYER,
        NPC,
        PACKET_NPC,
        ZOMBIE,
        WOLF,
        MODEL,
        PREVIEW
    }

    enum Capability {
        TARGETS,
        POSE_STREAM,
        CLIP,
        LAYERS,
        BEND,
        SCENES,
        PREVIEW,
        SERVER_CLOCK,
        MARKERS,
        HELD_ITEM_SOCKETS,
        SCALAR_CURVES,
        SCALAR_EXPRESSIONS,
        SCALAR_CURVE_SAMPLING,
        SCALAR_ANGLES,
        COMPACT_SCALAR_CURVES,
        PACKED_SCALAR_STORAGE,
        SPARSE_SCALAR_TANGENTS,
        BINARY32_DATA
    }

    enum Channel {
        TRANSLATION,
        ROTATION,
        SCALE,
        VISIBILITY,
        BEND
    }

    enum Blend {
        REPLACE_REST,
        ADDITIVE
    }

    enum Interpolation {
        STEP,
        LINEAR,
        SMOOTH
    }

    enum Loop {
        ONCE,
        LOOP,
        HOLD
    }

    enum Clock {
        REALTIME,
        SERVER_TICKS
    }

    enum MarkerEffect {
        CHIME,
        SPARK
    }

    record Vector(float x, float y, float z) {
        public Vector {
            bounded(x, -16, 16);
            bounded(y, -16, 16);
            bounded(z, -16, 16);
        }
    }

    record Quaternion(float x, float y, float z, float w) {
        public static final Quaternion IDENTITY = new Quaternion(0, 0, 0, 1);

        public Quaternion {
            double length =
                    Math.sqrt((double) x * x + (double) y * y + (double) z * z + (double) w * w);
            if (!Double.isFinite(length) || length < 1e-8)
                throw new IllegalArgumentException("Invalid rotation");
            x = (float) (x / length);
            y = (float) (y / length);
            z = (float) (z / length);
            w = (float) (w / length);
        }

        public static Quaternion axisAngle(float x, float y, float z, float radians) {
            double length = Math.sqrt((double) x * x + (double) y * y + (double) z * z);
            if (!Double.isFinite(length) || length < 1e-8)
                throw new IllegalArgumentException("Invalid axis");
            double scale = Math.sin(radians / 2.0) / length;
            return new Quaternion(
                    (float) (x * scale),
                    (float) (y * scale),
                    (float) (z * scale),
                    (float) Math.cos(radians / 2.0));
        }
    }

    /** Nullable components leave the corresponding channel untouched. Axes are +X right, +Y up, -Z forward. */
    record Transform(
            Vector translation, Quaternion rotation, Vector scale, Boolean visible, Float bend) {
        public Transform {
            if (scale != null) {
                bounded(scale.x, .125f, 4);
                bounded(scale.y, .125f, 4);
                bounded(scale.z, .125f, 4);
            }
            if (bend != null) bounded(bend, -(float) Math.PI, (float) Math.PI);
        }

        public static Transform rotate(Quaternion rotation) {
            return new Transform(null, Objects.requireNonNull(rotation), null, null, null);
        }

        public Set<Channel> channels() {
            var result = EnumSet.noneOf(Channel.class);
            if (translation != null) result.add(Channel.TRANSLATION);
            if (rotation != null) result.add(Channel.ROTATION);
            if (scale != null) result.add(Channel.SCALE);
            if (visible != null) result.add(Channel.VISIBILITY);
            if (bend != null) result.add(Channel.BEND);
            return result;
        }
    }

    record Bone(String id, String parent, Transform bind, Set<Channel> channels) {
        public Bone {
            boneId(id);
            if (parent != null) boneId(parent);
            Objects.requireNonNull(bind);
            channels = Set.copyOf(channels);
        }
    }

    record Rig(ActionId id, int version, List<Bone> bones) {
        public Rig {
            Objects.requireNonNull(id);
            bones = List.copyOf(bones);
            if (version < 1 || bones.isEmpty() || bones.size() > MAX_BONES)
                throw new IllegalArgumentException("Rig limits");
            var depths = new HashMap<String, Integer>();
            for (Bone bone : bones) {
                Integer depth = bone.parent == null ? Integer.valueOf(0) : depths.get(bone.parent);
                if (depth == null || depth >= 16 || depths.putIfAbsent(bone.id, depth + 1) != null)
                    throw new IllegalArgumentException(
                            "Bones must have unique IDs and parents must precede their children");
            }
        }

        public void validate(Map<String, Transform> pose) {
            var remaining = new HashMap<>(pose);
            for (Bone bone : bones) {
                Transform value = remaining.remove(bone.id);
                if (value == null) continue;
                if (!bone.channels.containsAll(value.channels()))
                    throw new IllegalArgumentException("Unsupported channel on " + bone.id);
                if ((bone.id.equals("root")
                                || id.value().equals("expertbridge:humanoid_held_items")
                                        && (bone.id.equals("right_item")
                                                || bone.id.equals("left_item")))
                        && value.translation != null) {
                    bounded(value.translation.x, -1, 1);
                    bounded(value.translation.y, -1, 1);
                    bounded(value.translation.z, -1, 1);
                }
            }
            if (!remaining.isEmpty())
                throw new IllegalArgumentException("Unknown bones: " + remaining.keySet());
        }
    }

    Rig HUMANOID =
            builtin(
                    "humanoid",
                    "root",
                    "torso",
                    "head",
                    "right_arm",
                    "left_arm",
                    "right_leg",
                    "left_leg");

    /** Third-person item origin, after the parent arm and elbow bend have been applied. */
    Rig HUMANOID_HELD_ITEMS = heldItemsRig();

    Rig WOLF =
            builtin(
                    "wolf",
                    "root",
                    "torso",
                    "head",
                    "right_front_leg",
                    "left_front_leg",
                    "right_hind_leg",
                    "left_hind_leg",
                    "tail",
                    "upper_body");

    /** Whether a clip or stream rig is compatible with a target's base rig. */
    static boolean acceptsRig(Rig target, Rig source) {
        return target.equals(source)
                || target.equals(HUMANOID) && source.equals(HUMANOID_HELD_ITEMS);
    }

    /** entityUuid is the UUID used in the viewer's actual spawn packet, not the logical target UUID. */
    record Binding(
            String world, int entityId, UUID entityUuid, long modelGeneration, String previewNode) {
        public Binding(String world, int entityId, UUID entityUuid, long modelGeneration) {
            this(world, entityId, entityUuid, modelGeneration, "");
        }

        /** A detached humanoid in a specific Bridge window and node. Closing the window invalidates it. */
        public static Binding preview(String world, UUID window, String node) {
            if (node == null || node.isEmpty())
                throw new IllegalArgumentException("Preview node required");
            return new Binding(world, -1, window, 0, node);
        }

        public Binding(String world, int entityId, UUID entityUuid) {
            this(world, entityId, entityUuid, 0);
        }

        /** Binds a custom rig to an existing Visuals.Instance in the viewer's visual replica. */
        public static Binding model(String world, UUID instance, long generation) {
            if (generation < 1) throw new IllegalArgumentException("Visual model generation");
            return new Binding(world, -1, instance, generation);
        }

        public Binding {
            if (world == null || !world.matches("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,128}"))
                throw new IllegalArgumentException("Invalid world key");
            Objects.requireNonNull(entityUuid);
            Objects.requireNonNull(previewNode);
            if (!previewNode.isEmpty() && !previewNode.matches("[a-zA-Z0-9_.-]{1,96}"))
                throw new IllegalArgumentException("Invalid preview node");
            if (modelGeneration < 0
                    || modelGeneration != 0 && entityId != -1
                    || !previewNode.isEmpty() && (entityId != -1 || modelGeneration != 0))
                throw new IllegalArgumentException("Invalid model binding");
        }
    }

    /** Source is queried on the server thread. Remove mappings on untrack, and close before replacing an actor. */
    record RootTransform(String world, Visuals.Vec position, Quaternion rotation) {
        public RootTransform {
            Visuals.resource(world);
            Objects.requireNonNull(position);
            Objects.requireNonNull(rotation);
        }
    }

    interface TargetProvider {
        boolean alive();

        Map<UUID, Binding> viewers();

        default Optional<RootTransform> root() {
            return Optional.empty();
        }
    }

    record Layer(
            String id,
            int priority,
            Blend blend,
            float weight,
            Map<String, Set<Channel>> mask,
            int fadeInMs,
            int fadeOutMs) {
        public Layer {
            boneId(id);
            Objects.requireNonNull(blend);
            bounded(weight, 0, 1);
            if (priority < -1024
                    || priority > 1024
                    || fadeInMs < 0
                    || fadeInMs > 5000
                    || fadeOutMs < 0
                    || fadeOutMs > 5000) throw new IllegalArgumentException("Layer limits");
            mask = immutableMask(mask);
        }

        public static Layer additive(String id) {
            return new Layer(id, 0, Blend.ADDITIVE, 1, Map.of(), 100, 150);
        }
    }

    /** Scalar snapshots interpolate only continuous values. IDs/flags must use STEP. */
    record ScalarValue(ScalarUnit unit, double value, CurveInterpolation interpolation) {
        public ScalarValue {
            Objects.requireNonNull(unit); Objects.requireNonNull(interpolation);
            if (!Double.isFinite(value) || Math.abs(value) > scalarLimit(unit)
                    || interpolation == CurveInterpolation.HERMITE || interpolation == CurveInterpolation.MONOTONE_CUBIC
                    || interpolation.ordinal() >= CurveInterpolation.ANGLE_LINEAR.ordinal())
                throw new IllegalArgumentException("Scalar stream value or interpolation");
        }
    }
    /** Source-float snapshot data. Units identify the registered consumer, not a numeric bound. */
    record Binary32Value(ScalarUnit unit, int bits, CurveInterpolation interpolation) {
        public Binary32Value {
            Objects.requireNonNull(unit); Objects.requireNonNull(interpolation);
            if (interpolation != CurveInterpolation.STEP && interpolation != CurveInterpolation.LINEAR
                    && interpolation != CurveInterpolation.SMOOTH)
                throw new IllegalArgumentException("Binary32 snapshot interpolation");
        }
    }
    /** One complete ordinary/typed snapshot, including empty snapshots clearing both maps. */
    record ScalarPose(Map<String, ScalarValue> values, Map<String, Binary32Value> binary32) {
        public ScalarPose(Map<String,ScalarValue> values) { this(values,Map.of()); }
        public ScalarPose {
            values = boundedMap(values,1024,"Scalar snapshot limits");
            binary32 = boundedMap(binary32,1024-values.size(),"Scalar snapshot limits");
            int encodedBytes = 2 + (binary32.isEmpty()?0:2);
            for (String target : values.keySet()) {
                if (!target.matches("[a-zA-Z0-9_./-]{1,96}")) throw new IllegalArgumentException("Scalar target");
                encodedBytes += target.length() + 12;
            }
            for (String target : binary32.keySet()) {
                if (!target.matches("[a-zA-Z0-9_./-]{1,96}") || values.containsKey(target))
                    throw new IllegalArgumentException("Binary32 target or duplicate snapshot target");
                encodedBytes += target.length() + 8;
            }
            if (encodedBytes > 16384) throw new IllegalArgumentException("Scalar snapshot wire budget");
        }
        public boolean requiresBinary32Data() { return !binary32.isEmpty(); }
    }

    /** Full replaces the layer snapshot. Delta sets individual present channels and clears explicit channels. */
    record PoseFrame(
            long revision,
            long baseline,
            Map<String, Transform> pose,
            Map<String, Set<Channel>> clear, ScalarPose scalarPose) {
        public PoseFrame(long revision, long baseline, Map<String, Transform> pose, Map<String, Set<Channel>> clear) {
            this(revision, baseline, pose, clear, null);
        }
        public PoseFrame {
            if (revision < 1
                    || baseline < 0
                    || baseline >= revision
                    || baseline == 0 && !clear.isEmpty())
                throw new IllegalArgumentException("Invalid pose revision");
            pose = Map.copyOf(pose);
            if (pose.size() > MAX_BONES) throw new IllegalArgumentException("Pose bone limit");
            pose.keySet().forEach(Animations::boneId);
            clear = immutableMask(clear);
        }

        public static PoseFrame full(long revision, Map<String, Transform> pose) {
            return new PoseFrame(revision, 0, pose, Map.of());
        }
        public static PoseFrame full(long revision, Map<String, Transform> pose, ScalarPose scalars) {
            return new PoseFrame(revision, 0, pose, Map.of(), Objects.requireNonNull(scalars));
        }
    }

    record Key(int timeMs, Transform value) {
        public Key {
            if (timeMs < 0 || timeMs > MAX_DURATION) throw new IllegalArgumentException("Key time");
            Objects.requireNonNull(value);
        }
    }

    record Track(String bone, Interpolation interpolation, List<Key> keys) {
        public Track {
            boneId(bone);
            Objects.requireNonNull(interpolation);
            keys = List.copyOf(keys);
            if (keys.isEmpty() || keys.size() > MAX_KEYS)
                throw new IllegalArgumentException("Track key limit");
            int previous = -1;
            var channels = keys.getFirst().value.channels();
            for (Key key : keys) {
                if (key.timeMs <= previous || !key.value.channels().equals(channels))
                    throw new IllegalArgumentException(
                            "Track keys must increase and share channels");
                previous = key.timeMs;
            }
        }
    }

    record Marker(String id, int timeMs, MarkerEffect effect) {
        public Marker {
            boneId(id);
            if (timeMs < 0 || timeMs > MAX_DURATION)
                throw new IllegalArgumentException("Marker time");
            Objects.requireNonNull(effect);
        }
    }

    /** Scalar units are explicit. Target interpretation belongs to a registered render profile. */
    enum ScalarUnit { UNITLESS, DEGREES, RADIANS, PIXELS, BLOCKS }
    enum CurveInterpolation { STEP, LINEAR, SMOOTH, SMOOTHER, MONOTONE_CUBIC, HERMITE, ANGLE_LINEAR, ANGLE_SMOOTH, FLOAT_LINEAR, FLOAT_SMOOTH, FLOAT_HERMITE }
    /** Absolute world trajectories support the native world border; other units remain tightly bounded. */
    static double scalarLimit(ScalarUnit unit) { return Objects.requireNonNull(unit) == ScalarUnit.BLOCKS ? 30_000_000 : 1_000_000; }
    record ScalarKey(double timeMs, double value, double tangent) {
        public ScalarKey(double timeMs, double value) { this(timeMs, value, 0); }
        public ScalarKey {
            if (!Double.isFinite(timeMs) || timeMs < 0 || timeMs > MAX_DURATION
                    || !Double.isFinite(value) || Math.abs(value) > 30_000_000
                    || !Double.isFinite(tangent) || Math.abs(tangent) > 1_000_000)
                throw new IllegalArgumentException("Scalar key bounds");
        }
    }
    /** HERMITE tangents are value units per millisecond. Endpoint clamp; no angle wrapping. */
    record ScalarTrack(String target, ScalarUnit unit, CurveInterpolation interpolation, List<ScalarKey> keys) {
        public ScalarTrack {
            if (target == null || !target.matches("[a-zA-Z0-9_./-]{1,96}"))
                throw new IllegalArgumentException("Scalar target");
            Objects.requireNonNull(unit); Objects.requireNonNull(interpolation);
            // Retain no per-key objects. Reusing our immutable list safely shares its backing
            // array; all other lists are copied, including mutable caller-owned lists.
            PackedScalarKeys packed = PackedScalarKeys.copyOf(keys);
            double previous = -1;
            for (int i = 0; i < packed.size(); i++) {
                double time = packed.time(i), value = packed.value(i), tangent = packed.tangent(i);
                if (!Double.isFinite(time) || time < 0 || time > MAX_DURATION
                        || !Double.isFinite(value) || Math.abs(value) > scalarLimit(unit)
                        || !Double.isFinite(tangent) || Math.abs(tangent) > 1_000_000)
                    throw new IllegalArgumentException("Scalar key bounds");
                if (time <= previous || previous >= 0 && time - previous < 1e-6)
                    throw new IllegalArgumentException("Scalar key order or minimum interval");
                previous = time;
            }
            keys = packed;
        }
        /** Defensive copy of interleaved time/value/tangent doubles, in that order.
         * Intended for bounded codecs: no temporary ScalarKey objects are needed. */
        public static ScalarTrack fromPacked(String target, ScalarUnit unit,
                CurveInterpolation interpolation, double[] timeValueTangent) {
            return new ScalarTrack(target, unit, interpolation, PackedScalarKeys.copyOf(timeValueTangent));
        }
        /** Allocation-free primitive access for samplers and codecs. keys() remains an
         * immutable, value-equal List view; its get/iterator materialize only the requested key. */
        public int keyCount() { return keys.size(); }
        public double keyTime(int index) { return ((PackedScalarKeys) keys).time(index); }
        public double keyValue(int index) { return ((PackedScalarKeys) keys).value(index); }
        public double keyTangent(int index) { return ((PackedScalarKeys) keys).tangent(index); }
        /** Conservative retained size: packed array payload plus track, list, string,
         * array headers/alignment and enclosing-list reference. Counts shared data again. */
        public long estimatedDecodedBytes() { return 512L + 24L * keyCount(); }
    }

    int MAX_SCALAR_NODES = 4096;
    int MAX_ACTIVE_SCALAR_OPS = 65536;
    int BINARY32_STREAM_ENDPOINT_OPS = 8;
    int BINARY32_COMPOSITION_OPS = 8;
    /** Representation is independent of physical units. Ordinary contracts never admit raw bits. */
    enum ValueType { SCALAR, BINARY32_DATA }
    enum ScalarOp { CONSTANT, TIME_MS, ADD, SUBTRACT, MULTIPLY, DIVIDE, MIN, MAX,
        SIN, CEIL, FLOOR, CLAMP, WRAP_DEGREES, FLOAT32, LESS, SELECT, SAMPLE_TRACK,
        BINARY32_CONSTANT, BINARY32_FROM_SCALAR, BINARY32_TO_SCALAR,
        BINARY32_ADD, BINARY32_SUBTRACT, BINARY32_MULTIPLY, BINARY32_DIVIDE,
        BINARY32_MIN, BINARY32_MAX, BINARY32_WRAP_DEGREES, BINARY32_LESS,
        BINARY32_IS_FINITE, BINARY32_SELECT, BINARY32_SAMPLE_STEP }
    /** Fixed arithmetic DAG node. Payload bits only exist on explicitly typed constants. */
    record ScalarNode(ScalarOp op, int a, int b, int c, double constant, int dataBits) {
        public ScalarNode(ScalarOp op,int a,int b,int c,double constant) { this(op,a,b,c,constant,0); }
        public ScalarNode {
            Objects.requireNonNull(op);
            if (!Double.isFinite(constant) || Math.abs(constant) > 1e12)
                throw new IllegalArgumentException("Scalar expression constant");
            if (op != ScalarOp.BINARY32_CONSTANT && dataBits != 0)
                throw new IllegalArgumentException("Unused binary32 payload");
        }
        public static ScalarNode constant(double v) { return new ScalarNode(ScalarOp.CONSTANT,-1,-1,-1,v); }
        public static ScalarNode binary32(float v) { return binary32Bits(Float.floatToRawIntBits(v)); }
        public static ScalarNode binary32Bits(int bits) { return new ScalarNode(ScalarOp.BINARY32_CONSTANT,-1,-1,-1,0,bits); }
        public static ScalarNode time() { return new ScalarNode(ScalarOp.TIME_MS,-1,-1,-1,0); }
        public static ScalarNode unary(ScalarOp op,int a) { return new ScalarNode(op,a,-1,-1,0); }
        public static ScalarNode binary(ScalarOp op,int a,int b) { return new ScalarNode(op,a,b,-1,0); }
        public static ScalarNode ternary(ScalarOp op,int a,int b,int c) { return new ScalarNode(op,a,b,c,0); }
        public boolean requiresBinary32Data() { return op.ordinal() >= ScalarOp.BINARY32_CONSTANT.ordinal(); }
        public ValueType resultType() {
            return switch (op) {
                case BINARY32_CONSTANT, BINARY32_FROM_SCALAR, BINARY32_ADD, BINARY32_SUBTRACT,
                     BINARY32_MULTIPLY, BINARY32_DIVIDE, BINARY32_MIN, BINARY32_MAX,
                     BINARY32_WRAP_DEGREES, BINARY32_SELECT, BINARY32_SAMPLE_STEP -> ValueType.BINARY32_DATA;
                default -> ValueType.SCALAR;
            };
        }
        public ValueType inputType(int input) {
            return switch (op) {
                case BINARY32_TO_SCALAR, BINARY32_ADD, BINARY32_SUBTRACT, BINARY32_MULTIPLY,
                     BINARY32_DIVIDE, BINARY32_MIN, BINARY32_MAX, BINARY32_WRAP_DEGREES,
                     BINARY32_LESS, BINARY32_IS_FINITE -> ValueType.BINARY32_DATA;
                case BINARY32_SELECT -> input == 0 ? ValueType.SCALAR : ValueType.BINARY32_DATA;
                default -> ValueType.SCALAR;
            };
        }
        public int inputs() { return switch(op) {
            case CONSTANT,TIME_MS,BINARY32_CONSTANT -> 0;
            case SIN,CEIL,FLOOR,WRAP_DEGREES,FLOAT32,SAMPLE_TRACK,BINARY32_FROM_SCALAR,
                 BINARY32_TO_SCALAR,BINARY32_WRAP_DEGREES,BINARY32_IS_FINITE,BINARY32_SAMPLE_STEP -> 1;
            case CLAMP,SELECT,BINARY32_SELECT -> 3;
            default -> 2;
        }; }
    }
    record ScalarOutput(String target, ScalarUnit unit, int node, ValueType type) {
        public ScalarOutput(String target,ScalarUnit unit,int node) { this(target,unit,node,ValueType.SCALAR); }
        public ScalarOutput {
            if (target == null || !target.matches("[a-zA-Z0-9_./-]{1,96}"))
                throw new IllegalArgumentException("Scalar output target");
            Objects.requireNonNull(unit); Objects.requireNonNull(type);
            if (node < 0 || node >= MAX_SCALAR_NODES) throw new IllegalArgumentException("Scalar output index");
        }
    }
    record ScalarProgram(List<ScalarNode> nodes, List<ScalarOutput> outputs,
                         List<ScalarTrack> curves, List<Binary32Track> dataCurves) {
        public ScalarProgram(List<ScalarNode> nodes,List<ScalarOutput> outputs) { this(nodes,outputs,List.of()); }
        public ScalarProgram(List<ScalarNode> nodes,List<ScalarOutput> outputs,List<ScalarTrack> curves) { this(nodes,outputs,curves,List.of()); }
        public ScalarProgram {
            // Own each caller collection in one bounded traversal. Validate only these
            // retained snapshots; hostile size/toArray or a second traversal cannot widen them.
            nodes = boundedList(nodes,MAX_SCALAR_NODES,"Scalar node count");
            outputs = boundedList(outputs,1024,"Scalar output count");
            curves = boundedList(curves,128,"Scalar sampled-curve budget");
            dataCurves = boundedList(dataCurves,128-curves.size(),"Scalar sampled-curve budget");
            if ((long)curves.size()+dataCurves.size() > 128) throw new IllegalArgumentException("Scalar sampled-curve budget");
            if (nodes.isEmpty() || nodes.size() > MAX_SCALAR_NODES || outputs.isEmpty() || outputs.size() > 1024)
                throw new IllegalArgumentException("Scalar expression limits");
            long curveKeys = 0;
            for (ScalarTrack curve : curves) if ((curveKeys += curve.keyCount()) > MAX_PACKED_SCALAR_KEYS)
                throw new IllegalArgumentException("Scalar sampled-curve budget");
            for (Binary32Track curve : dataCurves) if ((curveKeys += curve.keyCount()) > MAX_PACKED_SCALAR_KEYS)
                throw new IllegalArgumentException("Scalar sampled-curve budget");
            for (int i=0; i<nodes.size(); i++) {
                ScalarNode n=nodes.get(i); int[] indices={n.a(),n.b(),n.c()};
                for (int j=0;j<3;j++) {
                    if (j<n.inputs() ? indices[j]<0 || indices[j]>=i : indices[j]!=-1)
                        throw new IllegalArgumentException("Scalar DAG must reference earlier nodes only");
                    if (j<n.inputs() && nodes.get(indices[j]).resultType()!=n.inputType(j))
                        throw new IllegalArgumentException("Scalar DAG operand type");
                }
                if(n.op()==ScalarOp.SAMPLE_TRACK || n.op()==ScalarOp.BINARY32_SAMPLE_STEP) {
                    int count=n.op()==ScalarOp.SAMPLE_TRACK?curves.size():dataCurves.size();
                    if(n.constant()!=Math.rint(n.constant()) || n.constant()<0 || n.constant()>=count)
                        throw new IllegalArgumentException("Immutable curve reference bounds");
                } else if (n.op()!=ScalarOp.CONSTANT && n.constant()!=0)
                    throw new IllegalArgumentException("Unused scalar constant");
            }
            var seen = new HashSet<String>();
            for (ScalarOutput o:outputs)
                if (o.node()>=nodes.size() || !seen.add(o.target()) || nodes.get(o.node()).resultType()!=o.type())
                    throw new IllegalArgumentException("Scalar expression outputs or type");
        }
        public boolean requiresBinary32Data() {
            return !dataCurves.isEmpty() || nodes.stream().anyMatch(ScalarNode::requiresBinary32Data);
        }
        public int nodeDecodedBytes() { return requiresBinary32Data() ? 96 : 80; }
        public int operations() {
            int cost=nodes.size()+outputs.size();
            for(ScalarNode n:nodes) {
                int count = n.op()==ScalarOp.SAMPLE_TRACK ? curves.get((int)n.constant()).keyCount()
                        : n.op()==ScalarOp.BINARY32_SAMPLE_STEP ? dataCurves.get((int)n.constant()).keyCount() : 0;
                if(count>0) cost+=32-Integer.numberOfLeadingZeros(count)+48;
            }
            return cost;
        }
    }
    private static <T> List<T> boundedList(List<T> input,int maximum,String message) {
        Objects.requireNonNull(input);
        var owned=new ArrayList<T>();
        for(T value:input) {
            if(owned.size()>=maximum) throw new IllegalArgumentException(message);
            owned.add(Objects.requireNonNull(value));
        }
        return List.copyOf(owned);
    }
    private static <T> Map<String,T> boundedMap(Map<String,T> input,int maximum,String message) {
        Objects.requireNonNull(input);
        var owned=new LinkedHashMap<String,T>();
        for(var entry:input.entrySet()) {
            if(owned.size()>=maximum) throw new IllegalArgumentException(message);
            String key=Objects.requireNonNull(entry.getKey());
            T value=Objects.requireNonNull(entry.getValue());
            if(owned.putIfAbsent(key,value)!=null) throw new IllegalArgumentException("Duplicate snapshot target");
        }
        return Map.copyOf(owned);
    }
    /** One atomic sampled result. Typed payloads never appear as ordinary doubles. */
    record SampledChannels(Map<String,Double> scalars, Map<String,Integer> binary32) {
        public SampledChannels {
            scalars=boundedMap(scalars,2048,"Sampled channel count");
            binary32=boundedMap(binary32,2048-scalars.size(),"Sampled channel count");
            for(String key:binary32.keySet()) if(scalars.containsKey(key)) throw new IllegalArgumentException("Duplicate sampled channel");
        }
        public SampledChannels(Map<String,Double> scalars) { this(scalars,Map.of()); }
        public Map<String,Double> ordinaryOnly() {
            if(!binary32.isEmpty()) throw new IllegalArgumentException("Typed binary32 result requires sampleChannels");
            return scalars;
        }
    }

    record Clip(ActionId id, Rig rig, int durationMs, List<Track> tracks, List<Marker> markers,
                List<ScalarTrack> scalarTracks, int loopStartMs, int loopEndMs, ScalarProgram scalarProgram, boolean compactScalars, boolean sparseScalarTangents) {
        /** Existing compact API remains format7. Sparse format8 is an explicit opt-in. */
        public Clip(ActionId id,Rig rig,int durationMs,List<Track> tracks,List<Marker> markers,List<ScalarTrack> scalarTracks,int loopStartMs,int loopEndMs,ScalarProgram scalarProgram,boolean compactScalars){this(id,rig,durationMs,tracks,markers,scalarTracks,loopStartMs,loopEndMs,scalarProgram,compactScalars,false);}
        public Clip(ActionId id,Rig rig,int durationMs,List<Track> tracks,List<Marker> markers,List<ScalarTrack> scalarTracks,int loopStartMs,int loopEndMs,ScalarProgram scalarProgram){this(id,rig,durationMs,tracks,markers,scalarTracks,loopStartMs,loopEndMs,scalarProgram,false);}
        public Clip(ActionId id, Rig rig, int durationMs, List<Track> tracks, List<Marker> markers,
                    List<ScalarTrack> scalarTracks, int loopStartMs, int loopEndMs) {
            this(id,rig,durationMs,tracks,markers,scalarTracks,loopStartMs,loopEndMs,null);
        }
        public Clip(ActionId id, Rig rig, int durationMs, List<Track> tracks, List<Marker> markers) {
            this(id, rig, durationMs, tracks, markers, List.of(), 0, durationMs);
        }
        /** Import-time explicit sparse selection using only API classes. Ordinary
         * format7 becomes format8 only when necessary; typed format9 retains its type
         * and opts into sparse tangents under the same cap. Never registers a second asset. */
        public Clip withSparseTangentsIfNeeded() {
            if (!compactScalars) throw new IllegalArgumentException("Compact scalar clip required");
            if (CompactScalarEncoding.encodedBytes(this) <= MAX_CLIP_ENCODED_BYTES) return this;
            if (sparseScalarTangents) throw new IllegalArgumentException("Clip bytes limit");
            Clip sparse = new Clip(id,rig,durationMs,tracks,markers,scalarTracks,loopStartMs,loopEndMs,scalarProgram,true,true);
            if (CompactScalarEncoding.encodedBytes(sparse) > MAX_CLIP_ENCODED_BYTES)
                throw new IllegalArgumentException("Clip bytes limit");
            return sparse;
        }
        public long estimatedDecodedBytes(){return estimateDecoded(rig,tracks,markers,scalarTracks,scalarProgram);}
        public boolean requiresBinary32Data() { return scalarProgram != null && scalarProgram.requiresBinary32Data(); }
        /** Schema 8 and older clients retain object-per-key scalar storage. Require
         * schema 9 if their historical key count or exact decoded-admission formula rejects this
         * otherwise wire-compatible clip. This is a compatibility charge, not this
         * implementation's retained-memory estimate. */
        public boolean requiresPackedScalarStorage() {
            long legacyBytes = 4096, legacyKeys = 0;
            for (Track track : tracks) { legacyBytes += 256L + 192L * track.keys().size(); legacyKeys += track.keys().size(); }
            for (ScalarTrack track : scalarTracks) { legacyBytes += 256L + 48L * track.keyCount(); legacyKeys += track.keyCount(); }
            if (scalarProgram != null) {
                legacyBytes += 64L * scalarProgram.nodes().size() + 160L * scalarProgram.outputs().size();
                for (ScalarTrack track : scalarProgram.curves()) { legacyBytes += 256L + 48L * track.keyCount(); legacyKeys += track.keyCount(); }
            }
            return legacyKeys > MAX_COMPACT_KEYS || legacyBytes > MAX_CLIP_DECODED_BYTES;
        }
        private static long estimateDecoded(Rig rig,List<Track> tracks,List<Marker> markers,List<ScalarTrack> scalarTracks,ScalarProgram program){
            // Conservative retained object graph for 64-bit HotSpot (up to 8-byte
            // references, 16-byte alignment); shared data is deliberately charged again.
            // Array payloads are exact. Fixed terms include strings, list references,
            // headers, rig bind transforms and marker metadata, not just key payloads.
            long bytes=4096L+1024L*rig.bones().size()+384L*markers.size();
            for(Track t:tracks)bytes+=512L+256L*t.keys().size();
            for(ScalarTrack t:scalarTracks)bytes+=t.estimatedDecodedBytes();
            if(program!=null){
                bytes+=(long)program.nodeDecodedBytes()*program.nodes().size()+384L*program.outputs().size();
                for(ScalarTrack t:program.curves())bytes+=t.estimatedDecodedBytes();
                for(Binary32Track t:program.dataCurves())bytes+=t.estimatedDecodedBytes();
            }
            return bytes;
        }
        public int directScalarOperations(){int cost=0;for(ScalarTrack t:scalarTracks)cost+=49+32-Integer.numberOfLeadingZeros(t.keys().size());return cost;}
        public int scalarOperations(){return directScalarOperations()+(scalarProgram==null?0:scalarProgram.operations());}
        public boolean requiresAngleCurves() {
            return scalarTracks.stream().anyMatch(Clip::angle) || scalarProgram != null && scalarProgram.curves().stream().anyMatch(Clip::angle);
        }
        private static boolean angle(ScalarTrack t) {return t.interpolation() == CurveInterpolation.ANGLE_LINEAR || t.interpolation() == CurveInterpolation.ANGLE_SMOOTH;}
        public boolean requiresScalarCurves() {
            return compactScalars || scalarProgram != null || !scalarTracks.isEmpty() || loopStartMs != 0 || loopEndMs != durationMs;
        }
        public Clip(ActionId id, Rig rig, int durationMs, List<Track> tracks) {
            this(id, rig, durationMs, tracks, List.of());
        }

        public Clip {
            Objects.requireNonNull(id);
            Objects.requireNonNull(rig);
            if (scalarProgram != null && scalarProgram.requiresBinary32Data() && !compactScalars)
                throw new IllegalArgumentException("Binary32 data requires compact scalar capability");
            if (sparseScalarTangents && !compactScalars) throw new IllegalArgumentException("Sparse tangents require compact scalar capability");
            if (tracks.size() > MAX_BONES || markers.size() > 64 || scalarTracks.size() > 1024)
                throw new IllegalArgumentException("Clip collection limits");
            tracks = List.copyOf(tracks);
            markers = List.copyOf(markers);
            scalarTracks = List.copyOf(scalarTracks);
            if (scalarTracks.size() > 1024 || loopStartMs < 0 || loopEndMs <= loopStartMs || loopEndMs > durationMs)
                throw new IllegalArgumentException("Scalar tracks or loop range");
            if (!compactScalars && (scalarTracks.stream().anyMatch(t -> t.interpolation().ordinal() >= CurveInterpolation.FLOAT_LINEAR.ordinal()) || scalarProgram != null && scalarProgram.curves().stream().anyMatch(t -> t.interpolation().ordinal() >= CurveInterpolation.FLOAT_LINEAR.ordinal()))) throw new IllegalArgumentException("Float curves require compact scalar capability");
            int keyLimit=compactScalars?MAX_PACKED_SCALAR_KEYS:MAX_KEYS;
            if(estimateDecoded(rig,tracks,markers,scalarTracks,scalarProgram)>MAX_CLIP_DECODED_BYTES)throw new IllegalArgumentException("Decoded clip memory budget");
            int scalarKeys = 0;
            var scalarTargets = new HashSet<String>();
            for (ScalarTrack track : scalarTracks) {
                if (!scalarTargets.add(track.target()) || track.keys().getLast().timeMs() > durationMs
                        || (scalarKeys += track.keys().size()) > keyLimit)
                    throw new IllegalArgumentException("Scalar clip limits");
            }
            if (scalarProgram != null) for (ScalarOutput output : scalarProgram.outputs())
                if (!scalarTargets.add(output.target())) throw new IllegalArgumentException("Duplicate curve/expression target");
            if(scalarProgram!=null){
                for(var curve:scalarProgram.curves())if((scalarKeys+=curve.keyCount())>keyLimit||curve.keyTime(curve.keyCount()-1)>durationMs)
                    throw new IllegalArgumentException("Sampled curve key/time budget");
                for(var curve:scalarProgram.dataCurves())if((scalarKeys+=curve.keyCount())>keyLimit||curve.keyTime(curve.keyCount()-1)>durationMs)
                    throw new IllegalArgumentException("Binary32 curve key/time budget");
                if(scalarProgram.requiresBinary32Data() && scalarTargets.size()>1024)
                    throw new IllegalArgumentException("Typed clip output count");
                if(scalarProgram.operations()>MAX_ACTIVE_SCALAR_OPS)throw new IllegalArgumentException("Sampled curve operation budget");
            }
            int scalarCost=scalarProgram==null?0:scalarProgram.operations();for(ScalarTrack t:scalarTracks)scalarCost+=49+32-Integer.numberOfLeadingZeros(t.keys().size());if(scalarCost>MAX_ACTIVE_SCALAR_OPS)throw new IllegalArgumentException("Clip scalar CPU budget");
            if (markers.size() > 64) throw new IllegalArgumentException("Marker count");
            int previousMarker = -1;
            var markerIds = new HashSet<String>();
            for (Marker marker : markers) {
                if (marker.timeMs() < previousMarker
                        || marker.timeMs() > durationMs
                        || !markerIds.add(marker.id()))
                    throw new IllegalArgumentException("Marker order, time or duplicate ID");
                previousMarker = marker.timeMs();
            }
            if (durationMs < 1
                    || durationMs > MAX_DURATION
                    || tracks.isEmpty() && scalarTracks.isEmpty() && scalarProgram == null
                    || tracks.size() > MAX_BONES) throw new IllegalArgumentException("Clip limits");
            int keys = scalarKeys, transformKeys = 0;
            var seen = new HashSet<String>();
            for (Track track : tracks) {
                // Compact storage expands scalar curves, never the legacy transform envelope.
                if (!seen.add(track.bone)
                        || track.keys.getLast().timeMs > durationMs
                        || (transformKeys += track.keys.size()) > MAX_KEYS
                        || (keys += track.keys.size()) > keyLimit)
                    throw new IllegalArgumentException("Clip track limits");
                for (Key key : track.keys) rig.validate(Map.of(track.bone, key.value));
            }
        }
    }

    record Playback(
            Loop loop, int repetitions, float speed, int offsetMs, boolean mirror, Clock clock) {
        public Playback(Loop loop, int repetitions, float speed, int offsetMs, boolean mirror) {
            this(loop, repetitions, speed, offsetMs, mirror, Clock.REALTIME);
        }

        public Playback {
            Objects.requireNonNull(loop);
            Objects.requireNonNull(clock);
            bounded(speed, .05f, 8);
            if (offsetMs < 0 || offsetMs > MAX_DURATION || repetitions < 1 || repetitions > 1000)
                throw new IllegalArgumentException("Playback limits");
        }

        public static final Playback ONCE = new Playback(Loop.ONCE, 1, 1, 0, false);
    }

    interface Target extends Subscription {
        UUID id();

        long generation();

        Rig rig();

        Kind kind();
    }

    interface Session extends Subscription {
        UUID id();

        boolean active();
    }

    interface Stream extends Session {
        /** Returns false on an obsolete revision or missing baseline. Publish a full pose to recover. */
        boolean publish(PoseFrame frame);
    }

    interface Playing extends Session {
        void pause();

        void resume();

        void seek(int positionMs);

        void speed(float multiplier);
    }

    enum SceneStop {
        INDEPENDENT,
        ALL_ON_PARTICIPANT_END
    }

    record Role(String name, Target target, Layer layer, ActionId clip, Playback playback) {
        public Role {
            boneId(name);
            Objects.requireNonNull(target);
            Objects.requireNonNull(layer);
            Objects.requireNonNull(clip);
            Objects.requireNonNull(playback);
        }
    }

    /** Optional registered rig mirrors openStream(...,rig); old roles use the actor rig. */
    record StreamRole(String name, Target target, Layer layer, Rig rig) {
        public StreamRole(String name,Target target,Layer layer) { this(name,target,layer,null); }
        public StreamRole {
            boneId(name);
            Objects.requireNonNull(target);
            Objects.requireNonNull(layer);
        }
    }

    record SceneOffset(Vector translation, Quaternion rotation) {
        public SceneOffset {
            Objects.requireNonNull(translation);
            Objects.requireNonNull(rotation);
        }
    }

    record SceneAnchor(RootTransform root, Map<String, SceneOffset> offsets) {
        public SceneAnchor {
            Objects.requireNonNull(root);
            offsets = Map.copyOf(offsets);
            if (offsets.size() > 8) throw new IllegalArgumentException("Too many scene offsets");
            offsets.keySet().forEach(Animations::boneId);
        }
    }

    enum SceneState {
        PREPARING,
        RUNNING,
        STOPPED,
        VIEWER_TIMEOUT,
        ANCHOR_UNAVAILABLE,
        RENDER_BUDGET_EXCEEDED
    }

    interface Scene extends Session {
        Map<String, Playing> roles();

        Map<String, Stream> streams();

        SceneState state();
    }

    enum EndReason {
        REQUESTED,
        OWNER_CLOSED,
        BRIDGE_DISABLED,
        TARGET_LOST,
        PROVIDER_ERROR,
        STREAM_EXPIRED,
        CLIP_FINISHED,
        SCENE_ENDED,
        VIEWER_LEFT,
        VIEWER_TIMEOUT,
        BINDING_CHANGED,
        ASSET_MISSING,
        RENDER_BUDGET_EXCEEDED
    }

    /** Events describe server state and submitted deliveries, never a rendering acknowledgement. */
    sealed interface Lifecycle
            permits TargetEvent, SessionEvent, DeliveryEvent, DeliveryRejected, SceneEvent, LifecycleOverflow {}

    record TargetEvent(UUID target, long generation, Kind kind, Optional<EndReason> closed)
            implements Lifecycle {}

    record SessionEvent(
            UUID target, long generation, UUID session, String layer, Optional<EndReason> closed)
            implements Lifecycle {}

    record DeliveryEvent(
            UUID target,
            long generation,
            UUID session,
            UUID delivery,
            UUID viewer,
            Binding binding,
            Optional<EndReason> closed)
            implements Lifecycle {}

    /** A new viewer delivery was refused before transmission; other viewers keep their layers. */
    record DeliveryRejected(UUID target, long generation, UUID session, UUID viewer, EndReason reason)
            implements Lifecycle {}

    record SceneEvent(UUID scene, SceneState state) implements Lifecycle {}

    /** A heavily overloaded listener lost intermediate events. Query current handle state to resynchronize. */
    record LifecycleOverflow(int skipped) implements Lifecycle {}

    interface Owner extends Subscription {
        /** Observe subsequent owner-local changes on the server thread. Close the subscription to stop delivery. */
        Subscription onLifecycle(java.util.function.Consumer<Lifecycle> listener);

        Rig registerRig(Rig rig);

        Clip registerClip(Clip clip);

        /** Validate and register the entire batch atomically. Failure installs no clips.
         * Cache capacity failures use AnimationCapacityException; invalid clips do not. */
        default void registerClips(List<Clip> clips) {
            throw new UnsupportedOperationException("Atomic clip registration unavailable");
        }

        /** Release all requested registrations only if none is playing/preparing or transferring.
         * Returns false without changing any registration if a current version is pinned. */
        default boolean releaseClipsIfUnused(Set<ActionId> ids) {
            throw new UnsupportedOperationException("Atomic idle clip release unavailable");
        }

        /** Install a new version for future plays. Active playbacks keep their original bytes and timeline. */
        Clip replaceClip(Clip clip);

        /** Remove future-play registration; existing playbacks retain the original asset until completion. */
        default boolean releaseClip(ActionId id) { throw new UnsupportedOperationException("Clip release unavailable"); }

        /** Deliver an owned clip without creating an actor or timeline. True only after exact asset ACK. Call again while pending. */
        default boolean prepareClip(UUID viewer, ActionId clip) { throw new UnsupportedOperationException("Detached clip preparation unavailable"); }
        /** Read-only current-epoch readiness for the currently registered version. */
        default boolean clipReady(UUID viewer, ActionId clip) { return false; }

        Target track(UUID entity);

        Target registerTarget(UUID id, Kind kind, Rig rig, TargetProvider provider);

        Stream openStream(Target target, Layer layer);

        /** An extended stream is sent only to viewers with the corresponding rig capability. */
        default Stream openStream(Target target, Layer layer, Rig rig) {
            if (!target.rig().equals(rig))
                throw new UnsupportedOperationException("Extended rig unavailable");
            return openStream(target, layer);
        }

        Playing play(Target target, Layer layer, ActionId clip, Playback playback);

        /** Dynamic server-side audience evaluated per playback on the platform thread.
         * Losing visibility removes the layer immediately, including already delivered plays. */
        default Playing playTo(Target target, Layer layer, ActionId clip, Playback playback,
                               java.util.function.Predicate<UUID> audience) {
            throw new UnsupportedOperationException("Per-playback audience unavailable");
        }

        /** One to eight total clip/stream roles share a monotonic start time and required-viewer asset readiness.
         * A single role retains the full scene lifecycle; this does not bypass player consent or viewer capabilities.
         * Caller verifies gameplay consent and passes consenting player IDs. */
        default Scene playScene(
                List<Role> roles,
                SceneStop policy,
                Set<UUID> consentingPlayers,
                Set<UUID> requiredViewers) {
            return playScene(roles, List.of(), policy, consentingPlayers, requiredViewers);
        }

        /** Open every role together. Publish a first full frame to each stream before readiness expires. */
        default Scene playScene(
                List<Role> roles,
                List<StreamRole> streams,
                SceneStop policy,
                Set<UUID> consentingPlayers,
                Set<UUID> requiredViewers) {
            return playScene(
                    roles, streams, policy, consentingPlayers, requiredViewers, Optional.empty());
        }

        Scene playScene(
                List<Role> roles,
                List<StreamRole> streams,
                SceneStop policy,
                Set<UUID> consentingPlayers,
                Set<UUID> requiredViewers,
                Optional<SceneAnchor> anchor);
    }

    /** The namespace is reserved until close. Paper also releases it when its owning plugin disables. */
    Owner owner(String pluginName);

    Set<Capability> capabilities(UUID viewer);

    Map<String, Long> diagnostics();

    private static Rig heldItemsRig() {
        var bones = new ArrayList<>(HUMANOID.bones());
        for (String side : List.of("right", "left")) {
            bones.add(
                    new Bone(
                            side + "_item",
                            side + "_arm",
                            new Transform(null, null, null, null, null),
                            Set.of(Channel.TRANSLATION, Channel.ROTATION)));
        }
        return new Rig(new ActionId("expertbridge:humanoid_held_items"), 1, bones);
    }

    private static Rig builtin(String id, String... names) {
        var bones = new ArrayList<Bone>();
        for (String name : names) {
            String parent =
                    name.equals("root")
                            ? null
                            : name.equals("torso") || name.endsWith("_leg") ? "root" : "torso";
            var channels = EnumSet.of(Channel.TRANSLATION, Channel.ROTATION, Channel.SCALE);
            if (id.equals("humanoid")
                    && (name.equals("torso") || name.endsWith("_arm") || name.endsWith("_leg")))
                channels.add(Channel.BEND);
            bones.add(
                    new Bone(name, parent, new Transform(null, null, null, null, null), channels));
        }
        return new Rig(new ActionId("expertbridge:" + id), 1, bones);
    }

    private static Map<String, Set<Channel>> immutableMask(Map<String, Set<Channel>> source) {
        if (source.size() > MAX_BONES) throw new IllegalArgumentException("Mask bone limit");
        var copy = new HashMap<String, Set<Channel>>();
        source.forEach(
                (key, value) -> {
                    boneId(key);
                    copy.put(key, Set.copyOf(value));
                });
        return Map.copyOf(copy);
    }

    private static void boneId(String value) {
        if (value == null || !value.matches("[a-z0-9_./-]{1,48}"))
            throw new IllegalArgumentException("Invalid bone or layer ID");
    }

    private static void bounded(float value, float min, float max) {
        if (!Float.isFinite(value) || value < min || value > max)
            throw new IllegalArgumentException("Transform or playback value outside bounds");
    }
}
