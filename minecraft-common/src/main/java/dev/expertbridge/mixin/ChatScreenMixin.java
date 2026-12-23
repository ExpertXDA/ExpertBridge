package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientChatToolbar;
import dev.expertbridge.client.ClientImageViewer;
import dev.expertbridge.client.ClientChatEntries;
import dev.expertbridge.client.ClientInteractiveToasts;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatScreen.class)
abstract class ChatScreenMixin extends Screen {
    @Shadow protected EditBox input;
    @Shadow private CommandSuggestions commandSuggestions;

    protected ChatScreenMixin(Component title) { super(title); }

    @Inject(method = "init", at = @At("TAIL"))
    private void expertbridge$expandEntries(CallbackInfo info) { ClientChatEntries.expanded(true); }

    @Inject(method = "render", at = @At("TAIL"))
    private void expertbridge$renderToolbar(GuiGraphics graphics, int mx, int my, float partialTick, CallbackInfo info) {
        ClientChatToolbar.render((ChatScreen) (Object) this, graphics, mx, my, expertbridge$commandActive());
        ClientInteractiveToasts.render(graphics, mx, my, !expertbridge$commandActive());
        ClientImageViewer.render(this, graphics, mx, my);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void expertbridge$toolbarClick(MouseButtonEvent event, boolean repeated, CallbackInfoReturnable<Boolean> info) {
        if (ClientImageViewer.click(this, event, repeated)) { info.setReturnValue(true); return; }
        boolean command = expertbridge$commandActive();
        if (event.button() != 0) return;
        if (ClientChatToolbar.click((ChatScreen) (Object) this, width, height, event.x(), event.y(), command)) {
            info.setReturnValue(true);
            return;
        }
        if (!command && ClientChatToolbar.clickPreview(event)) { info.setReturnValue(true); return; }
        if (!command && ClientInteractiveToasts.click(width, height, event.x(), event.y()))
            info.setReturnValue(true);
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void expertbridge$scrollToolbar(double x, double y, double horizontal, double vertical,
                                            CallbackInfoReturnable<Boolean> info) {
        if (ClientImageViewer.scroll(this, x, y, vertical)) { info.setReturnValue(true); return; }
        if (!expertbridge$commandActive() && ClientChatToolbar.scroll((ChatScreen) (Object) this, width, height, x, y, vertical))
            info.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void expertbridge$closeDropdown(net.minecraft.client.input.KeyEvent event, CallbackInfoReturnable<Boolean> info) {
        if (ClientImageViewer.key(this, event)) { info.setReturnValue(true); return; }
        if (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE
                && ClientChatToolbar.dismissDropdown((ChatScreen) (Object) this)) info.setReturnValue(true);
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
        return ClientImageViewer.active(this) || super.charTyped(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return ClientImageViewer.drag(this, event, dx, dy) || super.mouseDragged(event, dx, dy);
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void expertbridge$closeToolbar(CallbackInfo info) {
        ClientImageViewer.close(this);
        ClientChatToolbar.removed((ChatScreen) (Object) this);
    }

    @Inject(method = "removed", at = @At("TAIL"))
    private void expertbridge$compactEntries(CallbackInfo info) { ClientChatEntries.expanded(false); }

    private boolean expertbridge$commandActive() {
        return input.getValue().startsWith("/") || commandSuggestions.isVisible();
    }
}
