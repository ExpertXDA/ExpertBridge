package dev.expertbridge.client;

import dev.expertbridge.core.VisualQuality;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class ArcaneVfxScreen extends Screen {
    private final Screen parent;
    ArcaneVfxScreen(Screen parent) { super(Component.literal("Магические эффекты")); this.parent = parent; }
    @Override protected void init() {
        int x = width / 2 - 110, y = Math.max(55, height / 2 - 55);
        addRenderableWidget(Button.builder(Component.literal("Качество: " + ArcaneVfxSettings.profile()), b -> {
            var levels = VisualQuality.Profile.values();
            ArcaneVfxSettings.profile(levels[(ArcaneVfxSettings.profile().ordinal()+1)%levels.length]); rebuildWidgets();
        }).bounds(x,y,220,20).build());
        addRenderableWidget(Button.builder(Component.literal("Детали: " + Math.round(ArcaneVfxSettings.detail()*100) + "%"), b -> {
            double current = ArcaneVfxSettings.detail(); ArcaneVfxSettings.detail(current <= 0 ? 1 : current-.25); rebuildWidgets();
        }).bounds(x,y+26,220,20).build());
        addRenderableWidget(Button.builder(Component.literal("Яркость эффектов: " + Math.round(ArcaneVfxSettings.brightness()*100) + "%"), b -> {
            double current = ArcaneVfxSettings.brightness(); ArcaneVfxSettings.brightness(current <= .25 ? 1 : current-.25); rebuildWidgets();
        }).bounds(x,y+52,220,20).build());
        addRenderableWidget(Button.builder(Component.literal("Готово"), b -> onClose()).bounds(x,y+88,220,20).build());
    }
    @Override public void render(GuiGraphics graphics, int x, int y, float alpha) {
        graphics.fill(0,0,width,height,0xf5101018);
        graphics.drawCenteredString(font,title,width/2,22,0xffe4c9ff);
        graphics.drawCenteredString(font,Component.literal("Границы и основные формы сохраняются"),width/2,38,0xffaeb8c9);
        super.render(graphics,x,y,alpha);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
