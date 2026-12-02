package dev.expertbridge.client;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Validates server-provided profile texture properties before native skin resolution. */
final class TexturePropertyValidator {
    private static final Pattern TEXTURE_URL = Pattern.compile(
            "https://textures\\.minecraft\\.net/texture/[a-fA-F0-9]{32,128}");

    record Validated(Property property, boolean authenticated) {}

    private TexturePropertyValidator() {}

    static Optional<Validated> validate(
            UUID owner, String value, String signature, GameProfile authenticatedProfile) {
        if (value.isEmpty() || !canonicalBase64(value)
                || !signature.isEmpty() && !canonicalBase64(signature))
            return Optional.empty();
        try {
            var bytes = Base64.getDecoder().decode(value);
            var json = JsonParser.parseString(
                            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString())
                    .getAsJsonObject();
            var profileId = json.get("profileId");
            if (profileId == null || !profileId.isJsonPrimitive()
                    || !profileId.getAsJsonPrimitive().isString()
                    || !owner.toString().replace("-", "").equals(profileId.getAsString()))
                return Optional.empty();
            var textures = json.getAsJsonObject("textures");
            if (textures == null || !textures.has("SKIN")) return Optional.empty();
            for (var entry : textures.entrySet()) {
                var texture = entry.getValue().getAsJsonObject();
                var url = texture.get("url");
                if (url == null || !url.isJsonPrimitive()
                        || !url.getAsJsonPrimitive().isString()
                        || !TEXTURE_URL.matcher(url.getAsString()).matches())
                    return Optional.empty();
            }
            var property = new Property(
                    "textures", value, signature.isEmpty() ? null : signature);
            if (matches(owner, authenticatedProfile, property))
                return Optional.of(new Validated(property, true));
            return property.hasSignature()
                    ? Optional.of(new Validated(property, false))
                    : Optional.empty();
        } catch (RuntimeException | java.nio.charset.CharacterCodingException invalid) {
            return Optional.empty();
        }
    }

    private static boolean canonicalBase64(String encoded) {
        try {
            return Base64.getEncoder().encodeToString(Base64.getDecoder().decode(encoded))
                    .equals(encoded);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static boolean matches(UUID owner, GameProfile profile, Property property) {
        return profile != null && owner.equals(profile.id())
                && profile.properties().get("textures").stream()
                .anyMatch(existing -> existing.value().equals(property.value())
                        && Objects.equals(existing.signature(), property.signature()));
    }
}
