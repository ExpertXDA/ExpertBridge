package dev.expertbridge.client;

import static dev.expertbridge.client.VisualTransforms.vec;

import dev.expertbridge.api.Visuals.*;
import dev.expertbridge.core.VisualReplica;
import dev.expertbridge.core.VisualVisibility;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.Function;

/** Simulates ribbon paths and places segments through the shared display renderer. */
final class VisualRibbons {
    @FunctionalInterface
    interface DisplaySink {
        void show(String key, Model model, VisualPose pose);
    }

    private final VisualReplica replica;
    private final java.util.function.Function<UUID, Entity> findEntity;
    private final Function<Attachment, VisualPose> attachments;
    private final DisplaySink sink;
    private final Map<String, RibbonDynamics> dynamics = new HashMap<>();
    private final Set<String> dynamicsUsed = new HashSet<>();
    private final Map<String, Vec3> history = new HashMap<>();
    private final Set<String> historyUsed = new HashSet<>();

    VisualRibbons(
            VisualReplica replica,
            java.util.function.Function<UUID, Entity> findEntity,
            Function<Attachment, VisualPose> attachments,
            DisplaySink sink) {
        this.replica = replica;
        this.findEntity = findEntity;
        this.attachments = attachments;
        this.sink = sink;
    }

    void beginFrame() {
        historyUsed.clear();
        dynamicsUsed.clear();
    }

    void finishFrame() {
        history.keySet().retainAll(historyUsed);
        dynamics.keySet().retainAll(dynamicsUsed);
    }

    void clear() {
        history.clear();
        dynamics.clear();
        beginFrame();
    }

    void removePrefix(String prefix) {
        history.keySet().removeIf(key -> key.startsWith(prefix));
        dynamics.keySet().removeIf(key -> key.startsWith(prefix));
    }

    void removeHistory(String key) {
        history.remove(key);
    }

