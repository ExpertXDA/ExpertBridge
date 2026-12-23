package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomBlocks;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Bounded, registry-independent description of a model assigned to a single physical block. */
public final class BlockModelCodec {
    private static final int STATIC = 1, ANIMATED = 2, STATIC_DETAILS = 3, ANIMATED_DETAILS = 4;

    private BlockModelCodec() {}

    public record Presentation(String carrier, CustomBlocks.Model model, long animationStart) {
        public Presentation(String carrier, CustomBlocks.Model model) { this(carrier, model, 0); }

        public Presentation {
            if (carrier.isEmpty() || carrier.length() > 512 || carrier.indexOf('\n') >= 0 || carrier.indexOf('\r') >= 0)
                throw new IllegalArgumentException("Invalid physical block state");
            Objects.requireNonNull(model);
            if (animationStart < -60_000 || model.animation().isEmpty() && animationStart != 0)
                throw new IllegalArgumentException("Invalid block animation start");
        }
    }

    public static WorldVisuals.DisplayTemplate encode(Presentation presentation) {
        return encode(presentation, presentation.model().animation().isPresent(), true);
    }

    public static WorldVisuals.DisplayTemplate encodeStatic(Presentation presentation) {
        return encode(presentation, false, false);
    }

    static boolean animated(WorldVisuals.DisplayTemplate template) {
        if (template.kind() != WorldVisuals.DisplayKind.CUSTOM_BLOCK) return false;
        byte[] bytes = template.metadata();
        return bytes.length > 0 && (bytes[0] == ANIMATED || bytes[0] == ANIMATED_DETAILS);
    }

    static boolean detailed(WorldVisuals.DisplayTemplate template) {
        if (template.kind() != WorldVisuals.DisplayKind.CUSTOM_BLOCK) return false;
        byte[] bytes = template.metadata();
        return bytes.length > 0 && (bytes[0] == STATIC_DETAILS || bytes[0] == ANIMATED_DETAILS);
    }

    public static WorldVisuals.DisplayTemplate encode(Presentation presentation, boolean allowAnimation, boolean allowDetails) {
        var bytes = new ByteArrayOutputStream();
        var model = presentation.model();
        boolean animated = allowAnimation && model.animation().isPresent();
        boolean detailed = allowDetails && !model.details().isEmpty();
        try (var output = new DataOutputStream(bytes)) {
            int version = animated ? ANIMATED : STATIC;
            if (detailed) version = animated ? ANIMATED_DETAILS : STATIC_DETAILS;
            output.writeByte(version);
            output.writeUTF(presentation.carrier());
            output.writeUTF(model.itemModel().value());
            output.writeBoolean(model.replaceCarrier());
            writeTransform(output, model.transform());
            if (animated) {
                var animation = model.animation().orElseThrow();
                output.writeLong(presentation.animationStart());
                output.writeBoolean(animation.loop());
                output.writeByte(animation.frames().size());
                for (var frame : animation.frames()) {
                    output.writeShort(frame.millis());
                    writeTransform(output, frame.transform());
                }
            }
            if (detailed) {
                output.writeByte(model.details().size());
                for (var detail : model.details()) {
                    output.writeShort(detail.fromDistance());
                    output.writeUTF(detail.itemModel().value());
                }
            }
        } catch (IOException error) {
            throw new IllegalArgumentException("Could not encode block model", error);
        }
        return new WorldVisuals.DisplayTemplate(WorldVisuals.DisplayKind.CUSTOM_BLOCK, bytes.toByteArray());
    }

    public static Presentation decode(byte[] bytes) {
        if (bytes.length > 3072) throw new IllegalArgumentException("Block model packet exceeds bounds");
        try (var input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int version = input.readUnsignedByte();
            if (version < STATIC || version > ANIMATED_DETAILS)
                throw new IllegalArgumentException("Unknown block model version");
            var carrier = input.readUTF();
            var id = new ActionId(input.readUTF());
            boolean replace = input.readBoolean();
            var transform = readTransform(input);
            var animation = Optional.<CustomBlocks.Animation>empty();
            long start = 0;
            if (version == ANIMATED || version == ANIMATED_DETAILS) {
                start = input.readLong();
                boolean loop = input.readBoolean();
                int count = input.readUnsignedByte();
                if (count < 2 || count > 16) throw new IllegalArgumentException("Block animation frame limit");
                var frames = new ArrayList<Visuals.Keyframe>(count);
                for (int i = 0; i < count; i++)
                    frames.add(new Visuals.Keyframe(input.readUnsignedShort(), readTransform(input)));
                animation = Optional.of(new CustomBlocks.Animation(frames, loop));
            }
            List<CustomBlocks.Detail> details = List.of();
            if (version == STATIC_DETAILS || version == ANIMATED_DETAILS) {
                int count = input.readUnsignedByte();
                if (count < 1 || count > CustomBlocks.Model.MAX_DETAILS)
                    throw new IllegalArgumentException("Block model detail limit");
                var tiers = new ArrayList<CustomBlocks.Detail>(count);
                for (int i = 0; i < count; i++) tiers.add(new CustomBlocks.Detail(input.readUnsignedShort(), new ActionId(input.readUTF())));
                details = tiers;
            }
            if (input.available() != 0) throw new IllegalArgumentException("Trailing block model bytes");
            return new Presentation(carrier, new CustomBlocks.Model(id, transform, replace, animation, details), start);
        } catch (IOException error) {
            throw new IllegalArgumentException("Invalid block model packet", error);
        }
    }

    private static Visuals.Transform readTransform(DataInputStream input) throws IOException {
        var position = read(input);
        var rotation = new Visuals.Rotation(input.readFloat(), input.readFloat(), input.readFloat(), input.readFloat());
        return new Visuals.Transform(position, rotation, read(input));
    }

    private static void writeTransform(DataOutputStream output, Visuals.Transform transform) throws IOException {
        write(output, transform.position());
        var rotation = transform.rotation();
        output.writeFloat(rotation.x());
        output.writeFloat(rotation.y());
        output.writeFloat(rotation.z());
        output.writeFloat(rotation.w());
        write(output, transform.scale());
    }

    private static Visuals.Vec read(DataInputStream input) throws IOException {
        return new Visuals.Vec(input.readDouble(), input.readDouble(), input.readDouble());
    }

    private static void write(DataOutputStream output, Visuals.Vec value) throws IOException {
        output.writeDouble(value.x());
        output.writeDouble(value.y());
        output.writeDouble(value.z());
    }
}
