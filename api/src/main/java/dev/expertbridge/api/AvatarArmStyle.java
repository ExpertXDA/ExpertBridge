package dev.expertbridge.api;

/** Shared render/picking interpretation of body.arm_style: automatic, classic, slim.
 * Resolve only the caller's currently authorized profile; this class does not select ownership. */
public final class AvatarArmStyle {
    private AvatarArmStyle() {}

    public static boolean slim(int configured, boolean nativeSlim) {
        return switch (configured) {
            case 1 -> false;
            case 2 -> true;
            default -> nativeSlim;
        };
    }

    public static boolean slim(Avatars.HumanoidRecipe recipe, boolean nativeSlim) {
        return recipe == null ? nativeSlim : slim((int) recipe.value(Avatars.Parameter.ARM_STYLE), nativeSlim);
    }

    public static boolean slim(Avatars.Profile profile, boolean nativeSlim) {
        return slim(profile == null ? null : profile.humanoid(), nativeSlim);
    }
}