    void draw(
            Instance instance,
            Part part,
            VisualFrameKeys.PartKeys keys,
            Node state,
            VisualPose root,
            boolean first,
            double distance,
            double dt,
            float partial) {
        String prefix = keys.prefix();
        String tailKey = keys.tail();
        var path = new ArrayList<Vec3>();
        path.add(root.position());
        if (state != null) {
            int targetIndex = 0;
            for (var target : state.path()) {
                var end = attachments.apply(target);
                if (end == null) return;
                Vec3 point = end.position();
                if (target.target() == Target.WORLD) {
                    String key = keys.path(targetIndex);
                    var previous = history.get(key);
                    if (previous != null
                            && previous.distanceTo(point) < 8
                            && previous.distanceTo(point) > .002) {
                        double response =
                                part.inertia() == 0
                                        ? 1
                                        : 1 - Math.exp(-dt * (4 + 30 * (1 - part.inertia())));
                        point = previous.lerp(point, response);
                    }
                    history.put(key, point);
                    historyUsed.add(key);
                }
                path.add(point);
                targetIndex++;
            }
        }
        if (path.size() == 1) {
            Vector3f tail =
                    root.rotation()
                            .transform(new Vector3f(0, -1, 0).mul(root.scale()), new Vector3f());
            path.add(root.position().add(tail.x, tail.y, tail.z));
        }
        if (state == null || state.path().isEmpty()) {
            Vec3 tail = path.getLast(), previous = history.get(tailKey);
            if (previous != null && previous.distanceTo(tail) < 8) {
                double response =
                        part.inertia() == 0
                                ? 1
                                : 1 - Math.exp(-dt * (4 + 30 * (1 - part.inertia())));
                tail = previous.lerp(tail, response);
            }
            path.set(path.size() - 1, tail);
            history.put(tailKey, tail);
            historyUsed.add(tailKey);
        } else {
            history.put(tailKey, path.getLast());
            historyUsed.add(tailKey);
        }
        boolean free = state == null || state.path().isEmpty();
        if (free) {
            Vector3f down = root.rotation().transform(new Vector3f(0, -1, 0), new Vector3f());
            var simulated =
                    dynamics.computeIfAbsent(prefix, key -> new RibbonDynamics())
                            .update(
                                    root.position(),
                                    new Vec3(down.x, down.y, down.z),
                                    Math.max(.1, root.scale().y),
                                    dt,
                                    part.inertia(),
                                    point -> avoidBody(instance, root.position(), point, partial));
            dynamicsUsed.add(prefix);
            path.clear();
            path.addAll(simulated);
        }
        double remainingBudget = 128;
        for (int point = 1; point < path.size(); point++) {
            double leg = path.get(point - 1).distanceTo(path.get(point));
            if (leg > remainingBudget) {
                path.set(point, path.get(point - 1).lerp(path.get(point), remainingBudget / leg));
                while (path.size() > point + 1) path.removeLast();
                break;
            }
            remainingBudget -= leg;
        }
        int segments =
                Math.max(1, Math.min(part.segments(), distance < 24 ? 24 : distance < 48 ? 8 : 3));
        Vector3f previousNormal = null;
        Vec3 previousDirection = null;
        for (int i = 0; i < segments; i++) {
            if (first && part.view() == View.CAMERA_SAFE && i == 0) continue;
            Vec3 a = sample(path, (double) i / segments, free ? 0 : part.sag()),
                    b = sample(path, (i + 1.) / segments, free ? 0 : part.sag()),
                    delta = b.subtract(a);
            double length = delta.length();
            if (length < .001) continue;
            if (first && part.view() == View.CAMERA_SAFE) {
                Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
                double clearance =
                        .32 + Math.min(.2, .125 * Math.max(root.scale().x, root.scale().z));
                if (VisualVisibility.nearCamera(
                        a.x, a.y, a.z, b.x, b.y, b.z, camera.x, camera.y, camera.z, clearance))
                    continue;
            }
            Vec3 direction = delta.scale(1 / length);
            Vector3f tangent =
                    new Vector3f((float) direction.x, (float) direction.y, (float) direction.z);
            if (previousNormal == null) {
                Vector3f bindTangent =
                        root.rotation().transform(new Vector3f(0, -1, 0), new Vector3f());
                previousNormal =
                        new Quaternionf()
                                .rotationTo(bindTangent, tangent)
                                .transform(
                                        root.rotation()
                                                .transform(new Vector3f(0, 0, 1), new Vector3f()));
            } else if (previousDirection != null) {
                Vector3f priorTangent =
                        new Vector3f(
                                (float) previousDirection.x,
                                (float) previousDirection.y,
                                (float) previousDirection.z);
                new Quaternionf().rotationTo(priorTangent, tangent).transform(previousNormal);
            }
            Vector3f normal =
                    new Vector3f(previousNormal)
                            .sub(new Vector3f(tangent).mul(previousNormal.dot(tangent)));
            if (normal.lengthSquared() < 1e-6)
                normal =
                        tangent.cross(
                                Math.abs(tangent.x) < .9
                                        ? new Vector3f(1, 0, 0)
                                        : new Vector3f(0, 0, 1),
                                new Vector3f());
            normal.normalize();
            Vector3f y = new Vector3f(tangent).negate(),
                    x = y.cross(normal, new Vector3f()).normalize();
            Quaternionf rotation = new Quaternionf().setFromNormalized(new Matrix3f(x, y, normal));
            previousNormal = normal;
            double angle =
                    previousDirection == null
                            ? 0
                            : Math.acos(Math.clamp(previousDirection.dot(direction), -1, 1));
            previousDirection = direction;
            double overlap = .015625 + .225 * Math.tan(Math.min(angle, Math.PI * .8) / 2);
            int selected = state == null ? 0 : i == segments - 1 ? state.tip() : state.model();
            Model model = part.models().get(selected);
            if (!model.group().isEmpty()) {
                String group = model.group();
                double needed = length + overlap;
                Model best = null;
                for (var candidate : part.models())
                    if (candidate.group().equals(group)) {
                        if (best == null
                                || best.length() < needed && candidate.length() > best.length()
                                || candidate.length() >= needed
                                        && candidate.length() < best.length()) best = candidate;
                    }
                if (best != null) model = best;
            }
            Vector3f size =
                    new Vector3f(
                            root.scale().x * model.width(),
                            (float) ((length + overlap) / model.length()),
                            root.scale().z * model.width() * (i % 2 == 0 ? 1 : 1.06f));
            Vector3f pivot = rotation.transform(vec(model.pivot()).mul(size));
            sink.show(
                    keys.segment(i),
                    model,
                    new VisualPose(
                            a.subtract(direction.scale(overlap * .5))
                                    .subtract(pivot.x, pivot.y, pivot.z),
                            rotation,
                            size));
        }
    }

