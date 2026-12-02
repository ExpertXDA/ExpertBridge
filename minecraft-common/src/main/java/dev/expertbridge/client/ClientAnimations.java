package dev.expertbridge.client;

import dev.expertbridge.api.Animations;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationMath;
import dev.expertbridge.core.AnimationExpressions;
import dev.expertbridge.core.AnimationWire;
import dev.expertbridge.core.AnimationTickTimeline;
import dev.expertbridge.core.AnimationWire.*;
import dev.expertbridge.core.ServerAnimations;
import dev.expertbridge.core.Wire;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

import java.util.*;

public final class ClientAnimations {
    private static final boolean LAB = Boolean.getBoolean("expertbridge.lab");
    private static final long[] frameTimes = new long[120];
    private static final long[] samplingTimes = new long[120];
    private static long samplingNanos;
    private static int sampledTargets;
    private static int sampledTargetsTotal;
    private static int sampledModels;
    private static int sampledModelsTotal;
    private static int previewCloses;
    private static String lastLabStance = "";
    private static long lastFrame;
    private static int frameIndex;
    private static final int MAX_SESSIONS = 1024;
    private static final int BUFFER_MS = 100;
    private static AnimationExpressions.Budget scalarBudget = new AnimationExpressions.Budget(Animations.MAX_ACTIVE_SCALAR_OPS);
    private static long sampleGeneration;
    private static final Map<List<Sample>,AvatarScalarAdapter.Pose> composed = new HashMap<>();
    private static final int CACHE_BYTES = 32 * 1024 * 1024;
    private static final Map<UUID, Live> layers = new HashMap<>();
    private static final Map<Integer, List<Live>> byEntity = new HashMap<>();
    private static final Map<UUID, List<Live>> byModel = new HashMap<>();
    private static final Map<PreviewKey, List<Live>> previews = new HashMap<>();
    private static final AnimationTickTimeline ticks = new AnimationTickTimeline();
    private static final Map<LivingEntityRenderState, List<Sample>> renderState =
            new WeakHashMap<>();
    private static final Map<String, Asset> clips = new LinkedHashMap<>(64, .75f, true);
    private static long epoch, sequence, lastContact;
    private static boolean leased;
    private static long offset = Long.MAX_VALUE;
    private static int bytes;
    private static long decodedBytes;
    private static Transfer transfer;
    private static SceneAssembly sceneAssembly;

    private record SceneAssembly(UUID id, byte[] bytes, int next) {}

    private static ClientLevel level;

    private record PreviewKey(UUID window, String node) {}

    private record Asset(Clip clip, int size) {}

    private record Transfer(String hash, byte[] data, int next, long lastPart) {}

    public record Sample(UUID session, Layer layer, float weight, Map<String, Transform> values,
                         Map<String, Double> scalars, Map<String,Integer> binary32) {
        public Sample(UUID session, Layer layer, float weight, Map<String, Transform> values) { this(session, layer, weight, values, Map.of(), Map.of()); }
        public Sample(UUID session, Layer layer, float weight, Map<String, Transform> values, Map<String,Double> scalars) { this(session,layer,weight,values,scalars,Map.of()); }
        public Sample { values=Map.copyOf(values);var channels=new SampledChannels(scalars,binary32);scalars=channels.scalars();binary32=channels.binary32(); }
    }

    private record Timed(long time, Map<String, Transform> values, ScalarPose scalars) {}

    private static final class Live {
        final UUID id;
        final UUID source;
        final Actor actor;
        final Layer layer;
        final long started;
        final long received;
        final ArrayDeque<Timed> poses = new ArrayDeque<>(8);
        Entity entity;
        Clip clip;
        Play play;
        long stop = Long.MAX_VALUE;
        int fade;
        boolean stopped;
        boolean previewSeen;
        double markerCursor;
        long nextLabTrace;
        int peakScalarTargets,peakBinary32Targets;
        boolean binary32Session,reserveComposition,avatarScalarStream;
        long sampledGeneration=-1;
        Sample cachedSample;

        Live(UUID id, UUID source, Actor actor, Layer layer, long started, long now) {
            this.id = id;
            this.source = source;
            this.actor = actor;
            this.layer = layer;
            this.started = started;
            received = now;
        }

        void resolve(long now) {
            if (actor.kind() == Kind.MODEL
                    || actor.kind() == Kind.PREVIEW
                    || entity != null
                    || level == null
                    || now - received > 500) return;
            Entity candidate = level.getEntity(actor.binding().entityId());
            if (candidate != null
                    && AnimationActorIdentity.matches(candidate, actor)
                    && matches(candidate, actor.kind())) entity = candidate;
        }

        boolean stale(long now) {
            if (level == null || !world(actor, level)) return true;
            if (actor.kind() == Kind.PREVIEW) {
                var screen = Minecraft.getInstance().screen;
                boolean visible =
                        screen instanceof RemoteUiScreen remote
                                && remote.session().equals(actor.binding().entityUuid());
                if (!visible && (previewSeen || now - received > 500)) return true;
                previewSeen |= visible;
            } else if (actor.kind() != Kind.MODEL && entity == null) {
                resolve(now);
                if (entity == null && now - received > 500) return true;
            } else if (entity != null
                    && (entity.isRemoved()
                            || entity != level.getEntity(actor.binding().entityId()))) return true;
            long stopTime = stop;
            int fadeTime = fade;
            if (!stopped && !poses.isEmpty()) {
                stopTime = poses.getLast().time + ServerAnimations.TTL;
                fadeTime = layer.fadeOutMs();
            }
            long time = serverNow(now);
            return stopTime != Long.MAX_VALUE && time >= stopTime && time - stopTime >= fadeTime;
        }

