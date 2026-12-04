package dev.expertbridge.client;

import static dev.expertbridge.client.VisualTransforms.animate;
import static dev.expertbridge.client.VisualTransforms.compose;
import static dev.expertbridge.client.VisualTransforms.offset;

import com.mojang.math.Transformation;

import dev.expertbridge.api.Visuals.*;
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
    public static List<String> meshResyncInventory(String scope) {
        return MeshCacheClient.meshResyncInventory(scope);
    }

    private static final Map<String, ItemDisplay> displays = new HashMap<>();
    private static final Map<UUID, Entity> entities = new HashMap<>();
    private static final Map<String, VisualPose> poses = new HashMap<>();
    private static final Map<String, Long> animationStarts = new HashMap<>();
    private static final Set<String> serverTimed = new HashSet<>();
    private record Blend(Transform from, Transform to, long start, int duration) {}
    private static final Map<UUID, Blend> motionBlends = new HashMap<>();
    private static final Map<String, Blend> nodeBlends = new HashMap<>();
    private static final Map<String, Blend> clipBlends = new HashMap<>();
    private static long clockOffset = Long.MAX_VALUE;
    private static final Map<dev.expertbridge.api.ActionId, Long> prepared = new HashMap<>();
    private static final Map<dev.expertbridge.api.ActionId, Boolean> preparedState = new HashMap<>();
    private static final Set<String> used = new HashSet<>();
    private static final VisualRibbons ribbons =
            new VisualRibbons(
                    replica,
                    entities,
                    attachment -> attachment(attachment, 0),
                    ClientVisuals::show);
    private static final Map<UUID, HeldMask> renderedMasks = new HashMap<>();
    private static final Map<Integer, ClientSkinOverlayLayer.Paint> skinOverlays = new HashMap<>();
    private static ClientLevel level;
    private static int nextId = -1_000_000;
    private static long hiddenFirst, hiddenWorld;
    private static long qualityCulled;

    public static void suppressionObserved(boolean first) {
        if (first) hiddenFirst++;
        else hiddenWorld++;
    }

    public static boolean suppressLocalSpiritAvatar(Entity entity) {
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

    private static long previousFrame, lastResync, activeEpoch;
    private static long frames, cpuNanos;
    private static float partial;
    private static final long[] cpuSamples = new long[2048], frameSamples = new long[2048];
    private static int sampleIndex, sampleCount;

    public static void reset(long epoch) {
        activeEpoch = epoch;
        MeshCacheClient.resetSession();
        removeAll();
        NativeVisualMesh.clear();
        replica.reset(epoch);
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
    }

    private static void removeAll() {
        FirstPersonArmMeshes.reset();
        for (var display : displays.values()) if (!display.isRemoved()) display.discard();
        displays.clear();
        NativeVisualMesh.retain(new HashSet<>());
        NativePoseHistory.clear();
        prepared.clear();
        preparedState.clear();
        VisualHeldPose.clear();
        renderedMasks.clear();
        skinOverlays.clear();
        poses.clear();
        ribbons.clear();
        NativeBones.begin();
        entities.clear();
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
        Animation incomingAnimation = frame.operation() instanceof VisualWire.Animate a ? a.animation()
                : frame.operation() instanceof VisualWire.TimedAnimate a ? a.animation() : null;
        String animationKey = incomingAnimation == null ? null
                : incomingAnimation.instance() + "/" + incomingAnimation.node();
        Animation oldAnimation = incomingAnimation == null ? null
                : replica.animations(incomingAnimation.instance()).get(incomingAnimation.node());
        Transform oldPose = oldAnimation == null ? null : animationPose(oldAnimation, animationKey, now);
        if (frame.operation() instanceof VisualWire.Clear) {
            removeAll();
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
            // Bundle rejection has its own acknowledgement and retry policy. This frame
            // still belongs to the accepted scene sequence.
            ClientResourceBundle.accept(frame.operation(), activeEpoch, ClientBridge.cacheScope());
            clockOffset = Math.min(clockOffset, now - frame.sentMillis());
            if (frame.operation() instanceof VisualWire.Unprepare release
                    && prepared.remove(release.asset(), release.request())) preparedState.remove(release.asset());
            if (frame.operation() instanceof VisualWire.ForgetAsset release) {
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
                    nodeBlends.keySet().removeIf(k -> k.startsWith(next.id() + "/"));
                }
                if (current == next && oldInstance != null && oldInstance.generation() == next.generation()
                        && oldInstance.asset().equals(next.asset())
                        && sameAttachment) {
                    for (var node : next.nodes()) {
                        var old = oldInstance.nodes().stream().filter(n -> n.key().equals(node.key())).findFirst().orElse(null);
                        if (old == null || old.transform().equals(node.transform())) continue;
                        String key = next.id() + "/" + node.key();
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
            if (incomingAnimation != null && oldPose != null) {
                var instance = replica.instances().get(incomingAnimation.instance());
                if (instance != null)
                    clipBlends.put(animationKey, new Blend(oldPose, Transform.IDENTITY, now, 150));
            }
            if (frame.operation() instanceof VisualWire.Animate a) {
                String key = a.animation().instance() + "/" + a.animation().node();
                animationStarts.put(key, now);
                serverTimed.remove(key);
            } else if (frame.operation() instanceof VisualWire.TimedAnimate a) {
                String key = a.animation().instance() + "/" + a.animation().node();
                animationStarts.put(key, a.startedMillis());
                serverTimed.add(key);
            } else if (frame.operation() instanceof VisualWire.CueEvent event) {
                ClientVisualCues.receive(Minecraft.getInstance().level, event.cue(), now);
            } else if (frame.operation() instanceof VisualWire.CueBatch batch) {
                var current = Minecraft.getInstance().level;
                for (var cue : batch.cues()) ClientVisualCues.receive(current, cue, now);
            }
        }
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
            String prefix = id + "/";
            animationStarts.keySet().removeIf(key -> key.startsWith(prefix));
            serverTimed.removeIf(key -> key.startsWith(prefix));
            clipBlends.keySet().removeIf(key -> key.startsWith(prefix));
            motionBlends.remove(id);
            nodeBlends.keySet().removeIf(key -> key.startsWith(prefix));
            ribbons.removePrefix(prefix);
        }
    }

    public static Map<String, Long> diagnostics() {
        var d = new LinkedHashMap<String, Long>();
        d.put("frames", frames);
        d.put("cpuNanos", cpuNanos);
        d.put("displays", (long) displays.size());
        d.put("instances", (long) replica.instances().size());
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
        for (var entry : poses.entrySet()) {
            var p = entry.getValue();
            result.put(
                    entry.getKey(),
                    List.of(
                            p.position().x,
                            p.position().y,
                            p.position().z,
                            (double) p.rotation().x,
                            (double) p.rotation().y,
                            (double) p.rotation().z,
                            (double) p.rotation().w));
        }
        return Map.copyOf(result);
    }

    public static void frame(float alpha) {
        long started = System.nanoTime();
        var mc = Minecraft.getInstance();
        if (mc.level != level) {
            removeAll();
            level = mc.level;
        }
        if (level == null
                || mc.player == null
                || ClientBridge.state != dev.expertbridge.api.ClientState.ACTIVE) {
            removeAll();
            return;
        }
        long now = started / 1_000_000;
        expireInstances(now);
        if (replica.lastReceived() == 0 || now - replica.lastReceived() > 5000) {
            removeAll();
            return;
        }
        ClientVisualCues.tick(level, now);
        ClientAudioBank.tick(activeEpoch);
        partial = alpha;
        long frameNanos = previousFrame == 0 ? 0 : started - previousFrame;
        double dt = previousFrame == 0 ? .016 : Math.clamp((started - previousFrame) / 1e9, 0, .1);
        previousFrame = started;
        entities.clear();
        for (Entity entity : level.entitiesForRendering())
            if (!(entity instanceof ItemDisplay) && !entity.isRemoved())
                entities.put(entity.getUUID(), entity);
        // The local avatar must not depend on a renderer's enumeration. Proxies
        // may also expose a different server profile UUID in player-info packets.
        entities.put(mc.player.getUUID(), mc.player);
        // Offline-mode backends use the canonical name-based UUID even when a
        // proxy/skin layer exposes an online profile in both the avatar and tab list.
        // This is a visual alias only; it never changes the player's actual identity.
        entities.put(
                UUID.nameUUIDFromBytes(
                        ("OfflinePlayer:" + mc.player.getGameProfile().name())
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                mc.player);
        if (mc.getConnection() != null) {
            var self =
                    mc.getConnection().getPlayerInfoIgnoreCase(mc.player.getGameProfile().name());
            if (self != null) entities.put(self.getProfile().id(), mc.player);
        }

        poses.clear();
        skeletalLayers.clear();
        FirstPersonArmMeshes.beginFrame();
        renderedMasks.clear();
        skinOverlays.clear();
        used.clear();
        ribbons.beginFrame();
        NativeBones.begin();
        NativeVisualMesh.uploadOne();
        NativeVisualMesh.warmCatalogs();
        var meshIds = new HashSet<dev.expertbridge.api.ActionId>();
        for (var instance : replica.instances().values()) {
            var asset = replica.assets().get(instance.asset());
            if (asset != null)
                for (var part : asset.parts())
                    for (var model : part.models())
                        if (model.item().length() <= 128)
                            meshIds.add(new dev.expertbridge.api.ActionId(model.item()));
        }
        // Resource preparation is independent of visible instances. A ready acknowledgement
        // is emitted only after validated data has been decoded and a native texture registered.
        for (var preparation : replica.preparations().values()) {
            var asset = replica.assets().get(preparation.asset());
            if (asset == null) continue;
            boolean ready = true;
            for (var part : asset.parts()) for (var model : part.models()) {
                if (model.item().length() > 128) continue;
                var id = new dev.expertbridge.api.ActionId(model.item());
                var mesh = replica.meshes().get(id);
                if (mesh == null) continue;
                meshIds.add(id);
                if (NativeVisualMesh.resolve(mesh, model.group()) == null) ready = false;
            }
            if (!Objects.equals(prepared.get(preparation.asset()), preparation.request())
                    || !Objects.equals(preparedState.get(preparation.asset()), ready)) {
                ClientBridge.send(new Wire.VisualAssetReady(activeEpoch, preparation.asset(),
                        preparation.hash(), preparation.request(), ready));
                prepared.put(preparation.asset(), preparation.request());
                preparedState.put(preparation.asset(), ready);
            }
        }
        NativeVisualMesh.retain(meshIds);
        NativePoseHistory.begin();
        int secondaryNodes = 0;
        record ArmCandidate(String key, HumanoidArm arm, VisualPose socket, VisualPose pose, Model model,
                            NativeVisualMesh.Draw draw, VisualWire.SurfaceMotion surface, Material material, Tint tint) {}
        var armCandidates=new ArrayList<ArmCandidate>();
        for (var instance : replica.instances().values()) {
            boolean first =
                    VisualVisibility.filterOwner(
                            owned(instance, mc.player.getUUID()),
                            mc.options.getCameraType().isFirstPerson(),
                            mc.gameRenderer.getMainCamera().isDetached());
            boolean glidingMagicRig = VisualVisibility.playerMagicRig(instance.asset())
                    && entities.get(instance.attachment().entity()) instanceof LivingEntity wearer
                    && wearer.isFallFlying();
            // Skip both world displays and first-person arm meshes before either is submitted.
            if (VisualVisibility.hiddenDuringGlide(glidingMagicRig, first, Bone.ROOT)) continue;
            var held = replica.masks().get(instance.id());
            if (held != null && !holdingReplacement(instance, held)) continue;
            VisualPose root = instancePose(instance, 0);
            if (root == null) continue;
            double distance =
                    root.position().distanceTo(mc.gameRenderer.getMainCamera().position());
            boolean quality = VisualQuality.applies(instance.asset());
            if (!quality && distance > 64) continue;
            Asset asset = replica.assets().get(instance.asset());
            if (asset == null) continue;
            if (quality) {
                // Essential bones form one silhouette. Per-bone distance rejection can leave
                // a large spirit's nearby head visible after removing its farther legs.
                double radius=0;
                for (var part:asset.parts()) {
                    if (VisualQuality.secondary(part.key()) || part.kind()!=Kind.MODEL) continue;
                    VisualPose partPose=nodePose(instance,part.key(),0);
                    if(partPose==null)continue;
                    var state=instance.nodes().stream().filter(node->node.key().equals(part.key())).findFirst().orElse(null);
                    var model=part.models().get(state==null?0:state.model());
                    var mesh=model.item().length()>128?null:replica.meshes().get(new dev.expertbridge.api.ActionId(model.item()));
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
            for (var part : asset.parts()) {
                if (VisualVisibility.hiddenDuringGlide(glidingMagicRig, false, part.bone())) continue;
                if (quality && VisualQuality.secondary(part.key()) && !VisualQuality.visible(ArcaneVfxSettings.profile(), part.key(), distance,
                        secondaryNodes, ArcaneVfxSettings.detail())) { qualityCulled++; continue; }
                var state =
                        instance.nodes().stream()
                                .filter(n -> n.key().equals(part.key()))
                                .findFirst()
                                .orElse(null);
                if (!animatedVisibility(instance, part.key(), state == null || state.visible()))
                    continue;
                if (!VisualVisibility.visible(part.view(), part.kind(), first)) continue;
                if (NativePoseHistory.marker(part.key())) {
                    if (instance.attachment().target()==Target.ENTITY && distance<=40)
                        NativePoseHistory.update(entities.get(instance.attachment().entity()),part.key(),partial,first,()->nextId--);
                    continue;
                }
                VisualPose pose = nodePose(instance, part.key(), 0);
                if (pose == null) continue;
                if (part.kind() == Kind.MODEL) {
                    int model = state == null ? 0 : state.model();
                    var material = replica.material(instance.id(), part.key());
                    if (quality && material != null) material = new Material(instance.id(), part.key(),
                            material.lighting(), (float)(material.brightness() * ArcaneVfxSettings.brightness()));
                    var selected = part.models().get(model);
                    var surface = replica.surface(instance.id(), part.key());
                    var tint = replica.tint(instance.id(), part.key());
                    if (dev.expertbridge.api.Visuals.SKIN_OVERLAY_GROUP.equals(selected.group())) {
                        if (instance.attachment().target() == Target.ENTITY && part.models().size() == 2) {
                            var actor = entities.get(instance.attachment().entity());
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
                    String key=instance.id() + "/" + part.key() + "/0";
                    if (first && held==null && instance.attachment().target() == Target.ENTITY) {
                        var arm = FirstPersonArmMeshes.socket(part.key(), part.bone());
                        if (arm!=null && selected.item().length() <= 128) {
                            var assetMesh = replica.meshes().get(new dev.expertbridge.api.ActionId(selected.item()));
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
                    show(key, selected, pose, surface, material, tint, instance.id(), part.key());
                } else ribbons.draw(instance, part, state, pose, first, distance, dt, partial);
                if (quality && VisualQuality.secondary(part.key())) secondaryNodes++;
            }
            if (held != null && used.size() > usedBefore) {
                renderedMasks.put(instance.attachment().entity(), held);
                var cue = replica.heldPoses().get(instance.id());
                var entity = entities.get(instance.attachment().entity());
                if (cue != null && entity != null)
                    VisualHeldPose.update(entity.getUUID(), cue, now);
            }
        }
        var heldEntities = new HashSet<UUID>();
        for (var id : renderedMasks.keySet()) {
            var entity = entities.get(id);
            if (entity != null) heldEntities.add(entity.getUUID());
        }
        VisualHeldPose.retain(heldEntities);
        // Decide after this frame's held replacements, including the independently floating book.
        for (var c : armCandidates) {
            if (FirstPersonArmMeshes.available(c.arm()) && FirstPersonArmMeshes.queue(c.arm(),c.socket(),c.pose(),c.draw())) continue;
            show(c.key(), c.model(), c.pose(), c.surface(), c.material(), c.tint(), c.draw().instance(), c.draw().node());
        }
        for (var key : List.copyOf(displays.keySet()))
            if (!used.contains(key)) {
                displays.remove(key).discard();
                ribbons.removeHistory(key);
            }
        ribbons.finishFrame();
        NativePoseHistory.end();
        animationStarts
                .keySet()
                .removeIf(
                        key ->
                                !replica.instances()
                                        .containsKey(UUID.fromString(key.substring(0, 36))));
        serverTimed.retainAll(animationStarts.keySet());
        clipBlends.keySet().retainAll(animationStarts.keySet());
        motionBlends.keySet().retainAll(replica.instances().keySet());
        nodeBlends.keySet().removeIf(key -> !replica.instances().containsKey(UUID.fromString(key.substring(0, 36))));
        long elapsed = System.nanoTime() - started;
        cpuNanos += elapsed;
        frames++;
        cpuSamples[sampleIndex] = elapsed;
        frameSamples[sampleIndex] = frameNanos;
        sampleIndex = (sampleIndex + 1) % cpuSamples.length;
        sampleCount = Math.min(sampleCount + 1, cpuSamples.length);
    }

    static ClientSkinOverlayLayer.Paint skinOverlay(int entityId) {
        return skinOverlays.get(entityId);
    }

    private static Identifier overlayAtlas(Model model) {
        if (!dev.expertbridge.api.Visuals.SKIN_OVERLAY_GROUP.equals(model.group()) || model.item().length() > 128)
            return null;
        var mesh = replica.meshes().get(new dev.expertbridge.api.ActionId(model.item()));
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
                                && entities.get(a.entity()) == local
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
        String key = instance.id() + "/@";
        var cached = poses.get(key);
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
        poses.put(key, result);
        return result;
    }

    private static final Map<UUID, List<ClientAnimations.Sample>> skeletalLayers = new HashMap<>();

    private static VisualPose nodePose(Instance instance, String name, int depth) {
        if (depth > 512) return null;
        String key = instance.id() + "/" + name;
        var cached = poses.get(key);
        if (cached != null) return cached;
        var asset = replica.assets().get(instance.asset());
        if (asset == null) return null;
        var part =
                asset.parts().stream().filter(n -> n.key().equals(name)).findFirst().orElse(null);
        if (part == null) return null;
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
        var state =
                instance.nodes().stream()
                        .filter(n -> n.key().equals(name))
                        .findFirst()
                        .orElse(null);
        if (state != null) value = compose(value, nodePoseTransform(key, state.transform(), System.nanoTime() / 1_000_000));
        var animation = replica.animations(instance.id()).get(name);
        if (animation != null) {
            var transform = animationPose(animation, key, System.nanoTime() / 1_000_000);
            value = compose(value, transform);
        }
        value = animatedNode(instance, name, value);
        poses.put(key, value);
        return value;
    }

    private static Transform motionPose(Instance instance, long now) {
        var blend = motionBlends.get(instance.id());
        if (blend == null) return instance.transform();
        float t = Math.clamp((now - blend.start()) / (float) blend.duration(), 0f, 1f);
        if (t >= 1) { motionBlends.remove(instance.id()); return blend.to(); }
        return VisualTransforms.interpolate(blend.from(), blend.to(), t);
    }

    private static Transform nodePoseTransform(String key, Transform target, long now) {
        var blend = nodeBlends.get(key);
        if (blend == null) return target;
        float t = Math.clamp((now - blend.start()) / (float) blend.duration(), 0f, 1f);
        if (t >= 1) { nodeBlends.remove(key); return blend.to(); }
        return VisualTransforms.interpolate(blend.from(), blend.to(), t);
    }

    private static Transform animationPose(Animation animation, String key, long now) {
        long clock = serverTimed.contains(key) ? now - clockOffset : now;
        var target = animate(animation, Math.max(0, clock - animationStarts.getOrDefault(key, clock)));
        var blend = clipBlends.get(key);
        if (blend == null) return target;
        float t = Math.clamp((now - blend.start()) / (float) blend.duration(), 0f, 1f);
        if (t >= 1) { clipBlends.remove(key); return target; }
        t = t * t * (3 - 2 * t);
        return VisualTransforms.interpolate(blend.from(), target, t);
    }

    private static List<ClientAnimations.Sample> animationLayers(Instance instance) {
        return skeletalLayers.computeIfAbsent(
                instance.id(), id -> ClientAnimations.model(id, instance.generation()));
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
        var mc=Minecraft.getInstance();
        if(mc.level==null||mc.player==null)return null;
        level=mc.level;partial=1;
        entities.clear();
        for(Entity entity:level.entitiesForRendering())if(!entity.isRemoved())entities.put(entity.getUUID(),entity);
        entities.put(mc.player.getUUID(),mc.player);
        entities.put(UUID.nameUUIDFromBytes(("OfflinePlayer:"+mc.player.getGameProfile().name())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)),mc.player);
        if(mc.getConnection()!=null) {
            var self=mc.getConnection().getPlayerInfoIgnoreCase(mc.player.getGameProfile().name());
            if(self!=null)entities.put(self.getProfile().id(),mc.player);
        }
        return attachment(a,0);
    }

    private static VisualPose attachment(Attachment a, int depth) {
        if (level == null
                || !level.dimension().identifier().toString().equals(a.dimension())
                || depth > 512) return null;
        if (a.target() == Target.WORLD)
            return new VisualPose(
                    new Vec3(a.offset().x(), a.offset().y(), a.offset().z()),
                    new Quaternionf(),
                    new Vector3f(1));
        if (a.target() == Target.NODE) {
            var parent = replica.instances().get(a.parent());
            if (parent == null) return null;
            var pose = nodePose(parent, a.node(), depth + 1);
            return pose == null ? null : offset(pose, a.offset());
        }
        Entity entity = entities.get(a.entity());
        if (entity == null) return null;
        if (a.bone() == Bone.BODY_ROOT)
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
        var entity = entities.get(instance.attachment().entity());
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
            if (entities.get(entry.getKey()) == entity && itemMatches(stack, entry.getValue()))
                return true;
        return false;
    }

    private static void show(String key, Model model, VisualPose pose) {
        show(key, model, pose, null, null, null, null, null);
    }

    private static NativeVisualMesh.Draw timedDraw(NativeVisualMesh.Draw mesh, VisualWire.SurfaceMotion surface,
                                                  Material material, Tint tint, UUID instance, String node) {
        double age = surface == null ? 0 : Math.max(0, System.nanoTime() / 1_000_000
                - clockOffset - surface.startedMillis()) / 1000.0;
        return new NativeVisualMesh.Draw(mesh.part(), mesh.texture(), surface == null ? null : surface.surface(),
                age, material, tint, mesh.translucent(), instance, node);
    }

    private static void show(String key, Model model, VisualPose pose, VisualWire.SurfaceMotion surface,
                             Material material, Tint tint, UUID instance, String node) {
        if (displays.size() >= VisualBudgets.V9_PARTS && !displays.containsKey(key)) return;
        var resource =
                model.item().length() > 128
                        ? null
                        : replica.meshes().get(new dev.expertbridge.api.ActionId(model.item()));
        var mesh = resource == null ? null : NativeVisualMesh.resolve(resource, model.group());
        if (resource != null && mesh == null) return;
        var center=BlockPos.containing(pose.position());
        // ClientLevel.hasChunk is deliberately unconditional in 1.21.11; query the cache itself.
        boolean reanchor=mesh!=null && VisualQuality.applies(resource.id())
                && level.getChunkSource().getChunk(center.getX()>>4,center.getZ()>>4,ChunkStatus.FULL,false)==null;
        var origin=reanchor ? Minecraft.getInstance().player.position() : pose.position();
        var translation=new Vector3f((float)(pose.position().x-origin.x),(float)(pose.position().y-origin.y),(float)(pose.position().z-origin.z));
        used.add(key);
        var display = displays.get(key);
        if (display != null
                && ((display instanceof NativeVisualMesh.MeshDisplay) != (mesh != null))) {
            display.discard();
            displays.remove(key);
            display = null;
        }
        if (display == null || display.isRemoved()) {
            display =
                    mesh == null
                            ? new ItemDisplay(EntityType.ITEM_DISPLAY, level)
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
        }
        if (display instanceof NativeVisualMesh.MeshDisplay custom) {
            custom.reanchored=reanchor;
            custom.draw = timedDraw(mesh, surface, material, tint, instance, node);
            NativeVisualMesh.bounds(custom, pose, VisualQuality.applies(resource.id()));
        }
        Identifier item = Identifier.parse(model.item());
        if (!item.equals(
                ((ItemDisplayAccess) display).bridge$item().get(DataComponents.ITEM_MODEL))) {
            var stack = new ItemStack(Items.PAPER);
            stack.set(DataComponents.ITEM_MODEL, item);
            ((ItemDisplayAccess) display).bridge$item(stack);
        }
        display.setPos(origin);
        display.setOldPosAndRot();
        ((DisplayAccess) display)
                .bridge$transform(
                        new Transformation(
                                translation, pose.rotation(), pose.scale(), new Quaternionf()));
        // Synched data normally refreshes this cache only at 20 Hz. These local
        // displays are animated per frame, before vanilla extracts entity states.
        var access = (DisplayAccess) display;
        access.bridge$renderState(access.bridge$fresh());
        access.bridge$dirty(false);
        ((ItemDisplayAccess) display).bridge$refreshItem(false, 1);
    }
}
