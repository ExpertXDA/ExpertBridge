package dev.expertbridge.client;

import dev.expertbridge.api.UiPresentation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Input and narration are native. The compact rendering fits a participant row. */
final class VoiceParticipantSlider extends AbstractSliderButton {
    private final ClientVoiceMix.Speaker speaker;
    private final String name;
    private final UiPresentation.Theme theme;

    VoiceParticipantSlider(int x, int y, int width, int height, String name,
                           ClientVoiceMix.Speaker speaker, UiPresentation.Theme theme) {
        super(x, y, width, height, Component.empty(), ClientVoiceMix.volume(speaker.player()) / 100.0);
        this.name = name;
        this.speaker = speaker;
        this.theme = theme;
        updateMessage();
    }

    void ready(boolean allowed) {
        active = allowed && ClientMultimedia.receivesVoice(speaker.channel());
    }

    private int percent() { return (int) Math.round(value * 100); }

    @Override protected void updateMessage() {
        if (name != null) setMessage(ClientBridge.text("media_voice_level_value", name, percent()));
    }

    @Override protected void applyValue() { ClientVoiceMix.volume(speaker.player(), percent()); }

    @Override public void onRelease(MouseButtonEvent event) {
        super.onRelease(event);
        ClientVoiceMix.save();
    }

    @Override public boolean keyPressed(KeyEvent event) {
        boolean handled = super.keyPressed(event);
        if (handled) ClientVoiceMix.save();
        return handled;
    }

    @Override public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        int x = getX(), y = getY();
        int right = x + width;
        int lineY = y + getHeight() / 2;
        boolean talking = active && ClientVoiceMix.speaking(speaker);
        int color = talking ? theme.success() : theme.muted();
        graphics.fill(x + 2, lineY - 2, x + 3, lineY + 2, color);
        graphics.fill(x + 4, lineY - (talking ? 4 : 2), x + 5, lineY + (talking ? 4 : 2), color);
        graphics.fill(x + 6, lineY - 2, x + 7, lineY + 2, color);
        int trackLeft = x + 11, trackRight = right - 28;
        int position = trackLeft + (int) Math.round((trackRight - trackLeft) * value);
        graphics.fill(trackLeft, lineY - 1, trackRight, lineY + 1, theme.border());
        graphics.fill(trackLeft, lineY - 1, position, lineY + 1, active ? theme.interactive() : theme.muted());
        graphics.fill(position - 1, lineY - 3, position + 2, lineY + 3, active ? theme.interactive() : theme.muted());
        if (isHoveredOrFocused()) graphics.fill(x + 1, y + getHeight() - 1, right - 1, y + getHeight(), theme.interactive());
        graphics.drawString(Minecraft.getInstance().font, percent() + "%", right - 25, lineY - 4,
                active ? theme.text() : theme.muted(), false);
    }
}
