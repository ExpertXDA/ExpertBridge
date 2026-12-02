package dev.expertbridge.examples;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;

import java.util.*;

/** Independent world-space consumer; moving the viewer does not move the marker. */
public final class WorldAnchorExample {
    public static final ActionId ASSET = new ActionId("bridgeexamples:world");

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
                                        Transform.IDENTITY,
                                        List.of(new Model("minecraft:amethyst_block", 1, Vec.ZERO)),
                                        1,
                                        View.ALWAYS,
                                        0,
                                        0))));
    }

    public static UUID show(Visuals visuals, UUID viewer, String dimension, Vec position) {
        UUID id = UUID.randomUUID();
        if (!visuals.put(
                viewer,
                new Instance(
                        id,
                        1,
                        ASSET,
                        Attachment.world(dimension, position),
                        Transform.IDENTITY,
                        List.of())))
            throw new IllegalStateException("Visual capability or budget unavailable");
        return id;
    }
}
