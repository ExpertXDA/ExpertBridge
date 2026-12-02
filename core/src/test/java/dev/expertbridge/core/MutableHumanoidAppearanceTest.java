package dev.expertbridge.core;

import dev.expertbridge.api.AttachedText;
import dev.expertbridge.api.AvatarArmStyle;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.api.MutableHumanoidAppearance;
import java.lang.reflect.Modifier;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pure API/value/codec checks; no world, graphics backend, socket or service is started. */
class MutableHumanoidAppearanceTest {
    private static MutableHumanoidAppearance value(boolean breast, int arms, boolean hair) {
        return new MutableHumanoidAppearance(breast, arms, hair, 3.125f, -12.75f,
                9.375f, 7, .86f);
    }

    private static Avatars.HumanoidRecipe empty() {
        return new Avatars.HumanoidRecipe(Map.of(), Avatars.RootAnchor.CENTER, 0, "", 1);
    }

    private static Avatars.Pass pass() {
        var v = new Avatars.Vertex(.125f, .25f, -.5f, .25f, .5f, 0, 0, 1, 0xabcdef01);
        return new Avatars.Pass("preserved", Avatars.Anchor.LEFT_ARM, List.of(v, v, v, v));
    }

    private static Avatars.Profile decoratedProfile() {
        var parameters = new EnumMap<Avatars.Parameter, Double>(Avatars.Parameter.class);
        for (var parameter : Avatars.Parameter.values()) parameters.put(parameter, parameter.min);
        parameters.put(Avatars.Parameter.TORSO_WIDTH, 11D);
        parameters.put(Avatars.Parameter.WAIST_WIDTH, 7D);
        parameters.put(Avatars.Parameter.HIP_WIDTH, 10D);
        parameters.put(Avatars.Parameter.BREAST_SIZE, .7988722D);
        parameters.put(Avatars.Parameter.BREAST_SEPARATION, -.39D);
        parameters.put(Avatars.Parameter.BREAST_HEIGHT, -.453125D);
        parameters.put(Avatars.Parameter.BREAST_DEPTH, -2.375D);
        parameters.put(Avatars.Parameter.BREAST_ROTATION, 24.609375D);
        parameters.put(Avatars.Parameter.BREAST_PHYSICS, 1D);
        parameters.put(Avatars.Parameter.BREAST_DUAL, 1D);
        parameters.put(Avatars.Parameter.BREAST_JACKET, 1D);
        parameters.put(Avatars.Parameter.BREAST_PIXELS, 1D);
        parameters.put(Avatars.Parameter.PIVOT_X, -0D);
        parameters.put(Avatars.Parameter.MODEL_ROOT_COORDINATES, 1D);
        parameters.put(Avatars.Parameter.COMPOSE_CHEST_ROTATION, 1D);
        parameters.put(Avatars.Parameter.NATIVE_FEATURES, 1D);
        parameters.put(Avatars.Parameter.NAME_TAG, 1D);
        parameters.put(Avatars.Parameter.FIRST_PERSON_VIEW, 3D);
        var recipe = new Avatars.HumanoidRecipe(parameters, Avatars.RootAnchor.LEFT_SHOULDER,
                (1L << 39) | 37L, "1001".repeat(40), 2);
        var glyph = new AttachedText.Glyph(3, Avatars.Anchor.HEAD, .2f, -.3f, .4f,
                "kept", true, true, true);
        return new Avatars.Profile("unchanged/profile", Avatars.Mode.REPLACE,
                Set.of(Avatars.Capability.CONTACT_DEFORMATION, Avatars.Capability.LOCAL_SURFACE_PICKING),
                List.of(pass()), recipe, List.of(glyph));
    }

