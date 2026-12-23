package dev.expertbridge.paper;

import dev.expertbridge.api.CustomBlocks;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BlockPropertyDataTest {
    @Test
    void persistedPropertiesKeepExactTypesAndAllowMultilineText() {
        Map<String, CustomBlocks.Value> properties = Map.of(
                "enabled", new CustomBlocks.Flag(false),
                "count", new CustomBlocks.IntegerValue(27),
                "rate", new CustomBlocks.DecimalValue(.25),
                "label", new CustomBlocks.Text("first\nвторой"));
        String encoded = BlockPropertyData.encode(properties);
        assertEquals(properties, BlockPropertyData.decode(encoded));
        assertThrows(IllegalArgumentException.class, () -> BlockPropertyData.decode(encoded.substring(0, 8)));
    }
}
