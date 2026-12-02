package dev.expertbridge.examples;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;

import java.util.*;

/** Independent consumer: requires only ExpertBridge API and vanilla client resources. */
public final class MobAttachmentExample {
    public static final ActionId ASSET = new ActionId("bridgeexamples:mob");

    public static void register(Visuals visuals) {
        visuals.register(
                new Asset(
                        ASSET,
                        List.of(
                                new Part(
                                        "model",
                                        "",
                                        Bone.INHERIT,
                                        Kind.MODEL,
                                        new Transform(
                                                new Vec(0, .3, 0),
                                                Rotation.IDENTITY,
                                                new Vec(.4, .4, .4)),
                                        List.of(new Model("minecraft:diamond_block", 1, Vec.ZERO)),
                                        1,
                                        View.ALWAYS,
                                        0,
                                        0))));
    }

    public static UUID show(Visuals visuals, UUID viewer, String dimension, UUID entity) {
        UUID id = UUID.randomUUID();
        if (!visuals.put(
                viewer,
                new Instance(
                        id,
                        1,
                        ASSET,
                        Attachment.entity(dimension, entity, Bone.TORSO, Vec.ZERO),
                        Transform.IDENTITY,
                        List.of())))
            throw new IllegalStateException("Visual capability or budget unavailable");
        return id;
    }
}