    @Test void recordHasExactlyEightPrimitiveFieldsAndClosedImmutableAllowlist() {
        assertTrue(MutableHumanoidAppearance.class.isRecord());
        var components = MutableHumanoidAppearance.class.getRecordComponents();
        assertEquals(8, components.length);
        assertEquals(List.of("breastEnabled", "armStyle", "hairEnabled", "hairAxisY", "hairAngle",
                        "hairMotion", "hairBones", "hairDamping"),
                java.util.Arrays.stream(components).map(c -> c.getName()).toList());
        assertTrue(java.util.Arrays.stream(components).allMatch(c -> c.getType().isPrimitive()));
        assertTrue(java.util.Arrays.stream(MutableHumanoidAppearance.class.getDeclaredFields())
                .allMatch(f -> Modifier.isFinal(f.getModifiers())));
        assertEquals(Set.of(Avatars.Parameter.BREAST_ENABLED, Avatars.Parameter.ARM_STYLE,
                Avatars.Parameter.HAIR_ENABLED, Avatars.Parameter.HAIR_AXIS, Avatars.Parameter.HAIR_ANGLE,
                Avatars.Parameter.HAIR_MOTION, Avatars.Parameter.HAIR_BONES, Avatars.Parameter.HAIR_DAMPING),
                MutableHumanoidAppearance.PARAMETERS);
        assertThrows(UnsupportedOperationException.class,
                () -> MutableHumanoidAppearance.PARAMETERS.add(Avatars.Parameter.MODEL_ROOT_COORDINATES));
    }

    @Test void rejectsEveryNonfiniteHairScalarAndDoesNotClampOutOfRangeValues() {
        List<Function<Float, MutableHumanoidAppearance>> fields = List.of(
                f -> new MutableHumanoidAppearance(false, 0, false, f, 0, 8, 4, .8f),
                f -> new MutableHumanoidAppearance(false, 0, false, 2, f, 8, 4, .8f),
                f -> new MutableHumanoidAppearance(false, 0, false, 2, 0, f, 4, .8f),
                f -> new MutableHumanoidAppearance(false, 0, false, 2, 0, 8, 4, f));
        for (var field : fields) for (float bad : new float[]{Float.NaN, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.intBitsToFloat(0x7fc01234)}) {
            assertThrows(IllegalArgumentException.class, () -> field.apply(bad));
        }
        float[][] ranges = {{0, 8}, {-35, 35}, {0, 25}, {.5f, .95f}};
        for (int i = 0; i < fields.size(); i++) {
            var field = fields.get(i);float low = ranges[i][0], high = ranges[i][1];
            assertDoesNotThrow(() -> field.apply(low));assertDoesNotThrow(() -> field.apply(high));
            assertThrows(IllegalArgumentException.class, () -> field.apply(Math.nextDown(low)));
            assertThrows(IllegalArgumentException.class, () -> field.apply(Math.nextUp(high)));
        }
    }

    @Test void validatesIntegerBoundsWithoutSourceStyleSanitization() {
        for (int arms : new int[]{Integer.MIN_VALUE, -1, 3, Integer.MAX_VALUE})
            assertThrows(IllegalArgumentException.class, () -> value(false, arms, false));
        for (int bones : new int[]{Integer.MIN_VALUE, -1, 0, 1, 9, Integer.MAX_VALUE})
            assertThrows(IllegalArgumentException.class,
                    () -> new MutableHumanoidAppearance(false, 0, false, 2, 0, 8, bones, .8f));
        for (int arms = 0; arms <= 2; arms++) for (int bones = 2; bones <= 8; bones++) {
            var v = new MutableHumanoidAppearance(false, arms, false, 2, 0, 8, bones, .8f);
            assertEquals(arms, v.armStyle());assertEquals(bones, v.hairBones());
        }
    }