        Sample sample(long now) {
            if(sampledGeneration==sampleGeneration)return cachedSample;
            sampledGeneration=sampleGeneration;
            return cachedSample=sample(now,scalarBudget);
        }

        Sample sample(long now,AnimationExpressions.Budget evaluationBudget) {
            long time = serverNow(now);
            long stopTime = stop;
            int fadeTime = fade;
            if (!stopped && !poses.isEmpty()) {
                stopTime = poses.getLast().time + ServerAnimations.TTL;
                fadeTime = layer.fadeOutMs();
            }
            float weight = AnimationMath.layerWeight(layer, time, started, stopTime, fadeTime);
            if (weight <= 0) return null;
            if (clip != null) {
                long sampledTime = Math.min(time, stopTime);
                double position = elapsed(sampledTime);
                if (LAB && layer.id().startsWith("qa_clock_") && now >= nextLabTrace) {
                    nextLabTrace = now + 500;
                    com.mojang.logging.LogUtils.getLogger()
                            .info(
                                    "ANIMATION_CLOCK clock={} local_ms={} position_ms={}",
                                    play.clock(),
                                    now,
                                    position);
                }
                var values =
                        AnimationMath.sample(
                                clip,
                                AnimationMath.phase(
                                        clip, play.loop(), play.repetitions(), position),
                                play.mirror());
                try {
                    var scalars = clipScalars(clip, AnimationMath.phase(clip, play.loop(), play.repetitions(), position),evaluationBudget);
                    return new Sample(source, layer, weight,
                            AnimationMath.alignRoot(values, play.rootAlignment()), scalars.scalars(),scalars.binary32());
                } catch (IllegalArgumentException invalid) {
                    stopped = true; stop = time; fade = 0;
                    com.mojang.logging.LogUtils.getLogger().warn("Rejected animation scalar evaluation: {}", invalid.getMessage());
                    return null;
                }
            }
            if (poses.isEmpty()) return null;
            long sampled = Math.min(time, stopTime) - BUFFER_MS;
            while (poses.size() > 2) {
                var frames = poses.iterator();
                frames.next();
                if (frames.next().time > sampled) break;
                poses.removeFirst();
            }
            var frames = poses.iterator();
            Timed a = frames.next(), b = frames.hasNext() ? frames.next() : a;
            float fraction =
                    a == b
                            ? 0
                            : AnimationMath.unit((sampled - a.time) / (double) (b.time - a.time));
            var pose = a == b ? a.values : AnimationMath.interpolate(a.values, b.values, fraction);
            if (LAB && layer.id().equals("qa_stream") && now >= nextLabTrace) {
                nextLabTrace = now + 33;
                com.mojang.logging.LogUtils.getLogger()
                        .info(
                                "ANIMATION_STREAM_SAMPLE left={} right={} target={} fraction={}",
                                a.time,
                                b.time,
                                sampled,
                                fraction);
            }
            try {
                var scalars=AnimationMath.sampleChannels(a.scalars(),b.scalars(),fraction,evaluationBudget);
                return new Sample(source,layer,weight,pose,scalars.scalars(),scalars.binary32());
            } catch(IllegalArgumentException invalid) {
                stopped=true;stop=time;fade=0;
                com.mojang.logging.LogUtils.getLogger().warn("Rejected animation scalar evaluation: {}",invalid.getMessage());
                return null;
            }
        }

        double elapsed(long time) {
            if (play.paused()) return play.position();
            double delta =
                    play.clock() == Clock.SERVER_TICKS
                            ? sampledTick(time) - play.tickTime()
                            : time - play.sampled();
            return Math.min(
                    AnimationMath.end(clip, play.loop(), play.repetitions()),
                    play.position() + Math.max(0, delta) * play.speed());
        }

        void markers(long now) {
            if (clip == null || clip.markers().isEmpty() || stopped || play.paused()) return;
            if (actor.kind() == Kind.PREVIEW
                    ? !previewSeen
                    : actor.kind() != Kind.MODEL && entity == null) return;
            double position = elapsed(serverNow(now));
            AnimationMath.crossedMarkers(
                    clip,
                    play.loop(),
                    play.repetitions(),
                    markerCursor,
                    position,
                    marker -> {
                        if (LAB)
                            com.mojang.logging.LogUtils.getLogger()
                                    .info(
                                            "ANIMATION_MARKER effect={} id={}",
                                            marker.effect(),
                                            marker.id());
                        switch (marker.effect()) {
                            case CHIME -> {
                                if (entity != null)
                                    level.playLocalSound(
                                            entity,
                                            net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME
                                                    .value(),
                                            net.minecraft.sounds.SoundSource.PLAYERS,
                                            .35f,
                                            1);
                                else
                                    Minecraft.getInstance()
                                            .getSoundManager()
                                            .play(
                                                    net.minecraft.client.resources.sounds
                                                            .SimpleSoundInstance.forUI(
                                                            net.minecraft.sounds.SoundEvents
                                                                    .NOTE_BLOCK_CHIME,
                                                            1));
                            }
                            case SPARK -> {
                                if (entity != null)
                                    level.addParticle(
                                            net.minecraft.core.particles.ParticleTypes.END_ROD,
                                            entity.getX(),
                                            entity.getEyeY(),
                                            entity.getZ(),
                                            0,
                                            .04,
                                            0);
                            }
                        }
                    });
            markerCursor = Math.max(markerCursor, position);
        }
    }

    private ClientAnimations() {}

