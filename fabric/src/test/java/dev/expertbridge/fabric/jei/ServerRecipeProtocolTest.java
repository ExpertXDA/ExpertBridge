package dev.expertbridge.fabric.jei;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ServerRecipeProtocolTest {
    private static final Gson JSON = new Gson();

    @Test void documentedExampleMatchesThePublicWireRecords() throws Exception {
        Path doc = Path.of("../docs/JEI-CATALOG.md");
        if (!Files.isRegularFile(doc)) doc = Path.of("docs/JEI-CATALOG.md");
        String text = Files.readString(doc).replace("\r\n", "\n");
        String example = text.split("```json\n", 2)[1].split("\n```", 2)[0];
        var payload = JSON.fromJson(example, ServerRecipes.Payload.class);
        assertEquals("bakery", payload.provider());
        assertFalse(payload.open());
        assertTrue(payload.removedVanilla().isEmpty() && payload.replacedItems().isEmpty());
        assertEquals(1, payload.categories().size());
        var category = payload.categories().getFirst();
        assertEquals("Oven", category.title());
        var card = payload.recipes().getFirst();
        assertEquals(category.id(), card.category());
        assertEquals(category.icon(), card.stationIcon());
        assertEquals("bread/rye", card.id());
        assertEquals(3, card.inputs().getFirst().count());
        assertNull(card.inputs().getFirst().variant());
        var output = card.outputs().getFirst();
        var item = JsonParser.parseString(output.icon()).getAsJsonObject();
        assertEquals("minecraft:bread", item.get("id").getAsString());
        assertEquals("bakery:rye", output.variant());
        assertEquals(output.variant(), item.getAsJsonObject("components").get("minecraft:item_model").getAsString());
    }

    @Test void serverOpenActionIsDistinctFromAnEmptyReplacement() {
        var control = JSON.fromJson("""
                {"provider":"studio","open":true}
                """, ServerRecipes.Payload.class);
        var clear = JSON.fromJson("""
                {"provider":"studio","categories":[],"recipes":[],"removedVanilla":[],"replacedItems":[]}
                """, ServerRecipes.Payload.class);
        assertTrue(control.open());
        assertEquals(clear.provider(), control.provider());
        assertNull(control.recipes());
        assertFalse(clear.open());
        assertTrue(clear.categories().isEmpty() && clear.recipes().isEmpty());
    }
}