    @Test void binary32ValuesAndSignedZeroSurviveRecipePromotionAndRecaptureExactly() {
        var cases = List.of(value(true, 2, true),
                new MutableHumanoidAppearance(false, 0, false, -0f, -0f, -0f, 2, .95f),
                new MutableHumanoidAppearance(true, 1, true, Math.nextDown(8f), Math.nextUp(-35f),
                        Math.nextDown(25f), 8, Math.nextUp(.5f)));
        for (var v : cases) {
            var recipe = v.merge(empty());
            float[] expected = {v.hairAxisY(), v.hairAngle(), v.hairMotion(), v.hairDamping()};
            var keys = List.of(Avatars.Parameter.HAIR_AXIS, Avatars.Parameter.HAIR_ANGLE,
                    Avatars.Parameter.HAIR_MOTION, Avatars.Parameter.HAIR_DAMPING);
            for (int i = 0; i < keys.size(); i++) {
                assertEquals(Double.doubleToRawLongBits((double) expected[i]),
                        Double.doubleToRawLongBits(recipe.value(keys.get(i))));
                assertEquals(Float.floatToRawIntBits(expected[i]),
                        Float.floatToRawIntBits((float) recipe.value(keys.get(i))));
            }
            assertEquals(v, MutableHumanoidAppearance.from(recipe));
            assertEquals(v.hashCode(), MutableHumanoidAppearance.from(recipe).hashCode());
        }
        assertNotEquals(new MutableHumanoidAppearance(false, 0, false, -0f, 0, 0, 2, .8f),
                new MutableHumanoidAppearance(false, 0, false, 0f, 0, 0, 2, .8f));
    }

    @Test void recipeDefaultsAreCapturedOnlyInTheAllowlist() {
        var base = empty();
        var v = MutableHumanoidAppearance.from(base);
        assertEquals(new MutableHumanoidAppearance(false, 0, false, 2, 0, 8, 4, .8f), v);
        var merged = v.merge(base);
        assertEquals(MutableHumanoidAppearance.PARAMETERS, merged.parameters().keySet());
        assertTrue(base.parameters().isEmpty());
        for (var p : Avatars.Parameter.values()) if (!MutableHumanoidAppearance.PARAMETERS.contains(p)) {
            assertFalse(merged.parameters().containsKey(p));
            assertEquals(Double.doubleToRawLongBits(base.value(p)), Double.doubleToRawLongBits(merged.value(p)));
        }
    }

    @Test void everyNonappearanceParameterAndAllProfileStructureArePreserved() {
        var base = decoratedProfile();
        var effective = value(true, 2, true).merge(base);
        assertNotSame(base, effective);assertNotSame(base.humanoid(), effective.humanoid());
        assertEquals(base.id(), effective.id());assertEquals(base.mode(), effective.mode());
        assertEquals(base.passes(), effective.passes());assertEquals(base.glyphs(), effective.glyphs());
        assertEquals(base.humanoid().rootAnchor(), effective.humanoid().rootAnchor());
        assertEquals(base.humanoid().volumeMask(), effective.humanoid().volumeMask());
        assertEquals(base.humanoid().volumePixels(), effective.humanoid().volumePixels());
        assertEquals(base.humanoid().volumeScale(), effective.humanoid().volumeScale());
        for (var p : Avatars.Parameter.values()) {
            if (!MutableHumanoidAppearance.PARAMETERS.contains(p)) {
                assertEquals(Double.doubleToRawLongBits(base.humanoid().value(p)),
                        Double.doubleToRawLongBits(effective.humanoid().value(p)), p.key);
                assertEquals(base.humanoid().parameters().containsKey(p),
                        effective.humanoid().parameters().containsKey(p), p.key);
            }
        }
        assertEquals(value(true, 2, true), MutableHumanoidAppearance.from(effective));
        assertThrows(UnsupportedOperationException.class,
                () -> effective.humanoid().parameters().put(Avatars.Parameter.MODEL_ROOT_COORDINATES, 0D));
    }

