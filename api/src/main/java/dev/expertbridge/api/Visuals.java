package dev.expertbridge.api;

import java.util.*;

/** Declarative visual API: v1 scenes plus negotiated v2 held-item replacements. No URLs, executable code, hitboxes or client-owned gameplay. */
public interface Visuals {
    enum ResourceStage { QUEUED, SENDING, WAITING_ACK, READY, RETRY_WAIT, FAILED }
    enum ResourceFailure { NONE, CLIENT_REJECTED, ACK_TIMEOUT, RETRY_LIMIT, ARCHIVE_UNAVAILABLE }
    enum CatalogStage { UNKNOWN, PREPARING, RESIDENT, REJECTED }
    /** Submitted payload bytes are not delivery or readiness. totalBytes=-1 means unknown. */
    record ResourceStatus(ResourceStage stage, int attempts, long sentBytes, long totalBytes, ResourceFailure reason) {}
    /** Non-mutating owner-thread snapshot, at most 64 namespaces, no payload/hash/private path. */
    default Map<String, ResourceStatus> resourceStatus(UUID viewer) { return Map.of(); }

    int VERSION = 22;
    int TIMED_TRACK_TEMPLATE_VERSION = 22;
    int WIDE_RESOURCE_CHUNK_VERSION = 21;
    int MOB_BODY_VERSION = 20;
    int RESOURCE_RELEASE_VERSION = 19;
    /** Native bounded PNG/TrueType GUI assets in authenticated bundles. */
    int GUI_RESOURCE_VERSION = 14;
    int PCM_RESOURCE_VERSION = 15;
    int PREPARE_RELEASE_VERSION = 16;
    int DEFINITION_RETIREMENT_VERSION = 17;
    /** A player-entity model part with this group supplies a wide and a slim skin-UV atlas. */
    int SKIN_OVERLAY_VERSION = 18;
    String SKIN_OVERLAY_GROUP = "skin_uv";
    int MAX_INSTANCES = 256;
    /** v10 bounded definition cache and resource-bank readiness; no gameplay capability. */
    record AudioBank(String namespace, String hash, List<String> events) {
        public AudioBank {
            if (namespace == null || namespace.length()>64) throw new IllegalArgumentException("Audio namespace budget");
            resource(namespace + ":bank");
            if (hash == null || !hash.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Audio bank hash");
            events = List.copyOf(events);
            if (events.isEmpty() || events.size() > 256 || new HashSet<>(events).size() != events.size()
                    || events.stream().mapToInt(String::length).sum()>24_000)
                throw new IllegalArgumentException("Audio bank event budget");
            for (String event : events) { resource(event); if (!event.startsWith(namespace + ":")) throw new IllegalArgumentException("Audio namespace"); }
        }
    }
    default Map<String, AudioBank> audioBanks(UUID viewer) { return Map.of(); }
    default boolean soundReady(UUID viewer, String event) {
        int split = event.indexOf(':'); if (split < 1) return false;
        var bank = audioBanks(viewer).get(event.substring(0,split));
        return bank != null && bank.events().contains(event);
    }

    /** Install an opaque, bounded sound bank for one client; implementations may queue delivery. */
    default boolean installResourceBundle(UUID viewer, String namespace, byte[] archive) { return false; }

    /** Pure immutable preparation, safe off-thread; callers own their worker lifecycle. */
    default PreparedResourceBundle prepareResourceBundle(byte[] archive) { return PreparedResourceBundle.prepare(archive); }

    /**
     * An authored visual definition and its exact mesh dependency from the same immutable bundle.
     * Hashes in the manifest bind the definition to that dependency.
     */
    record PreparedMeshAsset(Asset definition, VisualMesh.Asset mesh, String definitionHash, String meshHash) {}

    /** Validate and decode an authored mesh manifest on a worker. Bundles without definitions return an empty list. */
    default List<PreparedMeshAsset> prepareMeshCatalog(String namespace, PreparedResourceBundle bundle) { return List.of(); }

    /** Owner-thread queue admission using already prepared data; true does not imply client readiness. */
    default boolean installPreparedResourceBundle(UUID viewer, String namespace, PreparedResourceBundle bundle) { return false; }

    /** True only after this client acknowledged installation of this exact archive in its current session. */
    default boolean resourceReady(UUID viewer, String namespace, String archiveSha256) { return false; }

    /** True after the exact resource bundle is applied and its finite mesh catalog is resident. */
    default boolean catalogReady(UUID viewer, String namespace, String archiveSha256) { return false; }
    default Map<String, CatalogStage> catalogStatus(UUID viewer) { return Map.of(); }

