package dev.expertbridge.client;

import static dev.expertbridge.client.VisualTransforms.animate;
import static dev.expertbridge.client.VisualTransforms.compose;
import static dev.expertbridge.client.VisualTransforms.offset;

import com.mojang.math.Transformation;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals.*;
import dev.expertbridge.client.VisualFrameKeys.Track;
import dev.expertbridge.core.*;
import dev.expertbridge.mixin.DisplayAccess;
import dev.expertbridge.mixin.ItemDisplayAccess;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.Display.ItemDisplay;
import net.minecraft.world.item.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/** Loader-independent client-only display backend. Server entities and gameplay are untouched. */
public final class ClientVisuals {
    private ClientVisuals() {}

    private static final VisualReplica replica = new VisualReplica();
    static {
        replica.meshCache(hash -> MeshCacheClient.get(ClientBridge.cacheScope(), hash),
                mesh -> MeshCacheClient.put(ClientBridge.cacheScope(), mesh));
        replica.preparedCatalog(ClientResourceBundle::residentDefinition);
    }
    public static void cacheInventory(String scope, java.util.function.Consumer<List<String>> callback) {
        MeshCacheClient.inventory(scope, callback);
    }
    private static final Map<String, NativeWorldPackets.WorldItem> displays = new HashMap<>();
    private record ModelKey(dev.expertbridge.api.ActionId action, Identifier item) {}
    private record RenderedPose(Vec3 origin, VisualPose pose) {}
    private static final Map<String, RenderedPose> renderedPoses = new HashMap<>();
    private static final java.util.LinkedHashMap<String, ModelKey> modelKeys = new java.util.LinkedHashMap<>();
    private static final Set<dev.expertbridge.api.ActionId> meshIds = new HashSet<>();
    private static final Set<ActionId> referencedAssets = new HashSet<>();
    private record ModelReferences(Asset source, List<ActionId> ids) {}
    private static final Map<ActionId, ModelReferences> modelReferences = new HashMap<>();
    private static final Set<dev.expertbridge.api.ActionId> preparingMeshIds = new HashSet<>();
    private static long lastPreparationCheck;
    private static boolean preparationDirty = true;
    private static net.minecraft.client.player.LocalPlayer identityPlayer;
    private static int identityTick;
    private static UUID offlineIdentity, playerInfoIdentity;
    private static boolean renderedVisualFrame;
    private static final VisualFrameKeys frameKeys = new VisualFrameKeys();
    private static final Map<Track, Long> animationStarts = new HashMap<>();
    private static final Set<Track> serverTimed = new HashSet<>();
    private record Blend(Transform from, Transform to, long start, int duration) {}
    private static final Map<UUID, Blend> motionBlends = new HashMap<>();
    private static final Map<Track, Blend> nodeBlends = new HashMap<>();
    private static final Map<Track, Blend> clipBlends = new HashMap<>();
    private static long clockOffset = Long.MAX_VALUE;
    private static final Map<dev.expertbridge.api.ActionId, Long> prepared = new HashMap<>();
    private static final Map<dev.expertbridge.api.ActionId, Boolean> preparedState = new HashMap<>();
    private static final Set<String> used = new HashSet<>();
    private static final VisualRibbons ribbons =
            new VisualRibbons(
                    replica,
                    ClientVisuals::findEntity,
                    attachment -> attachment(attachment, 0),
                    ClientVisuals::show);
    private static final Map<UUID, HeldMask> renderedMasks = new HashMap<>();
    private static final Set<UUID> renderedMobBodies = new HashSet<>();
    private static final Identifier MISSING_ITEM_MODEL = Identifier.fromNamespaceAndPath("expertbridge", "missing/model");
    private static long suppressedMobBodies;
    private static final Map<Integer, ClientSkinOverlayLayer.Paint> skinOverlays = new HashMap<>();
    private static ClientLevel level;
    private static int nextId = -1_000_000;
    private static long hiddenFirst, hiddenWorld;
    private static long qualityCulled;

    public static void suppressionObserved(boolean first) {
        if (first) hiddenFirst++;
        else hiddenWorld++;
    }

    public static boolean hasRenderedMobBodies() {
        return !renderedMobBodies.isEmpty();
    }

    public static boolean replacesMobBody(UUID entity) {
        return renderedMobBodies.contains(entity);
    }

    public static boolean suppressMobBody(UUID entity) {
        if (!replacesMobBody(entity)) return false;
        suppressedMobBodies++;
        return true;
    }

    public static boolean suppressLocalSpiritAvatar(Entity entity) {
        if (replica.instances().isEmpty()) return false;
        var mc = Minecraft.getInstance();
        if (entity != mc.player || mc.options.getCameraType().isFirstPerson()) return false;
        for (var instance : replica.instances().values())
            if (instance.attachment().target() == Target.ENTITY
                    && entity.getUUID().equals(instance.attachment().entity())
                    && !instance.nodes().isEmpty()
                    && instance.nodes().stream().noneMatch(Node::visible)
                    && replica.presentation(instance.id()) != null) return true;
        return false;
    }

    private static final long LEASE_RESYNC_RETRY_MILLIS = 5000;
    private static long previousFrame, lastResync, lastLeaseResync, activeEpoch;
    private static long frames, cpuNanos;
    private static float partial;
    private static final long[] cpuSamples = new long[2048], frameSamples = new long[2048];
    private static int sampleIndex, sampleCount;

    public static void reset(long epoch) {
        activeEpoch = epoch;
        MeshCacheClient.resetSession();
        // Preserve dynamic meshes as well as pinned catalogs before releasing the frame.
        NativeVisualMesh.clear();
        removeAll();
        replica.reset(epoch);
        ClientMobTypes.clear();
        ClientResourceBundle.clear();
        ClientAudioBank.clear();
        animationStarts.clear();
        serverTimed.clear();
        motionBlends.clear();
        nodeBlends.clear();
        clipBlends.clear();
        prepared.clear();
        preparedState.clear();
        clockOffset = Long.MAX_VALUE;
        ClientVisualCues.clear();
        lastResync = 0;
        lastLeaseResync = 0;
        modelKeys.clear();
        modelReferences.clear();
        meshIds.clear();
        preparingMeshIds.clear();
        lastPreparationCheck = 0;
        preparationDirty = true;
    }

    private static void removeAll() {
        clearVisualFrame();
        NativeVisualMesh.retain(Set.of());
        prepared.clear();
        preparedState.clear();
        preparingMeshIds.clear();
        lastPreparationCheck = 0;
        preparationDirty = true;
    }

    private static void clearVisualFrame() {
        FirstPersonArmMeshes.reset();
        for (var display : displays.values()) if (!display.isRemoved()) display.discard();
        displays.clear();
        renderedPoses.clear();
        NativePoseHistory.clear();
        VisualHeldPose.clear();
        renderedMasks.clear();
        renderedMobBodies.clear();
        skinOverlays.clear();
        frameKeys.clear();
        referencedAssets.clear();
        skeletalLayers.clear();
        ribbons.clear();
        NativeBones.begin();
        identityPlayer = null;
        offlineIdentity = playerInfoIdentity = null;
        renderedVisualFrame = false;
        previousFrame = 0;
    }

