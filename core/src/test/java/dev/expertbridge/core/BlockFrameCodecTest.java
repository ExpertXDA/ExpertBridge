package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomBlocks;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import dev.expertbridge.api.WorldVisuals.Display;
import dev.expertbridge.api.WorldVisuals.DisplayKind;
import dev.expertbridge.api.WorldVisuals.DisplayTemplate;
import dev.expertbridge.api.WorldVisuals.Frame;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class BlockFrameCodecTest {
    private static final UUID VIEWER = UUID.randomUUID();
    private static final String DIMENSION = "minecraft:overworld";

    @Test void paletteKeepsModelsAndStateAndSharesIdenticalTemplates() {
        var plain = model("minecraft:smooth_stone", "minecraft:magenta_concrete");
        var other = model("minecraft:polished_andesite", "minecraft:cyan_concrete");
        var displays = new ArrayList<Display>();
        for (int i = 1; i <= 192; i++) {
            var source = i % 2 == 0 ? other : plain;
            displays.add(display(i, new DisplayTemplate(source.kind(), source.metadata())));
        }
        var frame = frame(displays, List.of(UUID.randomUUID()));
        var compact = BlockFrameCodec.encode(frame);
        var decoded = (Frame) new WorldAssembly().accept(WorldWire.blockFrameFragments(1, frame).getFirst(), 0).value();

        assertTrue(compact.length * 3 < WorldCodec.encode(frame).length);
        assertArrayEquals(WorldCodec.encode(frame), WorldCodec.encode(decoded));
        assertSame(decoded.displays().get(0).template(), decoded.displays().get(2).template());
        assertNotSame(decoded.displays().get(0).template(), decoded.displays().get(1).template());
    }

    @Test void validatesPaletteReferencesAndExpandedBudget() {
        var template = new DisplayTemplate(DisplayKind.CUSTOM_BLOCK, new byte[3000]);
        var frame = frame(List.of(display(1, template)), List.of());
        var compact = BlockFrameCodec.encode(frame);
        var badIndex = compact.clone();
        badIndex[badIndex.length - 1] = 1;
        assertThrows(IllegalArgumentException.class, () -> BlockFrameCodec.decode(badIndex));
        assertThrows(IllegalArgumentException.class, () -> BlockFrameCodec.decode(Arrays.copyOf(compact, compact.length - 1)));

        int extra = 99, rowBytes = 30;
        var expanded = Arrays.copyOf(compact, compact.length + extra * rowBytes);
        var bytes = ByteBuffer.wrap(expanded);
        bytes.putShort(41 + DIMENSION.length(), (short) 100);
        for (int i = 0; i < extra; i++) {
            int row = compact.length + i * rowBytes;
            System.arraycopy(compact, compact.length - rowBytes, expanded, row, rowBytes);
            bytes.putLong(row + Long.BYTES, i + 2);
        }
        var rejected = assertThrows(IllegalArgumentException.class, () -> BlockFrameCodec.decode(expanded));
        assertEquals("Expanded block frame byte limit", rejected.getMessage());
    }

    @Test void onlyNegotiatedEpochUsesPaletteAndMixedFramesUseLegacyEncoding() {
        var received = new ArrayList<WorldWire.Envelope>();
        var service = new ServerWorldVisuals(id -> true,
                (id, payload) -> received.add(WorldWire.decode(assertInstanceOf(Wire.WorldData.class, Wire.decode(payload)).payload())),
                () -> 1000L);
        service.negotiate(VIEWER, 1, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        service.negotiate(VIEWER, 1, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        service.negotiate(VIEWER, 2, WorldVisuals.VERSION, WorldWire.BLOCK_FRAME_PALETTE);
        var physicallyCentred = display(1, model("minecraft:stone", "minecraft:cyan_concrete"));

        assertTrue(service.submit(VIEWER, frame(List.of(physicallyCentred), List.of())));
        service.tick();
        assertFalse(BlockFrameCodec.encoded(payload(received.getLast())));

        service.negotiate(VIEWER, 1, WorldVisuals.VERSION, WorldWire.BLOCK_FRAME_PALETTE);
        service.negotiate(VIEWER, 1, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        assertTrue(service.submit(VIEWER, frame(List.of(physicallyCentred), List.of())));
        service.tick();
        assertTrue(BlockFrameCodec.encoded(payload(received.getLast())));

        var nonBlock = display(2, new DisplayTemplate(DisplayKind.ITEM, new byte[]{1}));
        assertTrue(service.submit(VIEWER, frame(List.of(physicallyCentred, nonBlock), List.of())));
        service.tick();
        assertFalse(BlockFrameCodec.encoded(payload(received.getLast())));
    }

    @Test void residentBlocksSurviveClockStallUntilClearWhileMixedFramesExpire() {
        var clock = new AtomicLong(1000);
        var received = new ArrayList<WorldWire.Message>();
        var service = new ServerWorldVisuals(id -> true,
                (id, payload) -> received.add(WorldWire.decode(assertInstanceOf(Wire.WorldData.class,
                        Wire.decode(payload)).payload()).message()), clock::get);
        service.negotiate(VIEWER, 1, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        service.negotiate(VIEWER, 1, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        service.negotiate(VIEWER, 1, WorldVisuals.VERSION, WorldWire.BLOCK_MODEL_RESIDENCY);
        var model = display(1, model("minecraft:stone", "minecraft:cyan_concrete"));
        var blockFrame = frame(List.of(model), List.of());
        var mixedFrame = frame(List.of(model, display(2, new DisplayTemplate(DisplayKind.ITEM, new byte[]{1}))), List.of());
        assertTrue(service.submit(VIEWER, blockFrame));
        assertTrue(service.submit(VIEWER, mixedFrame));
        service.tick();
        clock.addAndGet(20000);
        service.tick();
        assertTrue(received.contains(new WorldWire.Clear(mixedFrame.scope())));
        assertFalse(received.contains(new WorldWire.Clear(blockFrame.scope())));
        service.clear(VIEWER, blockFrame.scope());
        assertTrue(received.contains(new WorldWire.Clear(blockFrame.scope())));
    }

    private static Frame frame(List<Display> displays, List<UUID> removals) {
        return new Frame(UUID.randomUUID(), 2, 53, DIMENSION, true, List.of(), displays, removals, 5000);
    }

    private static Display display(int id, DisplayTemplate template) {
        return new Display(new UUID(0, id), template, new Visuals.Vec(-.5, 65.5, id + .5), 0, 0, false);
    }

    private static DisplayTemplate model(String carrier, String item) {
        var model = new CustomBlocks.Model(new ActionId(item), Visuals.Transform.IDENTITY, true);
        return BlockModelCodec.encodeStatic(new BlockModelCodec.Presentation(carrier, model));
    }

    private static byte[] payload(WorldWire.Envelope envelope) {
        return assertInstanceOf(WorldWire.Fragment.class, envelope.message()).bytes();
    }
}