    /** Exact registered visual definition and mesh dependency hash for profile declarations. */
    default Optional<String> definitionDigest(ActionId asset) { return Optional.empty(); }

    /** The immutable registered definition, including its animation node keys. */
    default Optional<Asset> definition(ActionId asset) { return Optional.empty(); }

    /** Announce a known ordinary pack immediately before issuing its vanilla offer. */
    default boolean expectVanillaPack(UUID viewer, UUID pack) { return false; }

    /** Seal the group of ordinary pack offers announced and sent for this viewer. */
    default void finishVanillaPackBatch(UUID viewer) {}

    /** Play one registered bank event at an authoritative world position. */
    default boolean playAudio(UUID viewer, String event, String dimension, Vec origin, float volume, float pitch) { return false; }

    enum Bone {
        INHERIT,
        ROOT,
        TORSO,
        HEAD,
        LEFT_ARM,
        RIGHT_ARM,
        LEFT_LEG,
        RIGHT_LEG,
        CAMERA,
        BODY_CENTER,
        LEFT_HAND,
        RIGHT_HAND,
        CAPE,
        ELYTRA,
        BODY_ROOT,
        /** Root attachment that replaces a tracked non-player living model. */
        MOB_BODY;

        public boolean equipmentSocket() {
            return this == LEFT_HAND || this == RIGHT_HAND || this == CAPE || this == ELYTRA;
        }
    }

    enum Target {
        WORLD,
        ENTITY,
        NODE
    }

    enum Kind {
        MODEL,
        RIBBON
    }

    enum View {
        ALWAYS,
        THIRD_PERSON,
        CAMERA_SAFE,
        FIRST_PERSON
    }

    record Vec(double x, double y, double z) {
        public static final Vec ZERO = new Vec(0, 0, 0), ONE = new Vec(1, 1, 1);

        public Vec {
            finite(x, y, z);
            if (Math.max(Math.max(Math.abs(x), Math.abs(y)), Math.abs(z)) > 30_000_000)
                throw new IllegalArgumentException("Coordinate limit");
        }
    }

    record Rotation(float x, float y, float z, float w) {
        public static final Rotation IDENTITY = new Rotation(0, 0, 0, 1);

        public Rotation {
            finite(x, y, z, w);
            double norm = x * x + y * y + z * z + w * w;
            if (Math.abs(norm - 1) > .025)
                throw new IllegalArgumentException("Rotation must be a unit quaternion");
        }
    }

    record Transform(Vec position, Rotation rotation, Vec scale) {
        public static final Transform IDENTITY =
                new Transform(Vec.ZERO, Rotation.IDENTITY, Vec.ONE);

        public Transform {
            Objects.requireNonNull(position);
            Objects.requireNonNull(rotation);
            Objects.requireNonNull(scale);
            if (Math.abs(position.x) > 16 || Math.abs(position.y) > 16 || Math.abs(position.z) > 16)
                throw new IllegalArgumentException("Local transform translation limit");
            if (scale.x <= 0
                    || scale.y <= 0
                    || scale.z <= 0
                    || scale.x > 16
                    || scale.y > 16
                    || scale.z > 16) throw new IllegalArgumentException("Scale limit");
        }
    }

    /** WORLD uses offset as an absolute world position; ENTITY/NODE offsets are local to the bone. */
    record Attachment(
            Target target,
            String dimension,
            UUID entity,
            UUID parent,
            String node,
            Bone bone,
            Vec offset) {
        public Attachment {
            Objects.requireNonNull(target);
            resource(dimension);
            Objects.requireNonNull(bone);
            Objects.requireNonNull(offset);
            node = node == null ? "" : node;
            if (target == Target.ENTITY && (entity == null || parent != null)
                    || target == Target.NODE && (parent == null || entity != null)
                    || target == Target.WORLD && (entity != null || parent != null))
                throw new IllegalArgumentException("Invalid attachment target");
            if (target == Target.NODE) key(node);
            else if (!node.isEmpty()) throw new IllegalArgumentException("Unexpected parent node");
            if (bone == Bone.MOB_BODY && target != Target.ENTITY)
                throw new IllegalArgumentException("Mob body requires an entity attachment");
            if (target != Target.WORLD
                    && (Math.abs(offset.x) > 16
                            || Math.abs(offset.y) > 16
                            || Math.abs(offset.z) > 16))
                throw new IllegalArgumentException("Local attachment offset limit");
        }

        public static Attachment world(String dimension, Vec at) {
            return new Attachment(Target.WORLD, dimension, null, null, "", Bone.ROOT, at);
        }

        /** A new origin within the same world does not replace the visual owner. */
        public boolean sameSource(Attachment other) {
            return equals(other) || target == Target.WORLD && other.target == Target.WORLD && dimension.equals(other.dimension);
        }

        public static Attachment entity(String dimension, UUID id, Bone bone, Vec offset) {
            return new Attachment(Target.ENTITY, dimension, id, null, "", bone, offset);
        }

        public static Attachment node(String dimension, UUID instance, String node, Vec offset) {
            return new Attachment(
                    Target.NODE, dimension, null, instance, node, Bone.INHERIT, offset);
        }
    }