    public static boolean receive(byte[] bytes) {
        VisualWire.Frame frame;
        try {
            frame = VisualWire.decode(bytes);
        } catch (IllegalArgumentException e) {
            return false;
        }
        long now = System.nanoTime() / 1_000_000;
        if (frame.epoch() != activeEpoch || frame.sequence() <= replica.sequence()) return true;
        expireInstances(now);
        if (frame.operation() instanceof VisualWire.TransformUpdate delta) {
            var prior = replica.instances().get(delta.instance());
            if (prior != null && prior.generation() == delta.generation())
                frame = new VisualWire.Frame(frame.epoch(), frame.sequence(), frame.sentMillis(),
                        new VisualWire.Put(new Instance(prior.id(), prior.generation(), prior.asset(),
                                prior.attachment(), delta.transform(), prior.nodes())));
        }
        Instance oldInstance = frame.operation() instanceof VisualWire.Put put
                ? replica.instances().get(put.instance().id()) : null;
        var animationOperation = replica.resolveTimedTrack(frame.operation());
        Animation incomingAnimation = animationOperation instanceof VisualWire.Animate a ? a.animation()
                : animationOperation instanceof VisualWire.TimedAnimate a ? a.animation() : null;
        Track animationKey = incomingAnimation == null ? null
                : new Track(incomingAnimation.instance(), incomingAnimation.node());
        Animation oldAnimation = incomingAnimation == null ? null
                : replica.animation(incomingAnimation.instance(), incomingAnimation.node());
        Transform oldPose = oldAnimation == null ? null : animationPose(oldAnimation, animationKey, now);
        if (frame.operation() instanceof VisualWire.Clear) {
            modelReferences.clear();
            removeAll();
            lastLeaseResync = 0;
            animationStarts.clear();
            serverTimed.clear();
            motionBlends.clear();
            nodeBlends.clear();
            clipBlends.clear();
            prepared.clear();
            preparedState.clear();
        }
        boolean accepted = replica.accept(frame, now);
        if (accepted) {
            var op = frame.operation();
            if (op instanceof VisualWire.Clear) ClientMobTypes.clear();
            else if (op instanceof VisualWire.Put put && replica.instances().get(put.instance().id()) == put.instance())
                ClientMobTypes.put(put.instance());
            else if (op instanceof VisualWire.Remove remove && !replica.instances().containsKey(remove.instance()))
                ClientMobTypes.remove(remove.instance());
            if (op instanceof VisualWire.Prepare || op instanceof VisualWire.Unprepare
                    || op instanceof VisualWire.Define || op instanceof VisualWire.ForgetAsset
                    || op instanceof VisualWire.MeshReference || op instanceof VisualWire.MeshChunk
                    || op instanceof VisualWire.ForgetMesh || op instanceof VisualWire.Clear)
                preparationDirty = true;
            // Bundle rejection has its own acknowledgement and retry policy. This frame
            // still belongs to the accepted scene sequence.
            ClientResourceBundle.accept(frame.operation(), activeEpoch, ClientBridge.cacheScope());
            clockOffset = Math.min(clockOffset, now - frame.sentMillis());
            if (frame.operation() instanceof VisualWire.Lease lease
                    && (lastLeaseResync == 0 || now - lastLeaseResync >= LEASE_RESYNC_RETRY_MILLIS)
                    && now - frame.sentMillis() - clockOffset < lease.timeoutMillis()
                    && replica.hasLocallyExpiredLease(lease)
                    && ClientBridge.resyncVisuals(false)) {
                // Only an authoritative snapshot may restore a locally expired generation.
                lastLeaseResync = now;
            }
            if (frame.operation() instanceof VisualWire.Unprepare release
                    && prepared.remove(release.asset(), release.request())) preparedState.remove(release.asset());
            if (frame.operation() instanceof VisualWire.ForgetAsset release) {
                modelReferences.remove(release.asset());
                prepared.remove(release.asset());
                preparedState.remove(release.asset());
            }
            if (frame.operation() instanceof VisualWire.ForgetMesh release)
                NativeVisualMesh.forgetReplicaMesh(release.mesh());
            if (frame.operation() instanceof VisualWire.Put put) {
                var next = put.instance();
                var current = replica.instances().get(next.id());
                boolean worldRebase = oldInstance != null && oldInstance.attachment().target() == Target.WORLD
                        && next.attachment().target() == Target.WORLD
                        && oldInstance.attachment().dimension().equals(next.attachment().dimension());
                boolean sameAttachment = oldInstance != null && oldInstance.attachment().sameSource(next.attachment());
                if (current == next && oldInstance != null
                        && (oldInstance.generation() != next.generation()
                            || !sameAttachment
                            || !oldInstance.asset().equals(next.asset()))) {
                    motionBlends.remove(next.id());
                    nodeBlends.keySet().removeIf(key -> key.instance().equals(next.id()));
                }
                if (current == next && oldInstance != null && oldInstance.generation() == next.generation()
                        && oldInstance.asset().equals(next.asset())
                        && sameAttachment) {
                    for (var node : next.nodes()) {
                        var old = oldInstance.nodes().stream().filter(n -> n.key().equals(node.key())).findFirst().orElse(null);
                        if (old == null || old.transform().equals(node.transform())) continue;
                        var key = new Track(next.id(), node.key());
                        var from = nodePoseTransform(key, old.transform(), now);
                        nodeBlends.put(key, new Blend(from, node.transform(), now, 100));
                    }
                }
                if (current == next && oldInstance != null && oldInstance.generation() == next.generation()
                        && oldInstance.asset().equals(next.asset())
                        && sameAttachment
                        && (!oldInstance.transform().equals(next.transform()) || !oldInstance.attachment().equals(next.attachment()))) {
                    Transform from = motionPose(oldInstance, now);
                    var a = from.position();
                    if (worldRebase) {
                        Vec oldOrigin = oldInstance.attachment().offset(), newOrigin = next.attachment().offset();
                        double x = a.x() + oldOrigin.x() - newOrigin.x();
                        double y = a.y() + oldOrigin.y() - newOrigin.y();
                        double z = a.z() + oldOrigin.z() - newOrigin.z();
                        if (Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))) <= 16) {
                            a = new Vec(x, y, z);
                            from = new Transform(a, from.rotation(), from.scale());
                        } else {
                            a = next.transform().position();
                            from = next.transform();
                        }
                    }
                    var b = next.transform().position();
                    double d = Math.sqrt(Math.pow(a.x()-b.x(),2)+Math.pow(a.y()-b.y(),2)+Math.pow(a.z()-b.z(),2));
                    if (d <= 6) motionBlends.put(next.id(), new Blend(from, next.transform(), now, 100));
                    else motionBlends.remove(next.id());
                }
            }
            if (incomingAnimation != null) {
                var instance = replica.instances().get(incomingAnimation.instance());
                // A visible mob node without a clip was already drawn at its authored pose.
                // A newly presented mob starts at the clip's current server phase.
                if (oldPose == null && instance != null && instance.attachment().bone() == Bone.MOB_BODY
                        && renderedMobBodies.contains(instance.attachment().entity())
                        && frameKeys.hasPose(instance, incomingAnimation.node()))
                    oldPose = Transform.IDENTITY;
                if (oldPose != null)
                    clipBlends.put(animationKey, new Blend(oldPose, Transform.IDENTITY, now, 150));
                else clipBlends.remove(animationKey);
            }
            if (frame.operation() instanceof VisualWire.Animate) {
                animationStarts.put(animationKey, now);
                serverTimed.remove(animationKey);
            } else if (animationOperation instanceof VisualWire.TimedAnimate a) {
                animationStarts.put(animationKey, a.startedMillis());
                serverTimed.add(animationKey);
            } else if (frame.operation() instanceof VisualWire.CueEvent event) {
                ClientVisualCues.receive(Minecraft.getInstance().level, event.cue(), now);
            } else if (frame.operation() instanceof VisualWire.CueBatch batch) {
                var current = Minecraft.getInstance().level;
                for (var cue : batch.cues()) ClientVisualCues.receive(current, cue, now);
            }
        }
        if (!accepted) ClientMobTypes.clear();
        return accepted;
    }

    public static void teleportEntity(int id) {
        var current = Minecraft.getInstance().level;
        if (current == null) return;
        var entity = current.getEntity(id);
        if (entity == null) return;
        for (var instance : replica.instances().values())
            if (owned(instance, entity.getUUID())) {
                String prefix = instance.id() + "/";
                ribbons.removePrefix(prefix);
            }
    }

    public static boolean resyncDue() {
        long now = System.nanoTime() / 1_000_000;
        if (now - lastResync < 1000) return false;
        lastResync = now;
        return true;
    }

    private static void expireInstances(long now) {
        for (UUID id : replica.expire(now)) {
            ClientMobTypes.remove(id);
            String prefix = id + "/";
            frameKeys.remove(id);
            animationStarts.keySet().removeIf(key -> key.instance().equals(id));
            serverTimed.removeIf(key -> key.instance().equals(id));
            clipBlends.keySet().removeIf(key -> key.instance().equals(id));
            motionBlends.remove(id);
            nodeBlends.keySet().removeIf(key -> key.instance().equals(id));
            ribbons.removePrefix(prefix);
        }
    }

    public static Map<String, Long> diagnostics() {
        var d = new LinkedHashMap<String, Long>();
        d.put("frames", frames);
        d.put("cpuNanos", cpuNanos);
        d.put("displays", (long) displays.size());
        d.put("instances", (long) replica.instances().size());
        d.put("mobBodies", (long) renderedMobBodies.size());
        d.put("suppressedMobBodies", suppressedMobBodies);
        d.put("mobTracks", replica.instances().values().stream()
                .filter(instance -> instance.attachment().bone() == Bone.MOB_BODY)
                .mapToLong(instance -> replica.animations(instance.id()).size()).sum());
        d.put("masks", (long) renderedMasks.size());
        d.put("hiddenFirst", hiddenFirst);
        d.put("hiddenWorld", hiddenWorld);
        d.put("vfxQualityCulled", qualityCulled);
        d.put("vfxQuality", (long) ArcaneVfxSettings.profile().ordinal());
        d.put("cues", ClientVisualCues.received);
        d.put("cueSounds", ClientVisualCues.sounds);
        d.put("cueParticleSteps", ClientVisualCues.particleSteps);
        d.put("cpuP95Ns", percentile(cpuSamples, .95));
        d.put("cpuP99Ns", percentile(cpuSamples, .99));
        d.put("frameP95Ns", percentile(frameSamples, .95));
        d.put("frameP99Ns", percentile(frameSamples, .99));
        d.putAll(NativeVisualMesh.diagnostics());
        d.put("historyActors",(long)NativePoseHistory.actors());
        d.put("historyRendered",NativePoseHistory.rendered());
        d.put("firstPersonArmMeshes", FirstPersonArmMeshes.submissions());
        d.put("firstPersonLeftArmMeshes", FirstPersonArmMeshes.submissions(HumanoidArm.LEFT));
        d.put("firstPersonRightArmMeshes", FirstPersonArmMeshes.submissions(HumanoidArm.RIGHT));
        d.put("meshReanchored",displays.values().stream().filter(display->display instanceof NativeVisualMesh.MeshDisplay mesh && mesh.reanchored).count());
        d.putAll(VisualHeldPose.diagnostics());
        return Map.copyOf(d);
    }

    private static long percentile(long[] samples, double quantile) {
        if (sampleCount == 0) return 0;
        var sorted = Arrays.copyOf(samples, sampleCount);
        Arrays.sort(sorted);
        return sorted[Math.min(sampleCount - 1, (int) Math.ceil(sampleCount * quantile) - 1)];
    }

    public static Map<String, List<Double>> poseSnapshots() {
        var result = new LinkedHashMap<String, List<Double>>();
        frameKeys.forEachPose((track, pose) ->
                result.put(track.instance() + "/" + track.part(),
                        List.of(pose.position().x, pose.position().y, pose.position().z,
                                (double) pose.rotation().x, (double) pose.rotation().y,
                                (double) pose.rotation().z, (double) pose.rotation().w)));
        return Map.copyOf(result);
    }

    public static void frame(float alpha) {
        ClientLookNames.beginFrame();
        long started = System.nanoTime();
        var mc = Minecraft.getInstance();
        if (mc.level != level) {
            removeAll();
            level = mc.level;
        }
        if (level == null || mc.player == null || !ClientBridge.active()) {
            if (renderedVisualFrame || !prepared.isEmpty() || !preparingMeshIds.isEmpty()) removeAll();
            return;
        }
        // Catalog warming and audio/visual cues can outlive the last presented instance.
        NativeVisualMesh.publishPreparedMeshes();
        NativeVisualMesh.warmCatalogs();
        long now = started / 1_000_000;
        expireInstances(now);
        if (replica.lastReceived() == 0 || now - replica.lastReceived() > 5000) {
            if (renderedVisualFrame || !prepared.isEmpty() || !preparingMeshIds.isEmpty()) removeAll();
            return;
        }
        ClientVisualCues.tick(level, now);
        ClientAudioBank.tick(activeEpoch);
        if (replica.instances().isEmpty() && replica.preparations().isEmpty()) {
            if (renderedVisualFrame || !prepared.isEmpty() || !preparingMeshIds.isEmpty()) removeAll();
            return;
        }
        if (replica.instances().isEmpty()) {
            if (!renderedVisualFrame && (!preparationDirty || now - lastPreparationCheck < 50)) return;
            if (renderedVisualFrame) clearVisualFrame();
            meshIds.clear();
            prepareAssets(now);
            NativeVisualMesh.retain(meshIds);
            return;
        }
        renderedVisualFrame = true;
        partial = alpha;
        long frameNanos = previousFrame == 0 ? 0 : started - previousFrame;
        double dt = previousFrame == 0 ? .016 : Math.clamp((started - previousFrame) / 1e9, 0, .1);
        previousFrame = started;

        frameKeys.beginFrame(replica.instances().keySet());
        skeletalLayers.clear();
        FirstPersonArmMeshes.beginFrame();
        renderedMasks.clear();
        renderedMobBodies.clear();
        skinOverlays.clear();
        used.clear();
        ribbons.beginFrame();
        NativeBones.begin();
        meshIds.clear();
        referencedAssets.clear();
        for (var instance : replica.instances().values()) {
            if (!referencedAssets.add(instance.asset())) continue;
            var asset = replica.assets().get(instance.asset());
            if (asset == null) continue;
            var refs = modelReferences.get(instance.asset());
            if (refs == null || refs.source() != asset) {
                var ids = new LinkedHashSet<ActionId>();
                for (var part : asset.parts())
                    for (var model : part.models())
                        if (model.item().length() <= 128) ids.add(modelKey(model.item()).action());
                refs = new ModelReferences(asset, List.copyOf(ids));
                modelReferences.put(instance.asset(), refs);
            }
            for (int i = 0; i < refs.ids().size(); i++) meshIds.add(refs.ids().get(i));
        }
        prepareAssets(now);
        NativeVisualMesh.retain(meshIds);
        NativePoseHistory.begin();
        int secondaryNodes = 0;
        record ArmCandidate(String key, HumanoidArm arm, VisualPose socket, VisualPose pose, Model model,
                            NativeVisualMesh.Draw draw, VisualWire.SurfaceMotion surface, Material material, Tint tint) {}
        record MobRibbon(Part part, Node state, VisualPose pose) {}
        var armCandidates=new ArrayList<ArmCandidate>();
        ArrayList<String> mobParts = null;
        ArrayList<MobRibbon> mobRibbons = null;
        for (var instance : replica.instances().values()) {
            boolean first =
                    VisualVisibility.filterOwner(
                            owned(instance, mc.player.getUUID()),
                            mc.options.getCameraType().isFirstPerson(),
                            mc.gameRenderer.getMainCamera().isDetached());
            boolean glidingMagicRig = VisualVisibility.playerMagicRig(instance.asset())
                    && findEntity(instance.attachment().entity()) instanceof LivingEntity wearer
                    && wearer.isFallFlying();
            // Skip both world displays and first-person arm meshes before either is submitted.
            if (VisualVisibility.hiddenDuringGlide(glidingMagicRig, first, Bone.ROOT)) continue;
            var held = replica.masks().get(instance.id());
            if (held != null && !holdingReplacement(instance, held)) continue;
            boolean mobBody = instance.attachment().bone() == Bone.MOB_BODY;
            var mobEntity = mobBody ? findEntity(instance.attachment().entity()) : null;
            if (mobBody && (!(mobEntity instanceof LivingEntity) || mobEntity instanceof Avatar
                    || mobEntity.isRemoved() || mobEntity.isInvisibleTo(mc.player))) continue;
            int mobOutline = mobBody && mc.shouldEntityAppearGlowing(mobEntity)
                    ? mobEntity.getTeamColor() | 0xFF000000 : 0;
            VisualPose root = instancePose(instance, 0);
            if (root == null) continue;
            double distance =
                    root.position().distanceTo(mc.gameRenderer.getMainCamera().position());
            boolean quality = VisualQuality.applies(instance.asset());
            if (!quality && distance > 64) continue;
            Asset asset = replica.assets().get(instance.asset());
            if (asset == null) continue;
            var instanceKeys = frameKeys.instance(instance);
            if (quality) {
                // Essential bones form one silhouette. Per-bone distance rejection can leave
                // a large spirit's nearby head visible after removing its farther legs.
                double radius=0;
                for (var part:asset.parts()) {
                    if (VisualQuality.secondary(part.key()) || part.kind()!=Kind.MODEL) continue;
                    var state = findNode(instance, part.key());
                    VisualPose partPose = nodePose(instance, part, state, 0);
                    if(partPose==null)continue;
                    var model=part.models().get(state==null?0:state.model());
                    var mesh=model.item().length()>128?null:replica.meshes().get(modelKey(model.item()).action());
                    if(mesh!=null)for(var geometry:mesh.parts())if(geometry.key().equals(model.group())) {
                        radius=Math.max(radius,root.position().distanceTo(partPose.position())+NativeVisualMesh.radius(geometry,partPose));
                        break;
                    }
                }
                if(!VisualQuality.visible(ArcaneVfxSettings.profile(),"core",VisualQuality.surfaceDistance(distance,radius),0,ArcaneVfxSettings.detail())) {
                    qualityCulled+=asset.parts().size();continue;
                }
            }
            int usedBefore = used.size();
            if (mobBody) {
                if (mobParts == null) mobParts = new ArrayList<>();
                else mobParts.clear();
                if (mobRibbons != null) mobRibbons.clear();
            }
            boolean completeBody = true;
            for (var part : asset.parts()) {
                if (VisualVisibility.hiddenDuringGlide(glidingMagicRig, false, part.bone())) continue;
                if (quality && VisualQuality.secondary(part.key()) && !VisualQuality.visible(ArcaneVfxSettings.profile(), part.key(), distance,
                        secondaryNodes, ArcaneVfxSettings.detail())) { qualityCulled++; continue; }
                var state = findNode(instance, part.key());
                if (!animatedVisibility(instance, part.key(), state == null || state.visible()))
                    continue;
                if (!VisualVisibility.visible(part.view(), part.kind(), first)) continue;
                if (NativePoseHistory.marker(part.key())) {
                    if (instance.attachment().target()==Target.ENTITY && distance<=40)
                        NativePoseHistory.update(findEntity(instance.attachment().entity()),part.key(),partial,first,()->nextId--);
                    continue;
                }
                VisualPose pose = nodePose(instance, part, state, 0);
                if (pose == null) {
                    if (mobBody && part.kind() == Kind.MODEL) completeBody = false;
                    continue;
                }
                if (part.kind() == Kind.MODEL) {
                    int model = state == null ? 0 : state.model();
                    var material = replica.material(instance.id(), part.key());
                    if (quality && material != null) material = new Material(instance.id(), part.key(),
                            material.lighting(), (float)(material.brightness() * ArcaneVfxSettings.brightness()));
                    var selected = part.models().get(model);
                    if (mobBody && !replacementModelAvailable(selected, pose)) {
                        completeBody = false;
                        continue;
                    }
                    var surface = replica.surface(instance.id(), part.key());
                    var tint = replica.tint(instance.id(), part.key());
                    if (dev.expertbridge.api.Visuals.SKIN_OVERLAY_GROUP.equals(selected.group())) {
                        if (instance.attachment().target() == Target.ENTITY && part.models().size() == 2) {
                            var actor = findEntity(instance.attachment().entity());
                            var wide = overlayAtlas(part.models().getFirst());
                            var slim = overlayAtlas(part.models().getLast());
                            if (actor instanceof Avatar && wide != null && slim != null) {
                                double age = surface == null ? 0 : Math.max(0, now - clockOffset - surface.startedMillis()) / 1000.0;
                                float hz = surface == null ? 0 : surface.surface().cyclesPerSecond();
                                int opacity = hz == 0 ? 255 : (int)(224 + 31 * Math.cos(age * hz * Math.TAU));
                                skinOverlays.put(actor.getId(), new ClientSkinOverlayLayer.Paint(wide, slim, opacity << 24 | 0xffffff));
                            }
                        }
                        continue;
                    }
                    String key = instanceKeys.part(part.key()).first();
                    if (first && held==null && instance.attachment().target() == Target.ENTITY) {
                        var arm = FirstPersonArmMeshes.socket(part.key(), part.bone());
                        if (arm!=null && selected.item().length() <= 128) {
                            var assetMesh = replica.meshes().get(modelKey(selected.item()).action());
                            var resolved = assetMesh == null ? null : NativeVisualMesh.resolve(assetMesh, selected.group());
                            if (resolved != null) {
                                var parent = instance.attachment();
                                var socket = attachment(new Attachment(Target.ENTITY, parent.dimension(), parent.entity(),
                                        null, "", part.bone(), Vec.ZERO), 1);
                                armCandidates.add(new ArmCandidate(key, arm, socket, pose, selected,
                                        timedDraw(resolved, surface, material, tint, instance.id(), part.key()), surface, material, tint));
                                continue;
                            }
                        }
                    }
                    show(key, selected, pose, surface, material, tint, instance.id(), part.key(), mobOutline, mobBody);
                    if (mobBody) {
                        if (used.contains(key)) mobParts.add(key);
                        else completeBody = false;
                    }
                } else if (mobBody) {
                    if (mobRibbons == null) mobRibbons = new ArrayList<>();
                    mobRibbons.add(new MobRibbon(part, state, pose));
                } else {
                    ribbons.draw(instance, part, instanceKeys.part(part.key()), state, pose, first, distance, dt, partial);
                }
                if (quality && VisualQuality.secondary(part.key())) secondaryNodes++;
            }
            if (held != null && used.size() > usedBefore) {
                renderedMasks.put(instance.attachment().entity(), held);
                var cue = replica.heldPoses().get(instance.id());
                var entity = findEntity(instance.attachment().entity());
                if (cue != null && entity != null)
                    VisualHeldPose.update(entity.getUUID(), cue, now);
            }
            if (mobBody) {
                if (!completeBody) mobParts.forEach(used::remove);
                else if (!mobParts.isEmpty()) {
                    renderedMobBodies.add(mobEntity.getUUID());
                    // Keep the entire custom rig atomic when the native body is used as fallback.
                    if (mobRibbons != null)
                        for (var ribbon : mobRibbons)
                            ribbons.draw(instance, ribbon.part(), instanceKeys.part(ribbon.part().key()),
                                    ribbon.state(), ribbon.pose(), first, distance, dt, partial);
                }
            }
        }
        Set<UUID> heldEntities = renderedMasks.isEmpty() ? Set.of() : new HashSet<>();
        for (var id : renderedMasks.keySet()) {
            var entity = findEntity(id);
            if (entity != null) heldEntities.add(entity.getUUID());
        }
        VisualHeldPose.retain(heldEntities);
        // Decide after this frame's held replacements, including the independently floating book.
        for (var c : armCandidates) {
            if (FirstPersonArmMeshes.available(c.arm()) && FirstPersonArmMeshes.queue(c.arm(),c.socket(),c.pose(),c.draw())) continue;
            show(c.key(), c.model(), c.pose(), c.surface(), c.material(), c.tint(),
                    c.draw().instance(), c.draw().node(), 0, false);
        }
        for (var iterator = displays.entrySet().iterator(); iterator.hasNext(); ) {
            var display = iterator.next();
            if (used.contains(display.getKey())) continue;
            display.getValue().discard();
            ribbons.removeHistory(display.getKey());
            renderedPoses.remove(display.getKey());
            iterator.remove();
        }
        ribbons.finishFrame();
        NativePoseHistory.end();
        animationStarts.keySet().removeIf(key -> !replica.instances().containsKey(key.instance()));
        serverTimed.retainAll(animationStarts.keySet());
        clipBlends.keySet().retainAll(animationStarts.keySet());
        motionBlends.keySet().retainAll(replica.instances().keySet());
        nodeBlends.keySet().removeIf(key -> !replica.instances().containsKey(key.instance()));
        long elapsed = System.nanoTime() - started;
        cpuNanos += elapsed;
        frames++;
        cpuSamples[sampleIndex] = elapsed;
        frameSamples[sampleIndex] = frameNanos;
        sampleIndex = (sampleIndex + 1) % cpuSamples.length;
        sampleCount = Math.min(sampleCount + 1, cpuSamples.length);
    }

    private static ModelKey modelKey(String item) {
        var known = modelKeys.get(item);
        if (known != null) return known;
        if (modelKeys.size() == 4096) modelKeys.pollFirstEntry();
        var key = new ModelKey(item.length() <= 128 ? new dev.expertbridge.api.ActionId(item) : null,
                Identifier.parse(item));
        modelKeys.put(item, key);
        return key;
    }

    private static void prepareAssets(long now) {
        if (!preparationDirty || now - lastPreparationCheck < 50) {
            meshIds.addAll(preparingMeshIds);
            return;
        }
        lastPreparationCheck = now;
        preparationDirty = false;
        preparingMeshIds.clear();
        // Resource preparation is independent of visible instances. A ready acknowledgement
        // is emitted only after validated data has been decoded and a native texture registered.
        for (var preparation : replica.preparations().values()) {
            var asset = replica.assets().get(preparation.asset());
            if (asset == null) continue;
            boolean ready = true;
            for (var part : asset.parts()) for (var model : part.models()) {
                if (model.item().length() > 128) continue;
                var id = modelKey(model.item()).action();
                var mesh = replica.meshes().get(id);
                if (mesh == null) continue;
                preparingMeshIds.add(id);
                if (NativeVisualMesh.resolve(mesh, model.group()) == null) ready = false;
            }
            if (!ready) preparationDirty = true;
            if (!Objects.equals(prepared.get(preparation.asset()), preparation.request())
                    || !Objects.equals(preparedState.get(preparation.asset()), ready)) {
                ClientBridge.send(new Wire.VisualAssetReady(activeEpoch, preparation.asset(),
                        preparation.hash(), preparation.request(), ready));
                prepared.put(preparation.asset(), preparation.request());
                preparedState.put(preparation.asset(), ready);
            }
        }
        meshIds.addAll(preparingMeshIds);
    }

    static ClientSkinOverlayLayer.Paint skinOverlay(int entityId) {
        return skinOverlays.get(entityId);
    }

    private static Identifier overlayAtlas(Model model) {
        if (!dev.expertbridge.api.Visuals.SKIN_OVERLAY_GROUP.equals(model.group()) || model.item().length() > 128)
            return null;
        var mesh = replica.meshes().get(modelKey(model.item()).action());
        var draw = mesh == null ? null : NativeVisualMesh.resolve(mesh, model.group());
        return draw == null ? null : draw.texture();
    }

    private static boolean owned(Instance instance, UUID viewer) {
        for (int depth = 0; depth < 8; depth++) {
            var a = instance.attachment();
            if (a.target() == Target.ENTITY) {
                var local = Minecraft.getInstance().player;
                return viewer.equals(a.entity())
                        || (local != null
                                && findEntity(a.entity()) == local
                                && viewer.equals(local.getUUID()));
            }
            if (a.target() != Target.NODE) return false;
            instance = replica.instances().get(a.parent());
            if (instance == null) return false;
        }
        return false;
    }

    private static VisualPose instancePose(Instance instance, int depth) {
        if (depth > 512) return null;
        var keys = frameKeys.instance(instance);
        var cached = keys.rootPose;
        if (cached != null) return cached;
        var root = attachment(instance.attachment(), depth + 1);
        var mask = replica.masks().get(instance.id());
        var mc = Minecraft.getInstance();
        if (mask != null
                && owned(instance, mc.player.getUUID())
                && mc.options.getCameraType().isFirstPerson()
                && !mc.gameRenderer.getMainCamera().isDetached()) {
            var camera = mc.gameRenderer.getMainCamera();
            var offset = mask.firstPersonOffset();
            var shift =
                    new Quaternionf(camera.rotation())
                            .transform(
                                    new Vector3f(
                                            (float) offset.x(),
                                            (float) offset.y(),
                                            (float) offset.z()));
            root =
                    new VisualPose(
                            camera.position().add(shift.x, shift.y, shift.z),
                            new Quaternionf()
                                    .rotateY(
                                            (float)
                                                    (Math.PI
                                                            - Math.toRadians(
                                                                    mc.player.getViewYRot(
                                                                            partial)))),
                            new Vector3f(1));
        }
        var presentation = replica.presentation(instance.id());
        boolean presented = presentation != null && owned(instance, mc.player.getUUID())
                && mc.options.getCameraType().isFirstPerson()
                && !mc.gameRenderer.getMainCamera().isDetached();
        if (presented) {
            var camera = mc.gameRenderer.getMainCamera();
            var offset = presentation.firstPersonOffset();
            var shift = new Quaternionf(camera.rotation()).transform(new Vector3f(
                    (float)offset.x(), (float)offset.y(), (float)offset.z()));
            root = new VisualPose(camera.position().add(shift.x, shift.y, shift.z),
                    new Quaternionf(camera.rotation()), new Vector3f(presentation.scale()));
        }
        if (root == null) return null;
        var transform = presented ? new Transform(Vec.ZERO, Rotation.IDENTITY, instance.transform().scale())
                : motionPose(instance, System.nanoTime() / 1_000_000);
        var result = ClientPhysics.presentation(instance, compose(root, transform));
        keys.rootPose = result;
        return result;
    }

    private static final Map<UUID, List<ClientAnimations.Sample>> skeletalLayers = new HashMap<>();

    private static VisualPose nodePose(Instance instance, String name, int depth) {
        if (depth > 512) return null;
        var cached = frameKeys.instance(instance).cachedPose(name);
        if (cached != null) return cached;
        var asset = replica.assets().get(instance.asset());
        if (asset == null) return null;
        var parts = asset.parts();
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            if (part.key().equals(name)) return nodePose(instance, part, findNode(instance, name), depth);
        }
        return null;
    }

    private static Node findNode(Instance instance, String name) {
        var nodes = instance.nodes();
        for (int i = 0; i < nodes.size(); i++) {
            var node = nodes.get(i);
            if (node.key().equals(name)) return node;
        }
        return null;
    }

    private static VisualPose nodePose(Instance instance, Part part, Node state, int depth) {
        String name = part.key();
        var keys = frameKeys.instance(instance).part(name);
        var cached = keys.pose;
        if (cached != null) return cached;
        VisualPose root =
                part.parent().isEmpty()
                        ? instancePose(instance, depth + 1)
                        : nodePose(instance, part.parent(), depth + 1);
        if (part.bone() != Bone.INHERIT && instance.attachment().target() == Target.ENTITY) {
            var a = instance.attachment();
            root =
                    attachment(
                            new Attachment(
                                    Target.ENTITY,
                                    a.dimension(),
                                    a.entity(),
                                    null,
                                    "",
                                    part.bone(),
                                    a.offset()),
                            depth + 1);
            if (root != null) root = compose(root, instance.transform());
        }
        if (root == null) return null;
        VisualPose value = compose(root, part.transform());
        Track track = null;
        if (state != null) {
            var transform = state.transform();
            if (!nodeBlends.isEmpty()) {
                track = keys.track();
                transform = nodePoseTransform(track, transform, System.nanoTime() / 1_000_000);
            }
            value = compose(value, transform);
        }
        var animation = replica.animation(instance.id(), name);
        if (animation != null) {
            if (track == null) track = keys.track();
            var transform = animationPose(animation, track, System.nanoTime() / 1_000_000);
            value = compose(value, transform);
        }
        value = animatedNode(instance, name, value);
        keys.pose = value;
        return value;
    }

    private static Transform motionPose(Instance instance, long now) {
        var blend = motionBlends.get(instance.id());
        if (blend == null) return instance.transform();
        float t = Math.clamp((now - blend.start()) / (float) blend.duration(), 0f, 1f);
        if (t >= 1) { motionBlends.remove(instance.id()); return blend.to(); }
        return VisualTransforms.interpolate(blend.from(), blend.to(), t);
    }

    private static Transform nodePoseTransform(Track key, Transform target, long now) {
        var blend = nodeBlends.get(key);
        if (blend == null) return target;
        float t = Math.clamp((now - blend.start()) / (float) blend.duration(), 0f, 1f);
        if (t >= 1) { nodeBlends.remove(key); return blend.to(); }
        return VisualTransforms.interpolate(blend.from(), blend.to(), t);
    }

    private static Transform animationPose(Animation animation, Track key, long now) {
        long clock = serverTimed.contains(key) ? now - clockOffset : now;
        Long started = animationStarts.get(key);
        var target = animate(animation, started == null ? 0 : Math.max(0, clock - started));
        var blend = clipBlends.get(key);
        if (blend == null) return target;
        float t = Math.clamp((now - blend.start()) / (float) blend.duration(), 0f, 1f);
        if (t >= 1) { clipBlends.remove(key); return target; }
        t = t * t * (3 - 2 * t);
        return VisualTransforms.interpolate(blend.from(), target, t);
    }

    private static List<ClientAnimations.Sample> animationLayers(Instance instance) {
        var id = instance.id();
        var layers = skeletalLayers.get(id);
        if (layers == null) {
            layers = ClientAnimations.model(id, instance.generation());
            skeletalLayers.put(id, layers);
        }
        return layers;
    }

    private static dev.expertbridge.api.Animations.Transform animatedTransform(
            Instance instance, String bone) {
        var result = dev.expertbridge.core.AnimationMath.EMPTY;
        for (var sample : animationLayers(instance)) {
            var value = sample.values().get(bone);
            if (value == null) continue;
            if (!sample.layer().mask().isEmpty())
                value =
                        dev.expertbridge.core.AnimationMath.filter(
                                value, sample.layer().mask().getOrDefault(bone, Set.of()));
            result =
                    dev.expertbridge.core.AnimationMath.compose(
                            result, value, sample.weight(), sample.layer().blend());
        }
        return result;
    }

    private static boolean animatedVisibility(Instance instance, String bone, boolean vanilla) {
        if (animationLayers(instance).isEmpty()) return vanilla;
        var visible = animatedTransform(instance, bone).visible();
        return visible == null ? vanilla : visible;
    }

    private static VisualPose animatedNode(Instance instance, String bone, VisualPose base) {
        if (animationLayers(instance).isEmpty()) return base;
        var value = animatedTransform(instance, bone);
        var p = value.translation();
        var q = value.rotation();
        var s = value.scale();
        var offset = p == null ? new Vector3f() : new Vector3f(p.x(), p.y(), p.z());
        offset.mul(base.scale()).rotate(base.rotation());
        var rotation =
                q == null
                        ? base.rotation()
                        : new Quaternionf(base.rotation())
                                .mul(new Quaternionf(q.x(), q.y(), q.z(), q.w()));
        var scale = s == null ? base.scale() : new Vector3f(base.scale()).mul(s.x(), s.y(), s.z());
        return new VisualPose(base.position().add(offset.x, offset.y, offset.z), rotation, scale);
    }

    static VisualPose programAttachment(Attachment a) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return null;
        level = mc.level;
        partial = 1;
        return attachment(a, 0, true);
    }

    private static Entity findEntity(UUID id) {
        return findEntity(id, false);
    }

    private static Entity findEntity(UUID id, boolean allowItemDisplay) {
        if (id == null || level == null) return null;
        var entity = level.getEntity(id);
        if (entity != null) return entity.isRemoved() || !allowItemDisplay && entity instanceof ItemDisplay ? null : entity;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null) return null;
        if (player.getUUID().equals(id)) return player;
        if (identityPlayer != player) {
            identityPlayer = player;
            identityTick = Integer.MIN_VALUE;
            offlineIdentity = UUID.nameUUIDFromBytes(("OfflinePlayer:" + player.getGameProfile().name())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            playerInfoIdentity = null;
        }
        if (offlineIdentity.equals(id)) return player;
        if (identityTick != player.tickCount) {
            var connection = mc.getConnection();
            var info = connection == null ? null : connection.getPlayerInfoIgnoreCase(player.getGameProfile().name());
            playerInfoIdentity = info == null ? null : info.getProfile().id();
            identityTick = player.tickCount;
        }
        return id.equals(playerInfoIdentity) ? player : null;
    }

    private static VisualPose attachment(Attachment a, int depth) {
        return attachment(a, depth, false);
    }

    private static VisualPose attachment(Attachment a, int depth, boolean allowItemDisplay) {
        if (level == null || !level.dimension().identifier().toString().equals(a.dimension()) || depth > 512)
            return null;
        if (a.target() == Target.WORLD)
            return new VisualPose(new Vec3(a.offset().x(), a.offset().y(), a.offset().z()),
                    new Quaternionf(), new Vector3f(1));
        if (a.target() == Target.NODE) {
            var parent = replica.instances().get(a.parent());
            if (parent == null) return null;
            var pose = nodePose(parent, a.node(), depth + 1);
            return pose == null ? null : offset(pose, a.offset());
        }
        Entity entity = findEntity(a.entity(), allowItemDisplay);
        if (entity == null) return null;
        if (a.bone() == Bone.BODY_ROOT || a.bone() == Bone.MOB_BODY)
            return offset(NativeBodyRoot.resolve(entity, partial), a.offset());
        var nativeBone = NativeBones.get(entity, a.bone(), partial);
        if (nativeBone != null)
            return offset(
                    new VisualPose(
                            nativeBone.position(), nativeBone.rotation(), nativeBone.scale()),
                    a.offset());
        if (a.bone().equipmentSocket()) return null;
        Vec3 position = entity.getPosition(partial);
        float scale = entity instanceof LivingEntity living ? living.getScale() : 1;
        Quaternionf rotation = new Quaternionf();
        float height = entity.getBbHeight() / scale;
        float bodyYaw =
                entity instanceof LivingEntity living
                        ? Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot)
                        : entity.getYRot(partial);
        float yaw =
                a.bone() == Bone.HEAD
                        ? entity.getViewYRot(partial)
                        : a.bone() == Bone.ROOT ? entity.getYRot(partial) : bodyYaw;
        rotation.rotateY((float) (Math.PI - Math.toRadians(yaw)));
        Vector3f local = new Vector3f();
        if (a.bone() == Bone.CAMERA) {
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            return offset(
                    new VisualPose(
                            camera.position(), new Quaternionf(camera.rotation()), new Vector3f(1)),
                    a.offset());
        }
        if (a.bone() == Bone.TORSO) local.y = height * .79f;
        if (a.bone() == Bone.BODY_CENTER) local.y = height * .5f;
        if (a.bone() == Bone.HEAD) {
            local.y = height * .9f;
            rotation.rotateX((float) -Math.toRadians(entity.getViewXRot(partial)));
        }
        if (a.bone() == Bone.LEFT_ARM || a.bone() == Bone.RIGHT_ARM) {
            local.set(a.bone() == Bone.RIGHT_ARM ? .35f : -.35f, height * .75f, 0);
        }
        if (a.bone() == Bone.LEFT_LEG || a.bone() == Bone.RIGHT_LEG)
            local.set(a.bone() == Bone.RIGHT_LEG ? .12f : -.12f, height * .45f, 0);
        if (entity instanceof LivingEntity living) {
            float swim = living.isFallFlying() ? 1 : living.getSwimAmount(partial);
            if (a.bone() != Bone.ROOT && a.bone() != Bone.HEAD && swim > 0)
                rotation.rotateX((float) (-Math.PI * .5 * swim));
            if (entity.isCrouching() && a.bone() == Bone.TORSO) rotation.rotateX(.35f);
            if (a.bone() == Bone.LEFT_ARM
                    || a.bone() == Bone.RIGHT_ARM
                    || a.bone() == Bone.LEFT_LEG
                    || a.bone() == Bone.RIGHT_LEG) {
                float swing =
                        (float) Math.cos(living.walkAnimation.position(partial) * .6662)
                                * 1.4f
                                * living.walkAnimation.speed(partial);
                boolean alternate = a.bone() == Bone.LEFT_ARM || a.bone() == Bone.RIGHT_LEG;
                rotation.rotateX(alternate ? swing : -swing);
            }
        }
        Vector3f shift =
                new Quaternionf()
                        .rotateY((float) (Math.PI - Math.toRadians(bodyYaw)))
                        .transform(local.mul(scale));
        return offset(
                new VisualPose(
                        position.add(shift.x, shift.y, shift.z), rotation, new Vector3f(scale)),
                a.offset());
    }

    private static boolean itemMatches(ItemStack stack, HeldMask mask) {
        if (stack == null
                || stack.isEmpty()
                || !net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getKey(stack.getItem())
                        .toString()
                        .equals(mask.item())) return false;
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return false;
        var pdc = data.copyTag().getCompound("PublicBukkitValues");
        return pdc.isPresent()
                && pdc.get()
                        .getByte(mask.tagKey())
                        .map(value -> value.intValue() == mask.tagValue())
                        .orElse(false);
    }

    private static boolean holdingReplacement(Instance instance, HeldMask mask) {
        var entity = findEntity(instance.attachment().entity());
        return entity instanceof LivingEntity living
                && (itemMatches(living.getMainHandItem(), mask)
                        || itemMatches(living.getOffhandItem(), mask));
    }

    /** A positive result requires a currently rendered replacement AND the exact real item. */
    public static boolean suppressHeld(LivingEntity entity, ItemStack stack) {
        if (ClientBridge.state != dev.expertbridge.api.ClientState.ACTIVE
                || level != Minecraft.getInstance().level
                || System.nanoTime() / 1_000_000 - replica.lastReceived() > 5000) return false;
        for (var entry : renderedMasks.entrySet())
            if (findEntity(entry.getKey()) == entity && itemMatches(stack, entry.getValue()))
                return true;
        return false;
    }

    private static boolean replacementModelAvailable(Model model, VisualPose pose) {
        var center = BlockPos.containing(pose.position());
        if (level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, ChunkStatus.FULL, false) == null)
            return false;
        if (model.item().length() <= 128
                && replica.meshes().containsKey(modelKey(model.item()).action())) return true;
        return itemModelAvailable(modelKey(model.item()).item());
    }

    static boolean itemModelAvailable(Identifier id) {
        var models = Minecraft.getInstance().getModelManager();
        return models.getItemModel(id) != models.getItemModel(MISSING_ITEM_MODEL);
    }

    private static void show(String key, Model model, VisualPose pose) {
        show(key, model, pose, null, null, null, null, null, 0, false);
    }

    private static NativeVisualMesh.Draw timedDraw(NativeVisualMesh.Draw mesh, VisualWire.SurfaceMotion surface,
                                                  Material material, Tint tint, UUID instance, String node) {
        double age = surface == null ? 0 : Math.max(0, System.nanoTime() / 1_000_000
                - clockOffset - surface.startedMillis()) / 1000.0;
        return new NativeVisualMesh.Draw(mesh.part(), mesh.texture(), surface == null ? null : surface.surface(),
                age, material, tint, mesh.translucent(), instance, node);
    }

    private static void show(String key, Model model, VisualPose pose, VisualWire.SurfaceMotion surface,
                             Material material, Tint tint, UUID instance, String node, int mobOutline, boolean mobBody) {
        if (displays.size() >= VisualBudgets.V9_PARTS && !displays.containsKey(key)) return;
        var keyForModel = modelKey(model.item());
        var resource = model.item().length() > 128 ? null : replica.meshes().get(keyForModel.action());
        var mesh = resource == null ? null : NativeVisualMesh.resolve(resource, model.group(),
                pose.position().distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().position()));
        if (resource != null && mesh == null) return;
        boolean largeEffect = mesh != null && VisualQuality.applies(resource.id());
        boolean reanchor = false;
        // ClientLevel.hasChunk is deliberately unconditional in 1.21.11; query the cache itself.
        if (largeEffect) {
            var center = BlockPos.containing(pose.position());
            reanchor = level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, ChunkStatus.FULL, false) == null;
        }
        var origin=reanchor ? Minecraft.getInstance().player.position() : pose.position();
        used.add(key);
        var display = displays.get(key);
        if (display != null
                && ((display instanceof NativeVisualMesh.MeshDisplay) != (mesh != null))) {
            display.discard();
            displays.remove(key);
            renderedPoses.remove(key);
            display = null;
        }
        if (display == null || display.isRemoved()) {
            display =
                    mesh == null
                            ? new NativeWorldPackets.WorldItem(level)
                            : new NativeVisualMesh.MeshDisplay(level);
            display.setId(nextId--);
            display.setUUID(UUID.randomUUID());
            display.setNoGravity(true);
            ((ItemDisplayAccess) display).bridge$context(ItemDisplayContext.FIXED);
            ((DisplayAccess) display).bridge$duration(0);
            ((DisplayAccess) display).bridge$delay(0);
            // Unloaded entity sections are never submitted by vanilla, even with valid custom bounds.
            // Keep only the local render carrier in a loaded section; its full world-space geometry
            // remains at the authoritative position through the display transformation below.
            display.setPos(origin);
            display.setOldPosAndRot();
            level.addEntity(display);
            displays.put(key, display);
            renderedPoses.remove(key);
        }
        display.mobOutline = mobOutline;
        var previous = renderedPoses.get(key);
        boolean originChanged = previous == null || !previous.origin().equals(origin);
        boolean moved = originChanged || !previous.pose().equals(pose);
        if (display instanceof NativeVisualMesh.MeshDisplay custom) {
            custom.reanchored = reanchor;
            boolean changedPart = custom.draw == null || custom.draw.part() != mesh.part();
            boolean geometryBounds = mobBody || largeEffect;
            custom.draw = timedDraw(mesh, surface, material, tint, instance, node);
            if (moved || changedPart || geometryBounds != (custom.visualBounds != null))
                NativeVisualMesh.bounds(custom, pose, geometryBounds);
        }
        Identifier item = keyForModel.item();
        var itemAccess = (ItemDisplayAccess) display;
        boolean changedItem = !item.equals(itemAccess.bridge$item().get(DataComponents.ITEM_MODEL));
        if (changedItem) {
            var stack = new ItemStack(Items.PAPER);
            stack.set(DataComponents.ITEM_MODEL, item);
            itemAccess.bridge$item(stack);
            itemAccess.bridge$refreshItem(false, 1);
        }
        if (!moved && !changedItem) return;
        if (moved) {
            if (originChanged) {
                display.setPos(origin);
                display.setOldPosAndRot();
            }
            float x = (float) (pose.position().x - origin.x);
            float y = (float) (pose.position().y - origin.y);
            float z = (float) (pose.position().z - origin.z);
            if (previous == null || localTransformChanged(previous, pose, x, y, z))
                display.localTransform(new Transformation(new Vector3f(x, y, z), pose.rotation(), pose.scale(), new Quaternionf()));
            renderedPoses.put(key, new RenderedPose(origin, pose));
        }
        display.showLocalTransform();
    }

    private static boolean localTransformChanged(RenderedPose previous, VisualPose pose, float x, float y, float z) {
        var before = previous.pose();
        var origin = previous.origin();
        return !before.rotation().equals(pose.rotation()) || !before.scale().equals(pose.scale())
                || x != (float) (before.position().x - origin.x)
                || y != (float) (before.position().y - origin.y)
                || z != (float) (before.position().z - origin.z);
    }
}
