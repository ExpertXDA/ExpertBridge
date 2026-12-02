package dev.expertbridge.client;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientAudioBankStreamingTest {
    @Test void normalizesStringAndObjectSoundsToLazyStreams() {
        var definition = JsonParser.parseString("""
                {"replace":true,"sounds":["demo:first",{"name":"demo:second","volume":0.5,"stream":false,"preload":true}]}
                """);
        var normalized = ClientAudioBank.streamingDefinition(definition);
        assertTrue(normalized.get("replace").getAsBoolean());
        var sounds = normalized.getAsJsonArray("sounds");
        assertEquals("demo:first", sounds.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("demo:second", sounds.get(1).getAsJsonObject().get("name").getAsString());
        assertEquals(0.5, sounds.get(1).getAsJsonObject().get("volume").getAsDouble());
        for (var sound : sounds) {
            assertTrue(sound.getAsJsonObject().get("stream").getAsBoolean());
            assertFalse(sound.getAsJsonObject().get("preload").getAsBoolean());
        }
    }
}