    /** The model pivot is its beginning in model-local blocks; ribbon length scales only local -Y. */
    record Model(String item, float length, Vec pivot, String group, float width) {
        public Model(String item, float length, Vec pivot) {
            this(item, length, pivot, "", 1);
        }

        public Model(String item, float length, Vec pivot, String group) {
            this(item, length, pivot, group, 1);
        }

        public Model {
            finite(width);
            if (width <= 0 || width > 4) throw new IllegalArgumentException("Ribbon width scale");
            group = group == null ? "" : group;
            if (!group.isEmpty()) key(group);
            resource(item);
            finite(length);
            Objects.requireNonNull(pivot);
            if (length <= 0 || length > 8) throw new IllegalArgumentException("Model length");
            if (Math.abs(pivot.x) > 4 || Math.abs(pivot.y) > 4 || Math.abs(pivot.z) > 4)
                throw new IllegalArgumentException("Model pivot");
        }
    }

    record Part(
            String key,
            String parent,
            Bone bone,
            Kind kind,
            Transform transform,
            List<Model> models,
            int segments,
            View view,
            float inertia,
            float sag) {
        public Part {
            Visuals.key(key);
            parent = parent == null ? "" : parent;
            if (!parent.isEmpty()) Visuals.key(parent);
            Objects.requireNonNull(bone);
            if (bone == Bone.MOB_BODY) throw new IllegalArgumentException("Mob body must attach an instance");
            Objects.requireNonNull(kind);
            Objects.requireNonNull(transform);
            Objects.requireNonNull(view);
            models = List.copyOf(models);
            finite(inertia, sag);
            if (models.isEmpty()
                    || models.size() > 32
                    || segments < 1
                    || segments > 24
                    || inertia < 0
                    || inertia > 1
                    || sag < 0
                    || sag > 4) throw new IllegalArgumentException("Visual part limits");
        }
    }

    record Asset(ActionId id, List<Part> parts) {
        public Asset {
            Objects.requireNonNull(id);
            parts = List.copyOf(parts);
            if (parts.isEmpty() || parts.size() > 32)
                throw new IllegalArgumentException("Asset node limit");
            var prior = new HashSet<String>();
            for (var part : parts) {
                if (!part.parent.isEmpty() && !prior.contains(part.parent))
                    throw new IllegalArgumentException("Parents must precede children");
                if (!prior.add(part.key)) throw new IllegalArgumentException("Duplicate node");
                for (var model : part.models)
                    if (!model.item.startsWith(id.value().split(":", 2)[0] + ":")
                            && !model.item.startsWith("minecraft:"))
                        throw new IllegalArgumentException("Asset namespace ownership");
            }
        }
    }

    record Node(
            String key,
            boolean visible,
            Transform transform,
            int model,
            int tip,
            List<Attachment> path,
            boolean throughView) {
        public Node {
            Visuals.key(key);
            Objects.requireNonNull(transform);
            path = List.copyOf(path);
            if (model < 0 || model > 31 || tip < 0 || tip > 31 || path.size() > 8)
                throw new IllegalArgumentException("Node state limits");
        }
    }

    record Instance(
            UUID id,
            long generation,
            ActionId asset,
            Attachment attachment,
            Transform transform,
            List<Node> nodes) {
        public Instance {
            Objects.requireNonNull(id);
            Objects.requireNonNull(asset);
            Objects.requireNonNull(attachment);
            Objects.requireNonNull(transform);
            nodes = List.copyOf(nodes);
            if (generation < 1
                    || nodes.size() > 32
                    || nodes.stream().map(Node::key).distinct().count() != nodes.size())
                throw new IllegalArgumentException("Instance state limits");
            if (nodes.stream().flatMap(node -> node.path.stream()).anyMatch(a -> a.bone == Bone.MOB_BODY))
                throw new IllegalArgumentException("Mob body must attach the root");
            if (id.equals(attachment.parent)) throw new IllegalArgumentException("Self attachment");
        }
    }

