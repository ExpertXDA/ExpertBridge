package dev.expertbridge.mixin;

import com.mojang.math.Transformation;

import net.minecraft.world.entity.Display;
import net.minecraft.util.Brightness;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.class)
public interface DisplayAccess {
    @Invoker("getTransformationInterpolationDuration") int bridge$getDuration();
    @Invoker("getTransformationInterpolationDelay") int bridge$getDelay();
    @Invoker("getPosRotInterpolationDuration") int bridge$getTeleportDuration();
    @Invoker("getViewRange") float bridge$getViewRange();
    @Invoker("getShadowRadius") float bridge$getShadowRadius();
    @Invoker("getShadowStrength") float bridge$getShadowStrength();
    @Invoker("getWidth") float bridge$getWidth();
    @Invoker("getHeight") float bridge$getHeight();
    @Accessor("DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID")
    static net.minecraft.network.syncher.EntityDataAccessor<Integer> bridge$startAccessor() { throw new AssertionError(); }

    @Accessor("DATA_TRANSLATION_ID")
    static net.minecraft.network.syncher.EntityDataAccessor<org.joml.Vector3fc> bridge$translationAccessor() { throw new AssertionError(); }

    @Accessor("DATA_SCALE_ID")
    static net.minecraft.network.syncher.EntityDataAccessor<org.joml.Vector3fc> bridge$scaleAccessor() { throw new AssertionError(); }

    @Accessor("DATA_LEFT_ROTATION_ID")
    static net.minecraft.network.syncher.EntityDataAccessor<org.joml.Quaternionfc> bridge$leftAccessor() { throw new AssertionError(); }

    @Accessor("DATA_RIGHT_ROTATION_ID")
    static net.minecraft.network.syncher.EntityDataAccessor<org.joml.Quaternionfc> bridge$rightAccessor() { throw new AssertionError(); }

    @Invoker("setTransformation")
    void bridge$transform(Transformation transform);

    @Invoker("setTransformationInterpolationDuration")
    void bridge$duration(int ticks);

    @Invoker("setTransformationInterpolationDelay")
    void bridge$delay(int ticks);

    @Invoker("setViewRange") void bridge$viewRange(float range);
    @Invoker("setWidth") void bridge$width(float width);
    @Invoker("setHeight") void bridge$height(float height);
    @Invoker("setBrightnessOverride") void bridge$brightness(Brightness brightness);

    @Invoker("createFreshRenderState")
    Display.RenderState bridge$fresh();

    @Accessor("renderState")
    void bridge$renderState(Display.RenderState state);

    @Accessor("updateRenderState")
    void bridge$dirty(boolean value);
}
