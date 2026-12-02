package dev.expertbridge.core;

import dev.expertbridge.api.AvatarArmStyle;
import dev.expertbridge.api.Avatars;
import java.util.Map;
import java.util.Set;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AvatarArmStyleTest {
    @Test void automaticAndBothOverridesShareTheRecipeMeaning() {
        for (boolean nativeSlim : new boolean[]{false, true}) {
            for (int configured = 0; configured <= 2; configured++) {
                boolean expected = configured == 0 ? nativeSlim : configured == 2;
                var recipe = new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.ARM_STYLE, (double) configured), Avatars.RootAnchor.CENTER, 0, "", 1);
                assertEquals(expected, AvatarArmStyle.slim(configured, nativeSlim));
                assertEquals(expected, AvatarArmStyle.slim(recipe, nativeSlim));
                for (var mode : List.of(Avatars.Mode.REPLACE, Avatars.Mode.NATIVE_APPEARANCE))
                    assertEquals(expected, AvatarArmStyle.slim(new Avatars.Profile("test", mode, Set.of(), List.of(), recipe), nativeSlim));
            }
            assertEquals(nativeSlim, AvatarArmStyle.slim((Avatars.Profile) null, nativeSlim));
            assertEquals(nativeSlim, AvatarArmStyle.slim((Avatars.HumanoidRecipe) null, nativeSlim));
            assertEquals(nativeSlim, AvatarArmStyle.slim(-1, nativeSlim));
            assertEquals(nativeSlim, AvatarArmStyle.slim(3, nativeSlim));
        }
    }
}