    private Vec3 avoidBody(Instance instance, Vec3 socket, Vec3 point, float partial) {
        for (int depth = 0; depth < 8 && instance.attachment().target() == Target.NODE; depth++) {
            instance = replica.instances().get(instance.attachment().parent());
            if (instance == null) return point;
        }
        if (instance.attachment().target() != Target.ENTITY) return point;
        Entity entity = findEntity.apply(instance.attachment().entity());
        if (entity == null) return point;
        for (Bone bone : new Bone[] {Bone.TORSO, Bone.HEAD}) {
            var frame = NativeBones.get(entity, bone, partial);
            if (frame == null) continue;
            Vec3 difference = point.subtract(frame.position());
            Vector3f local =
                    new Quaternionf(frame.rotation())
                            .conjugate()
                            .transform(
                                    new Vector3f(
                                            (float) difference.x,
                                            (float) difference.y,
                                            (float) difference.z))
                            .div(frame.scale());
            float halfX = bone == Bone.TORSO ? .25f : bone == Bone.HEAD ? .25f : .125f;
            float halfZ = bone == Bone.HEAD ? .25f : .125f;
            float low = bone == Bone.HEAD ? 0 : -.75f, high = bone == Bone.HEAD ? .5f : 0;
            float clearance = .035f;
            if (entity instanceof LivingEntity living
                    && !living.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                    && bone == Bone.TORSO) clearance += .0625f;
            halfX += .14f + clearance;
            halfZ += clearance;
            low -= clearance;
            high += clearance;
            // Keep the cloth on the socket's side of the body, including a frame
            // where backwards motion crosses the whole collision slab.
            Vec3 socketDelta = socket.subtract(frame.position());
            Vector3f localSocket =
                    new Quaternionf(frame.rotation())
                            .conjugate()
                            .transform(
                                    new Vector3f(
                                            (float) socketDelta.x,
                                            (float) socketDelta.y,
                                            (float) socketDelta.z));
            float side = Math.copySign(1, localSocket.z);
            if (local.x <= -halfX
                    || local.x >= halfX
                    || local.z * side >= halfZ
                    || local.y <= low
                    || local.y >= high) continue;
            local.z = halfZ * side;
            frame.rotation().transform(local.mul(frame.scale()));
            point = frame.position().add(local.x, local.y, local.z);
        }
        return point;
    }

    private static Vec3 sample(List<Vec3> points, double t, float sag) {
        double total = 0;
        for (int i = 1; i < points.size(); i++)
            total += points.get(i - 1).distanceTo(points.get(i));
        double remaining = total * t;
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            double length = a.distanceTo(b);
            if (remaining <= length || i == points.size() - 1) {
                var at = a.lerp(b, length < 1e-8 ? 0 : Math.clamp(remaining / length, 0, 1));
                return at.add(0, -Math.sin(Math.PI * t) * sag, 0);
            }
            remaining -= length;
        }
        return points.getLast();
    }
}
