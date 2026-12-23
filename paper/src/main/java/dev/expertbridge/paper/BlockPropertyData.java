package dev.expertbridge.paper;

import dev.expertbridge.api.CustomBlocks.*;
import dev.expertbridge.api.Visuals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

final class BlockPropertyData {
    private BlockPropertyData() {}

    static String encode(Map<String, Value> values) {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeByte(values.size());
            for (var entry : new TreeMap<>(values).entrySet()) {
                out.writeUTF(entry.getKey());
                switch (entry.getValue()) {
                    case Flag flag -> { out.writeByte(0); out.writeBoolean(flag.value()); }
                    case IntegerValue number -> { out.writeByte(1); out.writeInt(number.value()); }
                    case DecimalValue number -> { out.writeByte(2); out.writeDouble(number.value()); }
                    case Text text -> { out.writeByte(3); out.writeUTF(text.value()); }
                }
            }
        } catch (IOException failure) {
            throw new IllegalArgumentException("Could not encode block properties", failure);
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    static Map<String, Value> decode(String value) {
        if (value.length() > 20_000) throw new IllegalArgumentException("Block property storage exceeds bounds");
        var values = new TreeMap<String, Value>();
        try (var in = new DataInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(value)))) {
            int size = in.readUnsignedByte();
            if (size > 32) throw new IllegalArgumentException("Too many stored block properties");
            for (int i = 0; i < size; i++) {
                String key = in.readUTF();
                Visuals.key(key);
                Value property = switch (in.readUnsignedByte()) {
                    case 0 -> new Flag(in.readBoolean());
                    case 1 -> new IntegerValue(in.readInt());
                    case 2 -> new DecimalValue(in.readDouble());
                    case 3 -> new Text(in.readUTF());
                    default -> throw new IllegalArgumentException("Unknown stored block property type");
                };
                if (values.put(key, property) != null) throw new IllegalArgumentException("Duplicate block property");
            }
            if (in.available() != 0) throw new IllegalArgumentException("Trailing block property bytes");
        } catch (IOException failure) {
            throw new IllegalArgumentException("Invalid stored block properties", failure);
        }
        return Map.copyOf(values);
    }
}
