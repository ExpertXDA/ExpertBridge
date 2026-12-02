package dev.expertbridge.api;

import java.util.EnumMap;
import java.util.Objects;
import java.util.Set;

/**
 * Complete, bounded appearance inputs for a render-only humanoid overlay.
 *
 * <p>This value carries no actor, owner, binding, lifetime or input authority. The caller must
 * validate those separately before applying it. It cannot change geometry presets, placement,
 * root/role policies, passes or other recipe inputs. Invalid inputs are rejected, not sanitized.
 * Hair scalars retain their binary32 representation, including signed zero.
 */
public record MutableHumanoidAppearance(
        boolean breastEnabled,
        int armStyle,
        boolean hairEnabled,
        float hairAxisY,
        float hairAngle,
        float hairMotion,
        int hairBones,
        float hairDamping) {

    /** The entire allowlist. Never infer additional editable inputs from a key prefix. */
    public static final Set<Avatars.Parameter> PARAMETERS = Set.of(
            Avatars.Parameter.BREAST_ENABLED,
            Avatars.Parameter.ARM_STYLE,
            Avatars.Parameter.HAIR_ENABLED,
            Avatars.Parameter.HAIR_AXIS,
            Avatars.Parameter.HAIR_ANGLE,
            Avatars.Parameter.HAIR_MOTION,
            Avatars.Parameter.HAIR_BONES,
            Avatars.Parameter.HAIR_DAMPING);

    public MutableHumanoidAppearance {
        Avatars.Parameter.ARM_STYLE.validate(armStyle);
        Avatars.Parameter.HAIR_AXIS.validate(hairAxisY);
        Avatars.Parameter.HAIR_ANGLE.validate(hairAngle);
        Avatars.Parameter.HAIR_MOTION.validate(hairMotion);
        Avatars.Parameter.HAIR_BONES.validate(hairBones);
        Avatars.Parameter.HAIR_DAMPING.validate(hairDamping);
    }

    /** Capture only the allowlisted inputs; a static profile is not a humanoid appearance. */
    public static MutableHumanoidAppearance from(Avatars.Profile profile) {
        return from(recipe(profile));
    }

    /**
     * Capture recipe defaults as well as explicit values. Hair values are converted to the
     * snapshot's binary32 representation; all nonappearance recipe inputs are ignored.
     */
    public static MutableHumanoidAppearance from(Avatars.HumanoidRecipe recipe) {
        Objects.requireNonNull(recipe, "recipe");
        return new MutableHumanoidAppearance(
                recipe.enabled(Avatars.Parameter.BREAST_ENABLED),
                (int) recipe.value(Avatars.Parameter.ARM_STYLE),
                recipe.enabled(Avatars.Parameter.HAIR_ENABLED),
                (float) recipe.value(Avatars.Parameter.HAIR_AXIS),
                (float) recipe.value(Avatars.Parameter.HAIR_ANGLE),
                (float) recipe.value(Avatars.Parameter.HAIR_MOTION),
                (int) recipe.value(Avatars.Parameter.HAIR_BONES),
                (float) recipe.value(Avatars.Parameter.HAIR_DAMPING));
    }

    /** Return a new recipe with exactly the eight appearance inputs replaced. */
    public Avatars.HumanoidRecipe merge(Avatars.HumanoidRecipe base) {
        Objects.requireNonNull(base, "base");
        var parameters = new EnumMap<Avatars.Parameter, Double>(Avatars.Parameter.class);
        parameters.putAll(base.parameters());
        parameters.put(Avatars.Parameter.BREAST_ENABLED, breastEnabled ? 1D : 0D);
        parameters.put(Avatars.Parameter.ARM_STYLE, (double) armStyle);
        parameters.put(Avatars.Parameter.HAIR_ENABLED, hairEnabled ? 1D : 0D);
        parameters.put(Avatars.Parameter.HAIR_AXIS, (double) hairAxisY);
        parameters.put(Avatars.Parameter.HAIR_ANGLE, (double) hairAngle);
        parameters.put(Avatars.Parameter.HAIR_MOTION, (double) hairMotion);
        parameters.put(Avatars.Parameter.HAIR_BONES, (double) hairBones);
        parameters.put(Avatars.Parameter.HAIR_DAMPING, (double) hairDamping);
        return new Avatars.HumanoidRecipe(parameters, base.rootAnchor(), base.volumeMask(),
                base.volumePixels(), base.volumeScale());
    }

    /**
     * Derive an effective rendering value, not a registered asset or replacement binding.
     * Keep using the original profile/hash for ownership and binding identity. Do not register
     * or hash this result as a tail-update asset.
     *
     * <p>All base capabilities are preserved. Profile construction adds capabilities needed by
     * the new inputs (notably hair); none are removed because the base does not distinguish
     * explicit requirements from automatically derived ones.
     */
    public Avatars.Profile merge(Avatars.Profile base) {
        var recipe = merge(recipe(base));
        return new Avatars.Profile(base.id(), base.mode(), base.required(), base.passes(),
                recipe, base.glyphs());
    }

    private static Avatars.HumanoidRecipe recipe(Avatars.Profile profile) {
        Objects.requireNonNull(profile, "profile");
        if (profile.humanoid() == null) {
            throw new IllegalArgumentException("Humanoid appearance requires a recipe");
        }
        return profile.humanoid();
    }
}
