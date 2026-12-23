package dev.expertbridge.mixin;

import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GuiGraphics.class)
public interface GuiMeshAccess {
    @Accessor("guiRenderState")
    GuiRenderState bridge$renderState();

    @Invoker("createDefaultTextParameters")
    ActiveTextCollector.Parameters bridge$drawParameters(float opacity);
}
