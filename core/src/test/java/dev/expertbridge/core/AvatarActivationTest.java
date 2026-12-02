package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AvatarActivationTest {
    private static Avatars.HumanoidRecipe recipe(Map<Avatars.Parameter,Double> values) {
        return new Avatars.HumanoidRecipe(values, Avatars.RootAnchor.CENTER, 0, "", 1);
    }
    private static Avatars.Profile profile(Avatars.Mode mode, Map<Avatars.Parameter,Double> values) {
        return new Avatars.Profile("test/immediate", mode, Set.of(), List.of(), recipe(values));
    }
    @Test void omittedPolicyPreservesImmediateAndExactLegacyBytes() {
        var profile = profile(Avatars.Mode.REPLACE, Map.of(Avatars.Parameter.FIRST_PERSON_VIEW, 1D));
        assertEquals(0, profile.humanoid().value(Avatars.Parameter.REPLACEMENT_ACTIVATION));
        // Captured before adding the parameter. No avatar feature bit or packet field changes.
        assertEquals("07000e746573742f696d6d65646961746501000000000000071e010001273ff000000000000000000000000000000000010000",
                HexFormat.of().formatHex(AvatarProfiles.encode(profile)));
        assertEquals(profile, AvatarProfiles.decode(AvatarProfiles.encode(profile)));
    }
    @Test void explicitTargetPolicyRoundTripsAndRequiresHumanoidReplace() {
        var values = Map.of(Avatars.Parameter.REPLACEMENT_ACTIVATION, 1D, Avatars.Parameter.FIRST_PERSON_VIEW, 1D);
        var profile = profile(Avatars.Mode.REPLACE, values);
        assertEquals(profile, AvatarProfiles.decode(AvatarProfiles.encode(profile)));
        assertThrows(IllegalArgumentException.class, () -> profile(Avatars.Mode.NATIVE_APPEARANCE, values));
        assertThrows(IllegalArgumentException.class, () -> profile(Avatars.Mode.ATTACHMENT, values));
        for (double invalid : new double[]{-1, .5, 2, Double.NaN, Double.POSITIVE_INFINITY})
            assertThrows(IllegalArgumentException.class, () -> recipe(Map.of(Avatars.Parameter.REPLACEMENT_ACTIVATION, invalid)));
        assertDoesNotThrow(() -> profile(Avatars.Mode.NATIVE_APPEARANCE, Map.of(Avatars.Parameter.REPLACEMENT_ACTIVATION, 0D)));
    }
    @Test void avatarCapabilityAdmissionDoesNotClaimFreeTouchNegotiation() {
        var immediate = profile(Avatars.Mode.REPLACE, Map.of(Avatars.Parameter.FIRST_PERSON_VIEW, 1D));
        var gated = profile(Avatars.Mode.REPLACE, Map.of(Avatars.Parameter.FIRST_PERSON_VIEW, 1D, Avatars.Parameter.REPLACEMENT_ACTIVATION, 1D));
        assertEquals(immediate.required(), gated.required());
        assertTrue(new Avatars.Support(Avatars.VERSION, immediate.required()).accepts(gated),
                "Caller must separately require per-viewer free-touch-v2 before sending marked profile");
        assertEquals(1, MutableHumanoidAppearance.from(gated).merge(gated).humanoid().value(Avatars.Parameter.REPLACEMENT_ACTIVATION));
    }
}