    @Test void capabilityDerivationAddsHairButNeverDropsExplicitOrUnattributedRequirements() {
        for (var mode : List.of(Avatars.Mode.REPLACE, Avatars.Mode.NATIVE_APPEARANCE)) {
            var base = new Avatars.Profile("caps", mode, Set.of(Avatars.Capability.CONTACT_DEFORMATION),
                    List.of(), empty());
            assertFalse(base.required().contains(Avatars.Capability.SKIN_HAIR_PHYSICS));
            var enabled = value(true, 2, true).merge(base);
            var expected = EnumSet.copyOf(base.required());expected.add(Avatars.Capability.SKIN_HAIR_PHYSICS);
            assertEquals(expected, enabled.required());
            var noHairSupport = new Avatars.Support(Avatars.VERSION, base.required());
            assertTrue(noHairSupport.accepts(base));assertFalse(noHairSupport.accepts(enabled));
            assertTrue(new Avatars.Support(Avatars.VERSION, expected).accepts(enabled));
            var disabled = value(false, 0, false).merge(enabled);
            assertEquals(enabled.required(), disabled.required(), "Capability provenance is not available");
            assertEquals(mode, disabled.mode());
        }
    }

    @Test void pureMergeDoesNotMutateRawProfileBytesHashOrBindingIdentity() {
        var base = decoratedProfile();byte[] bytes = AvatarProfiles.encode(base);
        String hash = AvatarProfiles.hash(bytes);
        var placement = new Avatars.Placement("test:dimension", 1, 2, 3, 40, .9375f, true);
        var binding = new Avatars.Binding(UUID.randomUUID(), UUID.randomUUID(), hash, 23, placement);
        var before = new Avatars.Binding(binding.token(), binding.actor(), binding.profileHash(),
                binding.revision(), binding.placement());
        for (int i = 0; i < 2000; i++) {
            var snapshot = value((i & 1) == 0, i % 3, (i & 2) == 0);
            var effective = snapshot.merge(base);
            assertEquals(snapshot, MutableHumanoidAppearance.from(effective));
        }
        assertArrayEquals(bytes, AvatarProfiles.encode(base));assertEquals(hash, AvatarProfiles.hash(bytes));
        assertEquals(before, binding);assertEquals(hash, binding.profileHash());
        // The helper accepts only immutable values, not an Avatars service. Nothing was registered,
        // prepared, sent, bound or hashed as an effective-profile asset during the merge loop.
    }

    @Test void automaticClassicAndSlimResolveFromTheNewSnapshotForBothNativeSkinTypes() {
        var base = decoratedProfile();
        for (boolean nativeSlim : new boolean[]{false, true}) for (int arms = 0; arms <= 2; arms++) {
            var effective = value(false, arms, false).merge(base);
            boolean expected = arms == 0 ? nativeSlim : arms == 2;
            assertEquals(expected, AvatarArmStyle.slim(effective, nativeSlim));
            assertEquals(expected, AvatarArmStyle.slim(effective.humanoid(), nativeSlim));
        }
    }

    @Test void fullSnapshotsReplacePriorAppearanceWithoutTakingItsOtherFields() {
        var base = decoratedProfile();var a = value(false, 0, false);var b = value(true, 2, true);
        var first = a.merge(base);var second = b.merge(base);var third = a.merge(base);
        assertEquals(first, third);assertNotEquals(first.humanoid(), second.humanoid());
        assertEquals(MutableHumanoidAppearance.from(base), MutableHumanoidAppearance.from(decoratedProfile()));
        assertEquals(a, MutableHumanoidAppearance.from(third));
        assertEquals(base.humanoid().volumePixels(), second.humanoid().volumePixels());
    }

    @Test void nullOrStaticProfilesAreRejectedRatherThanInventingAHumanoid() {
        var v = value(false, 0, false);
        assertThrows(NullPointerException.class, () -> v.merge((Avatars.Profile) null));
        assertThrows(NullPointerException.class, () -> v.merge((Avatars.HumanoidRecipe) null));
        assertThrows(NullPointerException.class, () -> MutableHumanoidAppearance.from((Avatars.Profile) null));
        assertThrows(NullPointerException.class, () -> MutableHumanoidAppearance.from((Avatars.HumanoidRecipe) null));
        var attachment = new Avatars.Profile("static", Avatars.Mode.ATTACHMENT, Set.of(), List.of(pass()));
        assertThrows(IllegalArgumentException.class, () -> v.merge(attachment));
        assertThrows(IllegalArgumentException.class, () -> MutableHumanoidAppearance.from(attachment));
    }
}