    record Keyframe(int millis, Transform transform) {
        public Keyframe {
            Objects.requireNonNull(transform);
            if (millis < 0 || millis > 60_000) throw new IllegalArgumentException("Keyframe time");
        }
    }

    record Animation(UUID instance, String node, List<Keyframe> frames, boolean loop) {
        public Animation {
            Objects.requireNonNull(instance);
            key(node);
            frames = animationFrames(frames);
        }
    }

    static List<Keyframe> animationFrames(List<Keyframe> frames) {
        frames = List.copyOf(frames);
        if (frames.size() < 2 || frames.size() > 16 || frames.getFirst().millis != 0)
            throw new IllegalArgumentException("Animation frame limits");
        int prior = -1;
        for (var frame : frames) {
            if (frame.millis <= prior) throw new IllegalArgumentException("Nonmonotonic keyframes");
            prior = frame.millis;
        }
        return frames;
    }

    enum CueShape {
        ACCEPT,
        RELEASE,
        IMPACT
    }

    /** A bounded, transient visual. The optional vanilla sound plays only once at the origin. */
    record Cue(
            UUID id,
            UUID cast,
            UUID caster,
            String dimension,
            Vec origin,
            long startTick,
            long seed,
            CueShape shape,
            int rgb,
            double radius,
            int durationMillis,
            String sound,
            float volume,
            float pitch) {
        public Cue {
            Objects.requireNonNull(id);
            resource(dimension);
            Objects.requireNonNull(origin);
            Objects.requireNonNull(shape);
            finite(radius, volume, pitch);
            if (startTick < 0
                    || rgb < 0
                    || rgb > 0xffffff
                    || radius < .1
                    || radius > 64
                    || durationMillis < 50
                    || durationMillis > 1000
                    || volume < 0
                    || volume > 1
                    || pitch < .5f
                    || pitch > 2f
                    || Math.abs(origin.x()) > 30_000_000
                    || Math.abs(origin.y()) > 2048
                    || Math.abs(origin.z()) > 30_000_000)
                throw new IllegalArgumentException("Visual cue limits");
            if (!sound.isEmpty()) {
                resource(sound);
                if (!sound.startsWith("minecraft:"))
                    throw new IllegalArgumentException("Only vanilla cue sounds are supported");
            }
        }
    }

    /** Conceal a matching native held item only while this replacement instance is rendered.
     * v2 optional extension; a v1 viewer always keeps its native item. PDC byte match is exact. */
    record HeldMask(
            UUID instance, String item, String tagKey, int tagValue, Vec firstPersonOffset) {
        public HeldMask {
            Objects.requireNonNull(instance);
            resource(item);
            resource(tagKey);
            Objects.requireNonNull(firstPersonOffset);
            if (tagValue < Byte.MIN_VALUE
                    || tagValue > Byte.MAX_VALUE
                    || Math.abs(firstPersonOffset.x()) > .75
                    || firstPersonOffset.y() > -.25
                    || firstPersonOffset.y() < -1.2
                    || firstPersonOffset.z() > -.3
                    || firstPersonOffset.z() < -1.5)
                throw new IllegalArgumentException("Held visual limits");
        }
    }

    enum Grip {
        FREE,
        TWO_HANDS
    }

    /** Optional v3 presentation cue. It never changes inventory or the actual player pose. */
    record HeldPose(UUID instance, Grip grip, int transitionMillis) {
        public HeldPose {
            Objects.requireNonNull(instance);
            Objects.requireNonNull(grip);
            if (transitionMillis < 0 || transitionMillis > 2000)
                throw new IllegalArgumentException("Held pose transition limit");
        }
    }

    /** Local owner-camera presentation. Replaces world translation/rotation, retaining instance
     * scale and node animations. Third-person and observers retain the complete world transform. */
    record Presentation(UUID instance, Vec firstPersonOffset, float scale) {
        public Presentation {
            Objects.requireNonNull(instance);
            Objects.requireNonNull(firstPersonOffset);
            finite(scale);
            if (Math.abs(firstPersonOffset.x()) > 1.25 || firstPersonOffset.y() < -1.25
                    || firstPersonOffset.y() > .5 || firstPersonOffset.z() > -.3
                    || firstPersonOffset.z() < -2 || scale < .1f || scale > 2)
                throw new IllegalArgumentException("First-person presentation limits");
        }
    }

