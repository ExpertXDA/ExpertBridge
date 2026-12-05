package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientChatEntries;
import dev.expertbridge.client.ClientChatInline;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.ArrayList;

@Mixin(ChatComponent.class)
abstract class ChatComponentEntryMixin implements ClientChatEntries.DisplayRefresh {
    @Shadow private int chatScrollbarPos;
    @Shadow protected abstract void refreshTrimmedMessages();
    @Shadow @Final private List<GuiMessage.Line> trimmedMessages;
    @Shadow public abstract int getLinesPerPage();
    @Shadow private boolean isChatHidden() { throw new AssertionError(); }
    @Unique private boolean expertbridge$pendingEntries;

    @Override public void expertbridge$refreshEntries() {
        if (chatScrollbarPos == 0) {
            expertbridge$pendingEntries = false;
            refreshTrimmedMessages();
        } else expertbridge$pendingEntries = true;
    }

    @Inject(method = "scrollChat", at = @At("TAIL"))
    private void expertbridge$applyAtTail(int amount, CallbackInfo info) {
        if (chatScrollbarPos == 0 && expertbridge$pendingEntries) expertbridge$refreshEntries();
    }

    @Inject(method = {"refreshTrimmedMessages", "clearMessages"}, at = @At("HEAD"))
    private void expertbridge$forgetLines(CallbackInfo info) { ClientChatEntries.clearLines(); }

    @Override public List<ClientChatEntries.VisibleLine> expertbridge$visibleEntries() {
        var result = new ArrayList<ClientChatEntries.VisibleLine>();
        int end = Math.min(trimmedMessages.size(), chatScrollbarPos + getLinesPerPage());
        for (int i = chatScrollbarPos; i < end; i++) {
            var key = ClientChatEntries.key(trimmedMessages.get(i).content());
            if (key != null) result.add(new ClientChatEntries.VisibleLine(key, i - chatScrollbarPos));
        }
        return result;
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V",
            at = @At("TAIL"))
    private void expertbridge$inlineMedia(GuiGraphics graphics, Font font, int tick, int mx, int my,
                                          boolean focused, boolean drawTooltips, CallbackInfo info) {
        if (isChatHidden()) { ClientChatInline.hide(); return; }
        ClientChatInline.render(graphics, font, trimmedMessages, chatScrollbarPos, getLinesPerPage(), tick, mx, my, focused);
    }

    @Redirect(method = "addMessageToDisplayQueue", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/GuiMessage;splitLines(Lnet/minecraft/client/gui/Font;I)Ljava/util/List;"))
    private List<FormattedCharSequence> expertbridge$displayLines(GuiMessage original, Font font, int width) {
        var message = ClientChatEntries.decorate(original);
        if (message == null) return List.of();
        var lines = message.splitLines(font, width);
        return ClientChatEntries.bind(original, lines);
    }
}
