package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomBlocks;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class ContentPresentationProtocolTest {
    @Test
    void mobBodyRequiresNewVisualCapabilityWithoutChangingLegacyAttachments() {
        var viewer = UUID.randomUUID();
        var asset = new ActionId("demo:mob");
        var visual = UUID.randomUUID();
        var actor = UUID.randomUUID();
        var visuals = new ServerVisuals(id -> true, (id, bytes) -> {}, () -> 2000L);
        visuals.register(new Visuals.Asset(asset, List.of(new Visuals.Part(
                "body", "", Visuals.Bone.INHERIT, Visuals.Kind.MODEL, Visuals.Transform.IDENTITY,
                List.of(new Visuals.Model("minecraft:stone", 1, Visuals.Vec.ZERO)),
                1, Visuals.View.ALWAYS, 0, 0))));
        var replace = new Visuals.Instance(visual, 1, asset,
                Visuals.Attachment.entity("minecraft:overworld", actor, Visuals.Bone.MOB_BODY, Visuals.Vec.ZERO),
                Visuals.Transform.IDENTITY, List.of());
        var legacy = new Visuals.Instance(visual, 1, asset,
                Visuals.Attachment.entity("minecraft:overworld", actor, Visuals.Bone.BODY_ROOT, Visuals.Vec.ZERO),
                Visuals.Transform.IDENTITY, List.of());
        visuals.negotiate(viewer, 3, 19);
        assertFalse(visuals.put(viewer, replace));
        assertTrue(visuals.put(viewer, legacy));
        visuals.negotiate(viewer, 3, 20);
        assertTrue(visuals.put(viewer, replace));
        var packet = new VisualWire.Frame(3, 1, 2000, new VisualWire.Put(replace));
        byte[] encoded = VisualWire.encode(packet);
        assertEquals(packet, VisualWire.decode(encoded));
        encoded[0] = 19;
        assertThrows(IllegalArgumentException.class, () -> VisualWire.decode(encoded));
    }

    @Test
    void blockModelPatchRoundTripsAndRequiresAnEpochScopedWorldFeature() {
        var output = new ArrayList<byte[]>();
        var service = new ServerWorldVisuals(id -> true, (id, bytes) -> output.add(bytes), () -> 1000L);
        var viewer = UUID.randomUUID();
        var scope = UUID.randomUUID();
        var presentation = new BlockModelCodec.Presentation("minecraft:oak_stairs[facing=west,half=top]",
                new CustomBlocks.Model(new ActionId("demo:charged"), Visuals.Transform.IDENTITY, true));
        var display = new WorldVisuals.Display(UUID.randomUUID(), BlockModelCodec.encode(presentation),
                new Visuals.Vec(-.5, 50.5, 130.5), 0, 0, false);
        var frame = new WorldVisuals.Frame(scope, 1, 2, "minecraft:overworld", true,
                List.of(), List.of(display), List.of(), 5000);
        var decoded = (WorldVisuals.Frame) WorldCodec.decode(WorldCodec.encode(frame));
        assertEquals(presentation, BlockModelCodec.decode(decoded.displays().getFirst().template().metadata()));
        assertThrows(IllegalArgumentException.class, () -> new WorldVisuals.Display(
                display.id(), display.template(), Visuals.Vec.ZERO, 0, 0, false));
        service.negotiate(viewer, 1, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        assertFalse(service.submit(viewer, frame));
        service.negotiate(viewer, 2, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        assertFalse(service.submit(viewer, frame));
        service.negotiate(viewer, 1, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        assertTrue(service.submit(viewer, frame));
        service.tick();
        assertFalse(output.isEmpty());
    }

    @Test
    void distanceModelsRequireTheirOwnFeatureAndKeepTheBasePresentation() {
        var viewer = UUID.randomUUID();
        var scope = UUID.randomUUID();
        var service = new ServerWorldVisuals(id -> true, (id, bytes) -> {}, () -> 1000L);
        var id = new ActionId("demo:rotor");
        var transform = Visuals.Transform.IDENTITY;
        var clip = new CustomBlocks.Animation(List.of(new Visuals.Keyframe(0, transform),
                new Visuals.Keyframe(1000, transform)), true);
        var details = List.of(new CustomBlocks.Detail(16, new ActionId("demo:rotor_simple")),
                new CustomBlocks.Detail(48, new ActionId("demo:rotor_distant")));
        var model = new CustomBlocks.Model(id, transform, true, Optional.of(clip), details);
        var presentation = new BlockModelCodec.Presentation("minecraft:smooth_stone", model, 500);
        var full = BlockModelCodec.encode(presentation);
        var old = BlockModelCodec.encode(presentation, true, false);
        var staticDetail = BlockModelCodec.encode(presentation, false, true);
        assertEquals(presentation, BlockModelCodec.decode(full.metadata()));
        assertEquals(new CustomBlocks.Model(id, transform, true, Optional.of(clip)), BlockModelCodec.decode(old.metadata()).model());
        assertEquals(new CustomBlocks.Model(id, transform, true, Optional.empty(), details),
                BlockModelCodec.decode(staticDetail.metadata()).model());
        assertThrows(IllegalArgumentException.class,
                () -> new CustomBlocks.Model(id, transform, true, Optional.empty(), details.reversed()));

        var display = new WorldVisuals.Display(UUID.randomUUID(), full, new Visuals.Vec(.5, 65.5, .5), 0, 0, false);
        var frame = new WorldVisuals.Frame(scope, 1, 1, "minecraft:overworld", true, List.of(),
                List.of(display), List.of(), 5000);
        service.negotiate(viewer, 3, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        service.negotiate(viewer, 3, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        service.negotiate(viewer, 3, WorldVisuals.VERSION, WorldWire.BLOCK_ANIMATIONS);
        service.negotiate(viewer, 2, WorldVisuals.VERSION, WorldWire.BLOCK_DETAILS);
        assertFalse(service.submit(viewer, frame));
        service.negotiate(viewer, 3, WorldVisuals.VERSION, WorldWire.BLOCK_DETAILS);
        assertTrue(service.submit(viewer, frame));
    }

    @Test
    void animatedBlockHasAnIndependentNegotiationAndAStaticFallback() {
        var viewer = UUID.randomUUID();
        var scope = UUID.randomUUID();
        var displayId = UUID.randomUUID();
        var position = new Visuals.Vec(.5, 65.5, .5);
        var modelId = new ActionId("demo:rotor");
        var transform = Visuals.Transform.IDENTITY;
        var moved = new Visuals.Transform(new Visuals.Vec(.525, 0, -.75), Visuals.Rotation.IDENTITY, Visuals.Vec.ONE);
        var clip = new CustomBlocks.Animation(List.of(new Visuals.Keyframe(0, transform),
                new Visuals.Keyframe(60_000, moved)), false);
        var animated = new BlockModelCodec.Presentation("minecraft:smooth_stone",
                new CustomBlocks.Model(modelId, transform, true, Optional.of(clip)), -27);
        var encoded = BlockModelCodec.encode(animated);
        var fallback = BlockModelCodec.encodeStatic(animated);
        assertEquals(animated, BlockModelCodec.decode(encoded.metadata()));
        assertEquals(new CustomBlocks.Model(modelId, transform, true), BlockModelCodec.decode(fallback.metadata()).model());
        assertThrows(IllegalArgumentException.class, () -> BlockModelCodec.decode(
                java.util.Arrays.copyOf(encoded.metadata(), encoded.metadata().length - 1)));

        var messages = new ArrayList<WorldWire.Message>();
        var service = new ServerWorldVisuals(id -> true, (id, bytes) -> {
            var packet = (Wire.WorldData) Wire.decode(bytes);
            messages.add(WorldWire.decode(packet.payload()).message());
        }, () -> 1000L);
        var current = new WorldVisuals.Frame(scope, 1, 1, "minecraft:overworld", true, List.of(),
                List.of(new WorldVisuals.Display(displayId, encoded, position, 0, 0, false)), List.of(), 5000);
        var legacy = new WorldVisuals.Frame(scope, 1, 1, "minecraft:overworld", true, List.of(),
                List.of(new WorldVisuals.Display(displayId, fallback, position, 0, 0, false)), List.of(), 5000);
        service.negotiate(viewer, 3, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        service.negotiate(viewer, 3, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        service.negotiate(viewer, 2, WorldVisuals.VERSION, WorldWire.BLOCK_ANIMATIONS);
        assertFalse(service.submit(viewer, current));
        assertTrue(service.submit(viewer, legacy));
        service.tick();
        assertTrue(messages.stream().noneMatch(WorldWire.Clock.class::isInstance));
        service.negotiate(viewer, 3, WorldVisuals.VERSION, WorldWire.BLOCK_ANIMATIONS);
        assertTrue(service.submit(viewer, current));
        service.tick();
        assertTrue(messages.stream().anyMatch(WorldWire.Clock.class::isInstance));
        service.clear(viewer, scope);
        messages.clear();
        for (int i = 0; i < 10; i++) service.tick();
        assertTrue(messages.stream().noneMatch(WorldWire.Clock.class::isInstance));
        service.negotiate(viewer, 4, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        service.negotiate(viewer, 4, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        assertFalse(service.submit(viewer, current));
    }

    @Test
    void maximumClipsFitInAHalfChunkLayerSnapshot() {
        var clip = new CustomBlocks.Animation(IntStream.range(0, 16)
                .mapToObj(index -> new Visuals.Keyframe(index * 100, Visuals.Transform.IDENTITY)).toList(), true);
        var template = BlockModelCodec.encode(new BlockModelCodec.Presentation("minecraft:" + "a".repeat(502),
                new CustomBlocks.Model(new ActionId("demo:" + "b".repeat(123)), Visuals.Transform.IDENTITY,
                        true, Optional.of(clip)), 1700));
        var displays = IntStream.range(0, 128).mapToObj(index -> new WorldVisuals.Display(UUID.randomUUID(), template,
                new Visuals.Vec(index / 16 + .5, 65.5, index % 16 + .5), 0, 0, false)).toList();
        var frame = new WorldVisuals.Frame(UUID.randomUUID(), 1, 1, "minecraft:overworld", true,
                List.of(), displays, List.of(), 5000);
        assertEquals(displays.size(), ((WorldVisuals.Frame) WorldCodec.decode(WorldCodec.encode(frame))).displays().size());
    }
}
