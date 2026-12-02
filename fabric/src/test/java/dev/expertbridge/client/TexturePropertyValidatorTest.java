package dev.expertbridge.client;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TexturePropertyValidatorTest {
    private static final UUID OWNER = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final String HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String SIGNATURE = Base64.getEncoder().encodeToString(new byte[]{1,2,3});

    private static String encode(String json) {
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String property(UUID owner, String url) {
        var json = "{\"profileId\":\"" + owner.toString().replace("-", "")
                + "\",\"profileName\":\"player\",\"textures\":{\"SKIN\":{\"url\":\""
                + url + "\"}}}";
        return encode(json);
    }

    @Test void acceptsBoundOfficialPropertyForSecureLookup() {
        var result = TexturePropertyValidator.validate(
                OWNER, property(OWNER, "https://textures.minecraft.net/texture/" + HASH),
                SIGNATURE, null);
        assertTrue(result.isPresent());
        assertFalse(result.orElseThrow().authenticated());
        assertTrue(result.orElseThrow().property().hasSignature());
    }

    @Test void rejectsNonHttpsAndNonMojangDestinations() {
        for (var url : List.of(
                "http://textures.minecraft.net/texture/" + HASH,
                "https://127.0.0.1/texture/" + HASH,
                "https://textures.minecraft.net.example/texture/" + HASH,
                "https://textures.minecraft.net/texture/" + HASH + "?redirect=1"))
            assertTrue(TexturePropertyValidator.validate(
                    OWNER, property(OWNER, url), SIGNATURE, null).isEmpty(), url);
        var mixed = encode("{\"profileId\":\"" + OWNER.toString().replace("-", "")
                + "\",\"textures\":{\"SKIN\":{\"url\":\"https://textures.minecraft.net/texture/"
                + HASH + "\"},\"CAPE\":{\"url\":\"https://127.0.0.1/cape\"}}}");
        assertTrue(TexturePropertyValidator.validate(OWNER, mixed, SIGNATURE, null).isEmpty());
    }

    @Test void rejectsMismatchedIdentityAndUnsignedProperties() {
        var official = "https://textures.minecraft.net/texture/" + HASH;
        assertTrue(TexturePropertyValidator.validate(
                OWNER, property(UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"), official),
                SIGNATURE, null).isEmpty());
        assertTrue(TexturePropertyValidator.validate(
                OWNER, property(OWNER, official), "", null).isEmpty());
        assertTrue(TexturePropertyValidator.validate(
                OWNER, property(OWNER, official) + "=", SIGNATURE, null).isEmpty());
    }

    @Test void reusesOnlyTheExactAuthenticatedProperty() {
        var value = property(OWNER, "https://textures.minecraft.net/texture/" + HASH);
        var existing = new Property("textures", value, null);
        var profile = new GameProfile(
                OWNER, "player", new PropertyMap(ImmutableMultimap.of("textures", existing)));
        var exact = TexturePropertyValidator.validate(OWNER, value, "", profile);
        assertTrue(exact.isPresent());
        assertTrue(exact.orElseThrow().authenticated());
        var changed = property(OWNER, "https://textures.minecraft.net/texture/" + "f".repeat(64));
        assertTrue(TexturePropertyValidator.validate(OWNER, changed, "", profile).isEmpty());
        var wrongProfile = new GameProfile(
                UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"), "player",
                new PropertyMap(ImmutableMultimap.of("textures", existing)));
        assertTrue(TexturePropertyValidator.validate(OWNER, value, "", wrongProfile).isEmpty());
    }
}
