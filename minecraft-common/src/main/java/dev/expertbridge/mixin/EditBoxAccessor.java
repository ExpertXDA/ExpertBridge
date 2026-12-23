package dev.expertbridge.mixin;

import net.minecraft.client.gui.components.EditBox;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Native text selection survives a structural UI update or a scroll rebuild. */
@Mixin(EditBox.class)
public interface EditBoxAccessor {
    @Accessor("highlightPos")
    int bridge$highlight();

    @Accessor("displayPos")
    int bridge$display();

    @Accessor("displayPos")
    void bridge$display(int position);

    @Accessor("textX")
    void bridge$textX(int position);

    @Accessor("textY")
    void bridge$textY(int position);
}