    /** A bounded evaluation cycle starts at each logical control tick or render HEAD, before camera extraction.
     * Packet updates invalidate samples inside this cycle without replenishing its shared budget. */
    static void beginEvaluationCycle(){sampleGeneration++;composed.clear();scalarBudget=new AnimationExpressions.Budget(Animations.MAX_ACTIVE_SCALAR_OPS);}

    public static void labFrame() {
        if (!LAB) return;
        long now = System.nanoTime();
        if (lastFrame != 0) {
            frameTimes[frameIndex] = now - lastFrame;
            samplingTimes[frameIndex++] = samplingNanos;
            sampledTargetsTotal += sampledTargets;
            sampledModelsTotal += sampledModels;
        }
        samplingNanos = 0;
        sampledTargets = 0;
        sampledModels = 0;
        lastFrame = now;
        if (frameIndex == frameTimes.length) {
            long[] sorted = frameTimes.clone();
            Arrays.sort(sorted);
            long[] sampling = samplingTimes.clone();
            Arrays.sort(sampling);
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_FRAME_TIME samples={} p95_ns={} active={} frame_p50_ns={}"
                                    + " frame_p99_ns={} sampling_p50_ns={} sampling_p95_ns={}"
                                    + " sampling_p99_ns={} sampled_targets={} sampled_models={}",
                            sorted.length,
                            sorted[113],
                            layers.size(),
                            sorted[59],
                            sorted[118],
                            sampling[59],
                            sampling[113],
                            sampling[118],
                            sampledTargetsTotal,
                            sampledModelsTotal);
            frameIndex = 0;
            sampledTargetsTotal = 0;
            sampledModelsTotal = 0;
        }
    }

    public static void reset(long nextEpoch) {
        if (LAB && epoch != nextEpoch)
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_EPOCH old={} new={} cleared_layers={}",
                            epoch,
                            nextEpoch,
                            layers.size());
        epoch = nextEpoch;
        sequence = 0;
        lastContact = 0;
        leased = false;
        offset = Long.MAX_VALUE;
        clearLayers();
        ticks.clear();
        clips.clear();
        bytes = 0;decodedBytes=0;
        transfer = null;
        sceneAssembly = null;
        level = Minecraft.getInstance().level;
    }

    private static void clearLayers() {
        layers.clear();
        byEntity.clear();
        byModel.clear();
        previews.clear();
        renderState.clear();composed.clear();sampleGeneration++;
    }

    private static void syncLevel() {
        ClientLevel current = Minecraft.getInstance().level;
        if (current != level) {
            level = current;
            clearLayers();
        }
    }

    public static void tick() {
        beginEvaluationCycle();
        syncLevel();
        long now = now();
        if (transfer != null && now - transfer.lastPart() > 5_000) {
            transfer = null;
            if (LAB)
                com.mojang.logging.LogUtils.getLogger().info("ANIMATION_ASSET_PARTIAL_EXPIRED");
        }
        if (leased && !layers.isEmpty() && now - lastContact > ServerAnimations.PLAYBACK_LEASE) {
            boolean expired = false;
            for (var it = layers.values().iterator(); it.hasNext(); ) {
                Live live = it.next();
                if (live.play == null || live.stopped) continue;
                it.remove();
                forget(live);
                expired = true;
            }
            if (expired) {
                renderState.clear();
                if (LAB)
                    com.mojang.logging.LogUtils.getLogger()
                            .info("ANIMATION_PLAYBACK_LEASE_EXPIRED");
                ClientBridge.animationRefresh();
            }
        }
        for (var it = layers.values().iterator(); it.hasNext(); ) {
            Live live = it.next();
            if (!live.stale(now)) {
                live.markers(now);
                continue;
            }
            it.remove();
            forget(live);
        }
    }

    private static void forget(Live live) {
        Binding binding = live.actor.binding();
        if (live.actor.kind() == Kind.MODEL) remove(byModel, binding.entityUuid(), live);
        else if (live.actor.kind() == Kind.PREVIEW)
            remove(previews, new PreviewKey(binding.entityUuid(), binding.previewNode()), live);
        else remove(byEntity, binding.entityId(), live);
    }

    private static <K> void remove(Map<K, List<Live>> index, K key, Live live) {
        var list = index.get(key);
        if (list != null) {
            list.remove(live);
            if (list.isEmpty()) index.remove(key);
        }
    }

    public static void receive(Wire.AnimationData packet) {
        if (packet.epoch() != epoch || packet.sequence() <= sequence) {
            if (LAB)
                com.mojang.logging.LogUtils.getLogger()
                        .info(
                                "ANIMATION_STALE_FRAME reason={} sequence={} current={}",
                                packet.epoch() != epoch ? "epoch" : "sequence",
                                packet.sequence(),
                                sequence);
            return;
        }
        syncLevel();
        long now = now();
        try {
            Message message = AnimationWire.decode(packet.bytes());
            sequence = packet.sequence();
            lastContact = now;
            switch (message) {
                case Heartbeat ignored -> leased = true;
                case Chunk chunk -> accept(chunk, now);
                case Stop stop -> {
                    Live live = layers.get(stop.session());
                    if (live != null) {
                        if (LAB)
                            com.mojang.logging.LogUtils.getLogger()
                                    .info(
                                            "ANIMATION_STOP delivery={} fade_ms={}",
                                            live.id,
                                            stop.fadeMs());
                        if (stop.fadeMs() == 0) {
                            layers.remove(live.id);
                            forget(live);
                        } else if (!live.stopped) {
                            live.stop = serverNow(now);
                            live.fade = stop.fadeMs();
                            live.stopped = true;
                            invalidate(live);
                        }
                    }
                }
                case Pose pose -> pose(pose, now);
                case Play play -> start(play, now);
                case PlayGroup group -> startScene(new ArrayList<>(group.roles()), now);
                case SceneStart group -> startScene(group.roles(), now);
                case ScenePart part -> scenePart(part, now);
                case TickClock tick -> {
                    ticks.accept(tick);
                }
            }
        } catch (IllegalArgumentException invalid) {
            // A malformed optional visual cannot interrupt input or disconnect the player.
            if (LAB)
                com.mojang.logging.LogUtils.getLogger()
                        .info("ANIMATION_FRAME_REJECTED sequence={}", packet.sequence());
        }
    }

    private static void scenePart(ScenePart part, long now) {
        if (part.index() == 0)
            sceneAssembly = new SceneAssembly(part.transfer(), new byte[part.size()], 0);
        if (sceneAssembly == null
                || !sceneAssembly.id.equals(part.transfer())
                || sceneAssembly.bytes.length != part.size()
                || sceneAssembly.next != part.index()) {
            sceneAssembly = null;
            return;
        }
        byte[] data = part.data();
        System.arraycopy(
                data,
                0,
                sceneAssembly.bytes,
                part.index() * AnimationWire.CHUNK_BYTES,
                data.length);
        if (part.index() + 1 == AnimationWire.count(part.size())) {
            byte[] complete = sceneAssembly.bytes;
            sceneAssembly = null;
            startScene(AnimationWire.decodeScene(complete).roles(), now);
        } else
            sceneAssembly =
                    new SceneAssembly(part.transfer(), sceneAssembly.bytes, part.index() + 1);
    }

    private static void startScene(List<Message> roles, long now) {
        if (level == null || layers.size() + roles.size() > MAX_SESSIONS) return;
        var ids = new HashSet<UUID>();
        var changes = new HashMap<UUID,Work>();
        for (Message role : roles) {
            switch (role) {
                case Play play -> {
                    if (!clips.containsKey(play.hash())) {
                        ClientBridge.animationAssetState(play.hash(), false);
                        return;
                    }
                    Clip candidate = clip(play);
                    Live existing = layers.get(play.session());
                    changes.put(play.session(),work(candidate));
                    if (candidate == null || !acceptsScalarLayer(candidate, play.layer(), play.mirror())
                            || !world(play.actor(), level)
                            || !ids.add(play.session())) return;
                }
                case Pose pose -> {
                    if (!world(pose.actor(), level) || !ids.add(pose.session())) return;
                    validatePose(pose);
                    changes.put(pose.session(),streamWork(layers.get(pose.session()),pose.scalarPose()));
                }
                default -> throw new IllegalArgumentException("Scene role type");
            }
        }
        if(!fits(changes))return;
        for (Message role : roles) {
            if (role instanceof Play play) start(play, now);
            else pose((Pose) role, now);
        }
        if (LAB)
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_GROUP roles={} bound={}",
                            roles.size(),
                            ids.stream().filter(layers::containsKey).count());
    }

    private static void pose(Pose pose, long now) {
        validatePose(pose);
        if(!fits(Map.of(pose.session(),streamWork(layers.get(pose.session()),pose.scalarPose()))))return;
        Live live =
                bind(
                        pose.actor(),
                        pose.session(),
                        pose.source(),
                        pose.initial(),
                        pose.layer(),
                        pose.started(),
                        pose.sampled(),
                        now);
        if (live == null || live.clip != null) return;
        Timed prior = live.poses.peekLast();
        if (prior != null && prior.time > pose.sampled()) return;
        if (prior != null && prior.time == pose.sampled()) live.poses.removeLast();
        if (live.poses.size() == 8) live.poses.removeFirst();
        var snapshot=pose.scalarPose()==null?new ScalarPose(Map.of()):pose.scalarPose();
        live.avatarScalarStream |= pose.scalarPose()!=null;
        live.peakScalarTargets=Math.max(live.peakScalarTargets,snapshot.values().size()+snapshot.binary32().size());
        live.peakBinary32Targets=Math.max(live.peakBinary32Targets,snapshot.binary32().size());
        live.binary32Session|=snapshot.requiresBinary32Data();
        live.poses.addLast(new Timed(pose.sampled(),pose.values(),snapshot));
        invalidate(live);retainCompositionReservations();
        if (LAB && pose.layer().id().equals("qa_stream"))
            com.mojang.logging.LogUtils.getLogger()
                    .info("ANIMATION_STREAM_ARRIVAL age_ms={}", serverNow(now) - pose.sampled());
        if (LAB && pose.initial())
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_STREAM_BIND actor={} kind={} generation={} delivery={}"
                                    + " world={}",
                            pose.actor().id(),
                            pose.actor().kind(),
                            pose.actor().generation(),
                            pose.session(),
                            pose.actor().binding().world());
    }

    private static void validatePose(Pose pose) {
        if (pose.scalarPose() != null) {
            dev.expertbridge.api.AvatarRigSchema.validate(pose.scalarPose());
            if (pose.layer().blend() == Blend.ADDITIVE && pose.scalarPose().values().keySet().stream().anyMatch(dev.expertbridge.api.AvatarRigSchema::isDiscrete))
                throw new IllegalArgumentException("Discrete scalar channels require replacement layers");
            if (!ClientAvatars.acceptsRig(pose.actor().binding().entityUuid(), dev.expertbridge.api.AvatarRigSchema.rig()))
                throw new IllegalArgumentException("Scalar stream requires an active avatar profile binding");
            dev.expertbridge.api.AvatarRigSchema.rig().validate(pose.values());
            return;
        }
        Rig rig = rig(pose.actor().kind());
        if (rig == Animations.HUMANOID) rig = Animations.HUMANOID_HELD_ITEMS;
        if (rig != null) rig.validate(pose.values());
    }

    private static SampledChannels clipScalars(Clip clip,double phase,AnimationExpressions.Budget budget) {
        var values=AnimationMath.sampleChannels(clip,phase,budget);
        values.scalars().forEach(dev.expertbridge.api.AvatarRigSchema::validateValue);
        values.binary32().forEach((target,bits)->dev.expertbridge.api.AvatarRigSchema.validateBinary32(target,dev.expertbridge.api.AvatarRigSchema.unit(target)));
        return values;
    }
    private record Work(int base,int targets,boolean typed,boolean retained) {int cost(boolean typedMode){return base+(typedMode||retained?Animations.BINARY32_COMPOSITION_OPS*targets:0);}}
    private static Work work(Clip clip){return clip==null?new Work(0,0,false,false):new Work(clip.scalarOperations(),clip.scalarTracks().size()+(clip.scalarProgram()==null?0:clip.scalarProgram().outputs().size()),clip.requiresBinary32Data(),false);}
    private static Work work(Live live){Work w=live.clip==null?streamWork(live,null):work(live.clip);return new Work(w.base,w.targets,w.typed,live.reserveComposition);}
    private static Work streamWork(Live live,ScalarPose pose){
        int total=pose==null?0:pose.values().size()+pose.binary32().size(),typed=pose==null?0:pose.binary32().size();
        if(live!=null){total=Math.max(total,live.peakScalarTargets);typed=Math.max(typed,live.peakBinary32Targets);}
        return new Work(2*Animations.BINARY32_STREAM_ENDPOINT_OPS*typed,total,typed>0||live!=null&&live.binary32Session,live!=null&&live.reserveComposition);
    }
    private static boolean fits(Map<UUID,Work> changes){
        var all=new HashMap<UUID,Work>();layers.forEach((id,live)->all.put(id,work(live)));changes.forEach((id,candidate)->{Work prior=all.get(id);all.put(id,new Work(candidate.base,candidate.targets,candidate.typed,candidate.retained||prior!=null&&prior.retained));});
        boolean typed=all.values().stream().anyMatch(Work::typed);
        long total=0;for(Work work:all.values())total+=work.cost(typed);
        return total<=Animations.MAX_ACTIVE_SCALAR_OPS;
    }
    private static void retainCompositionReservations(){if(layers.values().stream().anyMatch(live->work(live).typed))layers.values().forEach(live->live.reserveComposition=true);}
    private static void invalidate(Live live){live.sampledGeneration=-1;composed.clear();}
    /** The same immutable layer result feeds root control, frame extraction and previews. */
    static AvatarScalarAdapter.Pose avatarPose(List<Sample> samples){return composed.computeIfAbsent(List.copyOf(samples),key->AvatarScalarAdapter.compose(key,scalarBudget));}
    static AvatarScalarAdapter.Pose controlAvatarPose(LivingEntity local){var attached=byEntity.get(local.getId());return avatarPose(attached==null?List.of():entitySamples(local,attached));}

    private static boolean acceptsScalarLayer(Clip clip, Layer layer, boolean mirror) {
        if (mirror && clip.requiresScalarCurves()) return false;
        return layer.blend() != Blend.ADDITIVE || (
                clip.scalarTracks().stream().noneMatch(t -> dev.expertbridge.api.AvatarRigSchema.isDiscrete(t.target()))
                && (clip.scalarProgram() == null || clip.scalarProgram().outputs().stream().noneMatch(o -> dev.expertbridge.api.AvatarRigSchema.isDiscrete(o.target()))));
    }

    private static Clip clip(Play play) {
        Asset asset = clips.get(play.hash());
        Rig target = rig(play.actor().kind());
        if (asset == null) return null;
        boolean profileBound = ClientAvatars.acceptsRig(play.actor().binding().entityUuid(), asset.clip.rig());
        if ((!asset.clip.scalarTracks().isEmpty() || asset.clip.scalarProgram() != null) && !profileBound)
            return null;
        if (target != null && !Animations.acceptsRig(target, asset.clip.rig()) && !profileBound)
            return null;
        return asset.clip;
    }

    private static void start(Play play, long now) {
        if (!clips.containsKey(play.hash())) {
            ClientBridge.animationAssetState(play.hash(), false);
            return;
        }
        Clip clip = clip(play);
        if (clip == null || !acceptsScalarLayer(clip, play.layer(), play.mirror())) return;
        Live existing = layers.get(play.session());
        if (!fits(Map.of(play.session(),work(clip)))) return;
        Live live =
                bind(
                        play.actor(),
                        play.session(),
                        play.source(),
                        play.initial(),
                        play.layer(),
                        play.started(),
                        play.sampled(),
                        now);
        if (live == null || !live.poses.isEmpty()) return;
        if (live.play == null || play.markerRevision() != live.play.markerRevision()) {
            live.markerCursor = live.play == null && play.position() == 0 ? -.001 : play.position();
        }
        live.clip = clip;
        live.play = play;
        invalidate(live);retainCompositionReservations();
        if (LAB && play.initial())
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_PLAY actor={} kind={} generation={} source={} delivery={}"
                                    + " position_ms={}",
                            play.actor().id(),
                            play.actor().kind(),
                            play.actor().generation(),
                            play.source(),
                            play.session(),
                            play.position());
        if (LAB && !play.initial())
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_CONTROL source={} position_ms={} paused={} speed={}",
                            play.source(),
                            play.position(),
                            play.paused(),
                            play.speed());
    }

    private static double sampledTick(long time) {
        return ticks.sample(time);
    }

    private static Live bind(
            Actor actor,
            UUID id,
            UUID source,
            boolean initial,
            Layer layer,
            long started,
            long sampled,
            long now) {
        if (level == null || !world(actor, level)) return null;
        // Server and client have independent monotonic clocks. Keep the smallest measured transit
        // offset,
        // then sample the stream behind that clock so jitter does not change the timing between
        // samples.
        long observed;
        try {
            observed = Math.subtractExact(now, sampled);
        } catch (ArithmeticException invalid) {
            return null;
        }
        if (offset == Long.MAX_VALUE || observed < offset) offset = observed;
        Live existing = layers.get(id);
        if (existing != null) return sameDelivery(existing,actor,layer,source) ? existing : null;
        if (!initial || layers.size() >= MAX_SESSIONS) return null;
        var binding = actor.binding();
        var entityLayers =
                switch (actor.kind()) {
                    case MODEL ->
                            byModel.computeIfAbsent(binding.entityUuid(), key -> new ArrayList<>());
                    case PREVIEW ->
                            previews.computeIfAbsent(
                                    new PreviewKey(binding.entityUuid(), binding.previewNode()),
                                    key -> new ArrayList<>());
                    default ->
                            byEntity.computeIfAbsent(binding.entityId(), key -> new ArrayList<>());
                };
        if (entityLayers.size() >= 16) return null;
        var live = new Live(id, source, actor, layer, started, now);
        live.resolve(now);
        layers.put(id, live);
        entityLayers.add(live);
        if (LAB && layer.id().equals("proxy_probe"))
            com.mojang.logging.LogUtils.getLogger()
                    .info("ANIMATION_PROXY_FIXTURE epoch={} kind={}", epoch, actor.kind());
        return live;
    }

    private static boolean sameDelivery(Live live,Actor actor,Layer layer,UUID source){
        return !live.stopped&&live.actor.equals(actor)&&live.layer.equals(layer)&&live.source.equals(source);
    }

    private static void accept(Chunk chunk, long now) {
        if (chunk.index() == 0)
            transfer = new Transfer(chunk.hash(), new byte[chunk.size()], 0, now);
        if (transfer == null
                || !transfer.hash.equals(chunk.hash())
                || transfer.data.length != chunk.size()
                || transfer.next != chunk.index()) {
            transfer = null;
            return;
        }
        byte[] part = chunk.data();
        System.arraycopy(
                part, 0, transfer.data, chunk.index() * AnimationWire.CHUNK_BYTES, part.length);
        if (chunk.index() + 1 < AnimationWire.count(chunk.size())) {
            transfer = new Transfer(transfer.hash, transfer.data, transfer.next + 1, now);
            return;
        }
        byte[] data = transfer.data;
        transfer = null;
        if (!AnimationWire.hash(data).equals(chunk.hash())) return;
        if (clips.containsKey(chunk.hash())) {
            ClientBridge.animationAssetState(chunk.hash(), true);
            return;
        }
        var clip = AnimationWire.decodeClip(data);
        if (!clip.scalarTracks().isEmpty() || clip.scalarProgram() != null) dev.expertbridge.api.AvatarRigSchema.validate(clip);
        long decoded=clip.estimatedDecodedBytes();
        while (clips.size() >= Animations.MAX_CLIPS || bytes + data.length > CACHE_BYTES || decodedBytes+decoded>Animations.MAX_CACHED_DECODED_BYTES) {
            boolean removed=false;var it=clips.values().iterator();
            while(it.hasNext()){Asset candidate=it.next();if(layers.values().stream().anyMatch(live->live.clip==candidate.clip))continue;
                bytes-=candidate.size;decodedBytes-=candidate.clip.estimatedDecodedBytes();it.remove();removed=true;break;}
            if(!removed)throw new IllegalArgumentException("All decoded animation assets are pinned by active playback");
        }
        clips.put(chunk.hash(), new Asset(clip, data.length));
        bytes += data.length;decodedBytes+=decoded;
        ClientBridge.animationAssetState(chunk.hash(), true);
    }

    public static void extract(LivingEntity entity, LivingEntityRenderState state) {
        renderState.remove(state);
        if (state instanceof PreviewAvatarState || byEntity.isEmpty() || level != entity.level())
            return;
        var attached = byEntity.get(entity.getId());
        if (attached == null) return;
        String fallback = stance(entity);
        if (LAB
                && !lastLabStance.equals(fallback)
                && attached.stream().anyMatch(live -> live.layer.id().equals("qa_low"))) {
            lastLabStance = fallback;
            com.mojang.logging.LogUtils.getLogger()
                    .info("ANIMATION_STANCE policy={}", fallback.isEmpty() ? "active" : fallback);
        }
        // Native swim/crawl must not erase an explicitly owned imported foreground pose.
        // Other vanilla stance policies and the native appearance lane remain unchanged.
        boolean importedSwimming = (fallback.equals("swim") || fallback.equals("crawl"))
                && !entity.isPassenger()
                && state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState avatar
                && !avatar.isInvisible
                && ClientAvatars.foreground(entity) != null;
        if (!fallback.isEmpty() && !importedSwimming) return;
        long labStarted = LAB ? System.nanoTime() : 0;
        var samples = entitySamples(entity, attached);
        if (samples.isEmpty()) return;
        renderState.put(state, samples);
        if (LAB) {
            samplingNanos += System.nanoTime() - labStarted;
            sampledTargets++;
        }
    }

    public record MediaSample(double ticks,boolean paused,double distanceSquared,double elapsedTicks){public MediaSample(double ticks,boolean paused,double distanceSquared){this(ticks,paused,distanceSquared,ticks);}}
    /** Timeline view only: does not resample geometry, advance clocks or consume another scalar budget. */
    public static MediaSample mediaSample(UUID actor,dev.expertbridge.api.ActorControl.Reference reference){
        var mc=Minecraft.getInstance();if(mc.player==null||level!=mc.level)return null;long time=now();
        for(Live live:layers.values()){
            if(live.clip==null||live.play==null||live.stopped||live.actor.kind()!=Kind.PLAYER||!live.actor.id().equals(reference.target())||live.actor.generation()!=reference.generation()||!live.source.equals(reference.animationSession())||!live.actor.binding().entityUuid().equals(actor))continue;
            live.resolve(time);if(live.entity==null||live.stale(time))return null;
            double elapsed=live.elapsed(serverNow(time));double phase=AnimationMath.phase(live.clip,live.play.loop(),live.play.repetitions(),elapsed);
            return new MediaSample(phase/50.0,live.play.paused(),live.entity.distanceToSqr(mc.player),elapsed/50.0);
        }return null;
    }

    /** Reuses the same Live.sample/animation clock, and only resolves the viewer's own entity. */
    static Sample controlSample(net.minecraft.client.player.LocalPlayer local,UUID actor,dev.expertbridge.api.ActorControl.Reference reference) {
        if(local!=Minecraft.getInstance().player||level!=local.level())return null;
        var attached=byEntity.get(local.getId());if(attached==null)return null;
        long time=now();
        for(Live live:attached) {
            live.resolve(time);
            if(live.entity==local&&!live.stopped&&live.actor.kind()==Kind.PLAYER&&live.actor.id().equals(reference.target())&&live.actor.generation()==reference.generation()&&live.source.equals(reference.animationSession())&&live.actor.binding().entityUuid().equals(actor)&&!live.stale(time))return live.sample(time);
        }
        return null;
    }

    /** Initial-only foreground gate. Exact raw source identity, finite authored/composed sample,
     * and the immutable sample list later consumed by the first complete avatar evaluation.
     * No foreground/profile selection call here: raw installed binding already admits the rig. */
    static boolean initialPosePresent(AvatarScalarAdapter.Pose pose){return !pose.channels().isEmpty()||!pose.bones().isEmpty();}
    static boolean initialAvatarSourceCurrent(UUID actor,dev.expertbridge.api.ActorControl.Reference reference){
        if(level==null||level!=Minecraft.getInstance().level)return false;long time=now();
        for(Live live:layers.values())if(live.actor.kind()==Kind.PLAYER&&live.actor.id().equals(reference.target())&&live.actor.generation()==reference.generation()&&live.source.equals(reference.animationSession())&&live.actor.binding().entityUuid().equals(actor)&&initialSourceKind(live)&&!live.stopped){live.resolve(time);return live.entity instanceof LivingEntity&&!live.entity.isRemoved()&&live.entity.level()==level&&level.getEntity(live.entity.getId())==live.entity&&AnimationActorIdentity.matches(live.entity,live.actor)&&!live.stale(time);}
        return false;
    }
    static List<Sample> initialAvatarSamples(UUID actor,dev.expertbridge.api.ActorControl.Reference reference,dev.expertbridge.api.Avatars.Placement placement){
        if(placement==null||level==null||level!=Minecraft.getInstance().level)return null;
        long time=now();
        for(Live live:layers.values()){
            if(live.actor.kind()!=Kind.PLAYER||!live.actor.id().equals(reference.target())||live.actor.generation()!=reference.generation()||!live.source.equals(reference.animationSession())||!live.actor.binding().entityUuid().equals(actor)||!initialSourceKind(live)||live.stopped)continue;
            live.resolve(time);if(!(live.entity instanceof LivingEntity entity)||entity.isRemoved()||entity.level()!=level||level.getEntity(entity.getId())!=entity||!AnimationActorIdentity.matches(entity,live.actor)||live.stale(time)||!placement.dimension().equals(level.dimension().identifier().toString()))return null;
            try{
                Sample exact=live.sample(time);if(exact==null||!Float.isFinite(exact.weight())||exact.weight()<=0||exact.scalars().isEmpty()&&exact.binary32().isEmpty())return null;
                var authored=avatarPose(List.of(exact));if(!initialPosePresent(authored))return null;ClientAvatarRoot.resolve(authored.channels(),authored.bones(),placement,live.entity.getX(),live.entity.getY(),live.entity.getZ());
                var attached=byEntity.get(live.entity.getId());if(attached==null)return null;
                List<Sample> snapshot=List.copyOf(entitySamples(entity,attached));if(snapshot.stream().noneMatch(s->s==exact))return null;
                var composedPose=avatarPose(snapshot);ClientAvatarRoot.resolve(composedPose.channels(),composedPose.bones(),placement,live.entity.getX(),live.entity.getY(),live.entity.getZ());
                return snapshot;
            }catch(IllegalArgumentException invalid){return null;}
        }
        return null;
    }

    private static boolean initialSourceKind(Live live){
        if(live.clip!=null)return live.play!=null&&live.clip.rig().id().equals(dev.expertbridge.api.AvatarRigSchema.ID)&&live.clip.rig().version()==1;
        return live.avatarScalarStream&&!live.poses.isEmpty();
    }

    static List<Sample> firstPersonSamples(LivingEntity entity) {
        if (entity != Minecraft.getInstance().player
                || level != entity.level()
                || !stance(entity).isEmpty()) return List.of();
        var attached = byEntity.get(entity.getId());
        return attached == null ? List.of() : entitySamples(entity, attached);
    }

    private static String stance(LivingEntity entity) {
        return !entity.isAlive()
                ? "death"
                : entity.isSleeping()
                        ? "sleep"
                        : entity.isFallFlying()
                                        || entity.hasPose(
                                                net.minecraft.world.entity.Pose.FALL_FLYING)
                                ? "flight"
                                : entity.isVisuallySwimming()
                                        ? (entity.isInWater() ? "swim" : "crawl")
                                        : entity.isPassenger() ? "ride" : "";
    }

    private static List<Sample> entitySamples(LivingEntity entity, List<Live> attached) {
        var samples = new ArrayList<Sample>();
        long now = now();
        for (Live live : attached) {
            if (live.entity != entity) continue;
            Sample sample = live.sample(now);
            if (sample != null) samples.add(sample);
        }
        samples.sort(
                Comparator.comparingInt((Sample s) -> s.layer.priority())
                        .thenComparing(Sample::session));
        return samples;
    }

    public static List<Sample> model(UUID id, long generation) {
        var attached = byModel.get(id);
        if (attached == null) return List.of();
        long labStarted = LAB ? System.nanoTime() : 0;
        var samples = new ArrayList<Sample>();
        long now = now();
        for (Live live : attached) {
            if (live.actor.binding().modelGeneration() != generation) continue;
            Sample sample = live.sample(now);
            if (sample != null) samples.add(sample);
        }
        samples.sort(
                Comparator.comparingInt((Sample s) -> s.layer.priority())
                        .thenComparing(Sample::session));
        if (LAB && !samples.isEmpty()) {
            samplingNanos += System.nanoTime() - labStarted;
            sampledModels++;
        }
        return samples;
    }

    static void previewState(LivingEntityRenderState state, UUID window, String node) {
        renderState.remove(state);
        if (!(state instanceof PreviewAvatarState)) return;
        var attached = previews.get(new PreviewKey(window, node));
        if (attached == null) return;
        var samples = new ArrayList<Sample>();
        long now = now();
        for (Live live : attached) {
            live.previewSeen = true;
            Sample sample = live.sample(now);
            if (sample != null) samples.add(sample);
        }
        samples.sort(
                Comparator.comparingInt((Sample s) -> s.layer.priority())
                        .thenComparing(Sample::session));
        if (!samples.isEmpty()) renderState.put(state, samples);
    }

    static void closePreview(UUID window) {
        previews.entrySet()
                .removeIf(
                        entry -> {
                            if (!entry.getKey().window.equals(window)) return false;
                            entry.getValue().forEach(live -> layers.remove(live.id));
                            return true;
                        });
        renderState.keySet().removeIf(PreviewAvatarState.class::isInstance);
        if (LAB) {
            if (++previewCloses % 20 == 0) {
                long live =
                        layers.values().stream()
                                .filter(layer -> layer.actor.kind() == Kind.PREVIEW)
                                .count();
                com.mojang.logging.LogUtils.getLogger()
                        .info(
                                "ANIMATION_PREVIEW_CLOSE total={} windows={} layers={}"
                                        + " retained_asset_bytes={}",
                                previewCloses,
                                previews.size(),
                                live,
                                bytes);
            }
        }
    }

    public static List<Sample> samples(LivingEntityRenderState state) {
        return renderState.getOrDefault(state, List.of());
    }

    private static boolean world(Actor actor, ClientLevel level) {
        return actor.binding().world().equals(level.dimension().identifier().toString());
    }

    private static Rig rig(Kind kind) {
        return switch (kind) {
            case PLAYER, NPC, PACKET_NPC, ZOMBIE, PREVIEW -> Animations.HUMANOID;
            case WOLF -> Animations.WOLF;
            case MODEL -> null;
        };
    }

    private static boolean matches(Entity entity, Kind kind) {
        EntityType<?> type = entity.getType();
        return switch (kind) {
            case PLAYER -> type == EntityType.PLAYER;
            case NPC, PACKET_NPC -> type == EntityType.PLAYER || type == EntityType.MANNEQUIN;
            case ZOMBIE -> type == EntityType.ZOMBIE;
            case WOLF -> type == EntityType.WOLF;
            case MODEL, PREVIEW -> false;
        };
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private static long serverNow(long now) {
        return offset == Long.MAX_VALUE ? now : now - offset;
    }
 /** Strict read-only source proof for an already resolved PLAYER. Never resolves missing entities. */
 static boolean relativeSourceResolved(UUID actor,dev.expertbridge.api.ActorControl.Reference ref){
  if(ref==null||level==null||level!=Minecraft.getInstance().level)return false;
  for(Live live:layers.values())if(live.actor.kind()==Kind.PLAYER&&live.actor.id().equals(ref.target())&&live.actor.generation()==ref.generation()&&live.source.equals(ref.animationSession())&&live.actor.binding().entityUuid().equals(actor)&&live.clip!=null&&live.play!=null&&!live.stopped){
   var e=live.entity;return e instanceof LivingEntity&&!e.isRemoved()&&e.level()==level&&level.getEntity(live.actor.binding().entityId())==e&&AnimationActorIdentity.matches(e,live.actor)&&world(live.actor,level)&&!live.stale(now());
  }
  return false;
 }
}