    default boolean presentation(UUID viewer, Presentation presentation) { return false; }

    /** WORLD preserves ordinary lighting. EMISSIVE preserves texture color independently
     * of world light and directional face shading, while retaining normal world depth tests. */
    enum Lighting { WORLD, EMISSIVE }

    /** Optional v8 mesh-node material. Brightness is bounded vertex RGB modulation, not HDR. */
    /** Optional per-node vertex RGBA multiplier; white preserves the authored texture. */
    record Tint(UUID instance, String node, int argb) {
        public static final int WHITE = 0xffffffff;
        public Tint { Objects.requireNonNull(instance); key(node); }
    }

    record Material(UUID instance, String node, Lighting lighting, float brightness) {
        public Material {
            Objects.requireNonNull(instance);
            key(node);
            Objects.requireNonNull(lighting);
            finite(brightness);
            if (brightness < 0 || brightness > 1) throw new IllegalArgumentException("Material brightness limit");
        }
    }

    default boolean tint(UUID viewer, Tint tint) { return false; }

    default boolean material(UUID viewer, Material material) { return false; }

    /** Generic travelling light on a mesh surface. UV.v is distance along the surface;
     * geometry, depth testing, hitboxes and the actor pose remain unchanged. */
    record Surface(UUID instance, String node, float cyclesPerSecond, float wavelength,
                   float minBrightness) {
        public Surface {
            Objects.requireNonNull(instance);
            key(node);
            finite(cyclesPerSecond, wavelength, minBrightness);
            if (cyclesPerSecond < 0 || cyclesPerSecond > 4 || wavelength < .05f
                    || wavelength > 8 || minBrightness < .1f || minBrightness > 1)
                throw new IllegalArgumentException("Surface motion limits");
        }
    }

    /** Queue immutable resources without publishing an effect. v7 acknowledgement includes
     * the definition and every referenced mesh hash after native texture preparation. */
    default boolean prepare(UUID viewer, ActionId asset) { return false; }

    default boolean ready(UUID viewer, ActionId asset) { return false; }


    /** Start local surface light at the existing effect's age; no per-frame packets. */
    default boolean surfaceAt(UUID viewer, Surface surface, int elapsedMillis) { return false; }

    /** Renew the bounded lifetime of existing cosmetic instances. A lease never creates an
     * instance. v7; 1..256 distinct IDs and a timeout of 1000..30000 milliseconds. */
    default boolean lease(UUID viewer, Collection<UUID> instances, int timeoutMillis) {
        return false;
    }

    default int version(UUID viewer) {
        return supported(viewer) ? 1 : 0;
    }

    default boolean heldMask(UUID viewer, HeldMask mask) {
        return false;
    }

    default boolean heldPose(UUID viewer, HeldPose pose) {
        return false;
    }

    /** Bounded numeric geometry and embedded PNG only; no executable format or remote URL. */
    default boolean registerMesh(VisualMesh.Asset mesh) {
        return false;
    }

    default void unregisterMesh(ActionId id) {}

    boolean supported(UUID viewer);

    void register(Asset asset);

    void unregister(ActionId asset);

    boolean put(UUID viewer, Instance instance);

    boolean animate(UUID viewer, Animation animation);

    /** Start a clip at its current server age and retain that timeline through snapshots. */
    default boolean animateAt(UUID viewer, Animation animation, int elapsedMillis) {
        return false;
    }

    /** False means the caller should use its native fallback for this viewer. */
    default boolean cue(UUID viewer, Cue cue) {
        return false;
    }

    void remove(UUID viewer, UUID instance);

    void snapshot(UUID viewer);

    Map<String, Long> diagnostics();

    static void finite(double... values) {
        for (double v : values)
            if (!Double.isFinite(v)) throw new IllegalArgumentException("Nonfinite visual value");
    }

    static void key(String value) {
        if (value == null || !value.matches("[a-z0-9_./-]{1,64}") || value.contains(".."))
            throw new IllegalArgumentException("Invalid node key");
    }

    static void detailDistance(int blocks) {
        if (blocks < 4 || blocks > 256) throw new IllegalArgumentException("Visual detail distance must be 4 to 256 blocks");
    }

    static void resource(String value) {
        if (value == null
                || !value.matches("[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,160}")
                || value.contains("..")
                || value.contains("//"))
            throw new IllegalArgumentException("Invalid resource identifier");
    }
}
