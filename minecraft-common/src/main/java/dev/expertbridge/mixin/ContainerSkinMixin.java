package dev.expertbridge.mixin;

import dev.expertbridge.api.UiStyledWindow;
import dev.expertbridge.core.UiStyledLayout;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.BitSet;

/** An optional resource-pack frame for real server container menus. Slot layout and input stay native. */
@Mixin(ContainerScreen.class)
abstract class ContainerSkinMixin extends AbstractContainerScreen<ChestMenu> {
    @Unique private static final String BRIDGE_SKIN_PREFIX = "expertbridge.container.";
    @Unique private ResourceManager bridge$skinResources;
    @Unique private Identifier bridge$skinId;
    @Unique private int[] bridge$topColors;

    private ContainerSkinMixin(ChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Unique
    private Identifier bridge$skin() {
        if (!(getTitle().getContents() instanceof TranslatableContents text) || text.getFallback() == null
                || !text.getKey().startsWith(BRIDGE_SKIN_PREFIX)) return null;
        var skin = Identifier.tryParse(text.getKey().substring(BRIDGE_SKIN_PREFIX.length()));
        if (skin == null || minecraft == null) return null;
        var texture = skin.withPrefix("textures/gui/window/").withSuffix(".png");
        var resources = minecraft.getResourceManager();
        boolean available = resources.getResource(texture).isPresent();
        if (resources != bridge$skinResources || available != (bridge$skinId != null)) {
            bridge$skinResources = resources;
            bridge$skinId = available ? texture : null;
            bridge$topColors = bridge$slotColors(resources, skin);
        }
        return bridge$skinId;
    }

    @Unique
    private static int[] bridge$slotColors(ResourceManager resources, Identifier skin) {
        String group = skin.getPath().split("/", 2)[0];
        var sidecar = Identifier.fromNamespaceAndPath(skin.getNamespace(), "container_layouts/" + group + ".json");
        var resource = resources.getResource(sidecar).orElse(null);
        if (resource == null) return null;
        try (var reader = resource.openAsReader()) {
            var data = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
            var occupied = new BitSet(54);
            var colors = new int[54];
            for (var entry : data.entrySet()) {
                if (!entry.getKey().matches("[0-9a-fA-F]{6}")) return null;
                int color = 0xff000000 | Integer.parseInt(entry.getKey(), 16);
                for (var value : entry.getValue().getAsJsonArray()) {
                    int slot = value.getAsInt();
                    if (slot < 0 || slot >= colors.length || occupied.get(slot)) return null;
                    occupied.set(slot);
                    colors[slot] = color;
                }
            }
            return colors;
        } catch (java.io.IOException | RuntimeException malformed) {
            return null;
        }
    }

    @Inject(method = "renderBg", at = @At("HEAD"), cancellable = true)
    private void bridge$drawSkin(GuiGraphics graphics, float partialTick, int mouseX, int mouseY, CallbackInfo callback) {
        var texture = bridge$skin();
        if (texture == null) return;
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xff302739);
        var slice = new UiStyledWindow.Slice(texture.toString(), 128, 128, 0, 0, 128, 128, 28, 28, 28, 28, 14);
        var bounds = new UiStyledLayout.Rect(leftPos, topPos, imageWidth, imageHeight);
        for (var patch : UiStyledLayout.slices(slice, bounds)) {
            graphics.blit(texture, patch.x(), patch.y(), patch.x() + patch.width(), patch.y() + patch.height(),
                    patch.u() / 128f, (patch.u() + patch.sourceWidth()) / 128f,
                    patch.v() / 128f, (patch.v() + patch.sourceHeight()) / 128f);
        }
        int topSlots = menu.getRowCount() * 9;
        for (int index = 0; index < menu.slots.size(); index++) {
            int border = index < topSlots && bridge$topColors != null ? bridge$topColors[index] : 0xff65566c;
            if (border == 0) continue;
            var slot = menu.slots.get(index);
            int x = leftPos + slot.x;
            int y = topPos + slot.y;
            graphics.fill(x - 1, y - 1, x + 17, y + 17, border);
            graphics.fill(x, y, x + 16, y + 16, 0xff211a29);
        }
        callback.cancel();
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        if (bridge$skin() == null) {
            super.renderLabels(graphics, mouseX, mouseY);
            return;
        }
        int titleLeft = titleLabelX + 4;
        var label = font.plainSubstrByWidth(getTitle().getString(), imageWidth - titleLeft - 12);
        graphics.drawString(font, label, titleLeft, titleLabelY, 0xfff0e2d4, false);
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xffddcbdc, false);
    }
}
