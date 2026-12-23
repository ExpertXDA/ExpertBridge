package dev.expertbridge.contentdemo;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomMobs;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import java.util.List;
import java.util.Map;

final class DemoWorldModels {
    private DemoWorldModels() {}

    static void registerMob(Visuals visuals, CustomMobs.Owner owner, ActionId asset, ActionId type) {
        visuals.register(new Visuals.Asset(asset, List.of(
                part("chassis", "minecraft:waxed_oxidized_cut_copper", 0, .89, 0, 1.44, 1.26, 1.04),
                part("neck", "minecraft:cut_copper", 0, 1.2, 0, .68, .46, .71),
                part("crest", "minecraft:sea_lantern", 0, 1.42, -.03, .86, .71, .72),
                part("left_probe", "minecraft:cut_copper", -.49, .9, -.03, .63, 1.16, .6),
                part("right_probe", "minecraft:cut_copper", .49, .9, -.03, .63, 1.16, .6),
                part("left_boot", "minecraft:polished_deepslate", -.22, .31, 0, .55, 1.17, .7),
                part("right_boot", "minecraft:polished_deepslate", .22, .31, 0, .55, 1.17, .7))));
        var idle = new CustomMobs.Clip(Map.of("crest", List.of(
                new Visuals.Keyframe(0, pose(0, 0, 0, 1)),
                new Visuals.Keyframe(620, pose(0, .08, 0, 1)),
                new Visuals.Keyframe(1240, pose(0, 0, 0, 1)))), true, 1);
        var salute = new CustomMobs.Clip(Map.of(
                "left_probe", hinge(-1, 960), "right_probe", hinge(1, 960)), false, 8);
        var walk = new CustomMobs.Clip(Map.of(
                "left_boot", stride(-1), "right_boot", stride(1)), true, 2);
        var clips = Map.of("idle", idle, "salute", salute, "walk", walk);
        var motions = Map.of(CustomMobs.Motion.IDLE, "idle", CustomMobs.Motion.WALK, "walk",
                CustomMobs.Motion.RUN, "walk", CustomMobs.Motion.ATTACK, "salute");
        owner.register(new CustomMobs.Definition(type, 1, "minecraft:husk", Map.of(
                "mini", variant(asset, .62, clips, motions),
                "standard", variant(asset, 1, clips, motions),
                "elite", variant(asset, 1.45, clips, motions))));
    }

    static Visuals.Part part(String name, String material, double x, double y, double z, double a, double b, double c) {
        var transform = new Visuals.Transform(new Visuals.Vec(x, y, z), Visuals.Rotation.IDENTITY, new Visuals.Vec(a, b, c));
        return new Visuals.Part(name, "", Visuals.Bone.BODY_ROOT, Visuals.Kind.MODEL, transform,
                List.of(new Visuals.Model(material, 1, Visuals.Vec.ZERO)), 1, Visuals.View.THIRD_PERSON, 0, 0);
    }

    static Visuals.Transform pose(double x, double y, double z, double scale) {
        return new Visuals.Transform(new Visuals.Vec(x, y, z), Visuals.Rotation.IDENTITY,
                new Visuals.Vec(scale, scale, scale));
    }

    private static CustomMobs.Variant variant(ActionId asset, double size, Map<String, CustomMobs.Clip> clips,
            Map<CustomMobs.Motion, String> motions) {
        return new CustomMobs.Variant(asset, size, Visuals.Transform.IDENTITY, List.of(),
                CustomMobs.Body.REPLACE, clips, motions);
    }

    private static List<Visuals.Keyframe> hinge(int direction, int duration) {
        double halfAngle = direction * Math.PI / 5;
        var raised = new Visuals.Transform(new Visuals.Vec(.11 * direction, .14, 0),
                new Visuals.Rotation(0, 0, (float) Math.sin(halfAngle), (float) Math.cos(halfAngle)), Visuals.Vec.ONE);
        return List.of(new Visuals.Keyframe(0, Visuals.Transform.IDENTITY),
                new Visuals.Keyframe(duration / 2, raised), new Visuals.Keyframe(duration, Visuals.Transform.IDENTITY));
    }

    private static List<Visuals.Keyframe> stride(int direction) {
        return List.of(new Visuals.Keyframe(0, pose(0, 0, .12 * direction, 1)),
                new Visuals.Keyframe(250, pose(0, .08, -.12 * direction, 1)),
                new Visuals.Keyframe(500, pose(0, 0, .12 * direction, 1)));
    }

    static WorldVisuals.Program bolt(ActionId id, WorldVisuals.DisplayTemplate palette) {
        var time = WorldVisuals.Term.operation(WorldVisuals.Op.TIME);
        var index = WorldVisuals.Term.operation(WorldVisuals.Op.INDEX);
        var multiply = WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY);
        var subtract = WorldVisuals.Term.operation(WorldVisuals.Op.SUBTRACT);
        var position = new WorldVisuals.Point(new WorldVisuals.Expr(List.of(
                time, WorldVisuals.Term.constant(6.6), multiply, index, WorldVisuals.Term.constant(.16), multiply, subtract)),
                WorldVisuals.Expr.constant(0), WorldVisuals.Expr.constant(0));
        var pose = new WorldVisuals.Pose(WorldVisuals.Point.fixed(0, 0, 0), WorldVisuals.Quaternion.identity(),
                WorldVisuals.Point.fixed(.27, .27, .27), WorldVisuals.Quaternion.identity());
        return new WorldVisuals.Program(id, List.of(), List.of(palette), List.of(
                new WorldVisuals.DisplayEmitter(7, WorldVisuals.Expr.constant(1), WorldVisuals.Expr.constant(0), position, pose, 1)));
    }
}
