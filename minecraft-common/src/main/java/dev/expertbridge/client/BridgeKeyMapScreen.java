package dev.expertbridge.client;

import static org.lwjgl.glfw.GLFW.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Keyboard layout with native focus and a list of the selected key's uses. */
final class BridgeKeyMapScreen extends Screen {
    private static final int BASE = 0xff201e2b;
    private static final int BRIDGE = 0xff79dfff;
    private static final int CLIENT = 0xffd1b8ff;
    private static final int SHARED = 0xffff95c8;
    private static final int FREE = 0xff858396;
    private static final int TEXT = 0xfff7f4ff;

    private static final int[][] KEYBOARD = {
        {GLFW_KEY_ESCAPE, GLFW_KEY_F1, GLFW_KEY_F2, GLFW_KEY_F3, GLFW_KEY_F4, GLFW_KEY_F5, GLFW_KEY_F6, GLFW_KEY_F7,
            GLFW_KEY_F8, GLFW_KEY_F9, GLFW_KEY_F10, GLFW_KEY_F11, GLFW_KEY_F12},
        {GLFW_KEY_GRAVE_ACCENT, GLFW_KEY_1, GLFW_KEY_2, GLFW_KEY_3, GLFW_KEY_4, GLFW_KEY_5, GLFW_KEY_6, GLFW_KEY_7,
            GLFW_KEY_8, GLFW_KEY_9, GLFW_KEY_0, GLFW_KEY_MINUS, GLFW_KEY_EQUAL, GLFW_KEY_BACKSPACE},
        {GLFW_KEY_TAB, GLFW_KEY_Q, GLFW_KEY_W, GLFW_KEY_E, GLFW_KEY_R, GLFW_KEY_T, GLFW_KEY_Y, GLFW_KEY_U,
            GLFW_KEY_I, GLFW_KEY_O, GLFW_KEY_P, GLFW_KEY_LEFT_BRACKET, GLFW_KEY_RIGHT_BRACKET, GLFW_KEY_BACKSLASH},
        {GLFW_KEY_CAPS_LOCK, GLFW_KEY_A, GLFW_KEY_S, GLFW_KEY_D, GLFW_KEY_F, GLFW_KEY_G, GLFW_KEY_H,
            GLFW_KEY_J, GLFW_KEY_K, GLFW_KEY_L, GLFW_KEY_SEMICOLON, GLFW_KEY_APOSTROPHE, GLFW_KEY_ENTER},
        {GLFW_KEY_LEFT_SHIFT, GLFW_KEY_Z, GLFW_KEY_X, GLFW_KEY_C, GLFW_KEY_V, GLFW_KEY_B, GLFW_KEY_N,
            GLFW_KEY_M, GLFW_KEY_COMMA, GLFW_KEY_PERIOD, GLFW_KEY_SLASH, GLFW_KEY_RIGHT_SHIFT},
        {GLFW_KEY_LEFT_CONTROL, GLFW_KEY_LEFT_SUPER, GLFW_KEY_LEFT_ALT, GLFW_KEY_SPACE,
            GLFW_KEY_RIGHT_ALT, GLFW_KEY_RIGHT_SUPER, GLFW_KEY_MENU, GLFW_KEY_RIGHT_CONTROL}
    };
    private static final int[][] EXTRA = {
        {GLFW_KEY_F13, GLFW_KEY_F14, GLFW_KEY_F15, GLFW_KEY_F16, GLFW_KEY_F17, GLFW_KEY_F18, GLFW_KEY_F19,
            GLFW_KEY_F20, GLFW_KEY_F21, GLFW_KEY_F22, GLFW_KEY_F23, GLFW_KEY_F24, GLFW_KEY_F25},
        {GLFW_KEY_PRINT_SCREEN, GLFW_KEY_SCROLL_LOCK, GLFW_KEY_PAUSE, GLFW_KEY_INSERT, GLFW_KEY_HOME, GLFW_KEY_PAGE_UP,
            GLFW_KEY_DELETE, GLFW_KEY_END, GLFW_KEY_PAGE_DOWN},
        {GLFW_KEY_LEFT, GLFW_KEY_UP, GLFW_KEY_DOWN, GLFW_KEY_RIGHT, -1, -2, -3, -4, -5, -6, -7, -8, -9, -10},
        {GLFW_KEY_NUM_LOCK, GLFW_KEY_KP_DIVIDE, GLFW_KEY_KP_MULTIPLY, GLFW_KEY_KP_SUBTRACT, GLFW_KEY_KP_ADD,
            GLFW_KEY_KP_EQUAL, GLFW_KEY_KP_ENTER},
        {GLFW_KEY_KP_7, GLFW_KEY_KP_8, GLFW_KEY_KP_9, GLFW_KEY_KP_4, GLFW_KEY_KP_5, GLFW_KEY_KP_6,
            GLFW_KEY_KP_1, GLFW_KEY_KP_2, GLFW_KEY_KP_3, GLFW_KEY_KP_0, GLFW_KEY_KP_DECIMAL}
    };

    private final Screen parent;
    private final Map<Integer, List<BridgeKeyUses.Use>> assignments = new HashMap<>();
    private final Map<Integer, KeyCap> caps = new HashMap<>();
    private boolean extra;
    private int selected = GLFW_KEY_W;
    private int left, panelWidth, detailsY, scroll, lines, refreshTicks;
    private Button previous, next;

    BridgeKeyMapScreen(Screen parent) {
        super(ClientBridge.text("keymap"));
        this.parent = parent;
    }

    @Override protected void init() {
        panelWidth = Math.min(width - 24, 620);
        left = (width - panelWidth) / 2;
        int[][] layout = extra ? EXTRA : KEYBOARD;
        int keyHeight = Math.max(10, Math.min(23, (height - 111) / layout.length - 3));
        int rowStep = keyHeight + 3;
        caps.clear();
        refreshAssignments();
        addRenderableWidget(Button.builder(ClientBridge.text("keymap_keyboard"), button -> show(false))
                .bounds(left, 29, panelWidth / 2 - 2, 18).build()).active = extra;
        addRenderableWidget(Button.builder(ClientBridge.text("keymap_extra"), button -> show(true))
                .bounds(left + panelWidth / 2 + 2, 29, panelWidth / 2 - 2, 18).build()).active = !extra;

        for (int row = 0; row < layout.length; row++) {
            int[] codes = layout[row];
            float total = 0;
            for (int code : codes) total += span(code);
            float cursor = 0;
            for (int code : codes) {
                int x = left + Math.round(panelWidth * cursor / total);
                cursor += span(code);
                int right = left + Math.round(panelWidth * cursor / total);
                var cap = new KeyCap(code, x, 54 + row * rowStep, right - x - 2, keyHeight);
                cap.updateTooltip();
                caps.put(code, addRenderableWidget(cap));
            }
        }
        detailsY = 54 + layout.length * rowStep;
        lines = Math.max(1, (height - detailsY - 46) / 11);
        previous = addRenderableWidget(Button.builder(Component.literal("↑"), button -> scroll(-1))
                .bounds(left + panelWidth - 44, detailsY, 20, 16).build());
        next = addRenderableWidget(Button.builder(Component.literal("↓"), button -> scroll(1))
                .bounds(left + panelWidth - 22, detailsY, 20, 16).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(width / 2 - 48, height - 24, 96, 18).build());
        scroll(0);
    }

    private void show(boolean showExtra) {
        extra = showExtra;
        selected = showExtra ? -1 : GLFW_KEY_W;
        scroll = 0;
        rebuildWidgets();
    }

    private void select(int code) {
        selected = code;
        scroll = 0;
        scroll(0);
    }

    private void scroll(int change) {
        int maximum = Math.max(0, assignments.getOrDefault(selected, List.of()).size() - lines);
        scroll = Math.clamp(scroll + change, 0, maximum);
        previous.active = scroll > 0;
        next.active = scroll < maximum;
    }

    private void refreshAssignments() {
        assignments.clear();
        for (int[] row : extra ? EXTRA : KEYBOARD) {
            for (int key : row) assignments.put(key, BridgeKeyUses.forKey(key));
        }
        caps.values().forEach(KeyCap::updateTooltip);
    }

    @Override public void tick() {
        if (++refreshTicks % 20 == 0) {
            refreshAssignments();
            scroll(0);
        }
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (y >= detailsY && y < height - 24 && vertical != 0) {
            scroll(vertical > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xff11101a);
        graphics.fill(left, detailsY + 16, left + panelWidth, height - 27, BASE);
        graphics.drawCenteredString(font, title, width / 2, 11, TEXT);
        var uses = assignments.getOrDefault(selected, List.of());
        var heading = ClientBridge.text("keymap_selection", keyName(selected), status(uses));
        graphics.drawString(font, font.plainSubstrByWidth(heading.getString(), panelWidth - 49),
                left, detailsY + 5, accent(uses));
        if (uses.isEmpty()) {
            graphics.drawString(font, ClientBridge.text("keymap_no_actions"), left + 4, detailsY + 19, TEXT);
        }
        for (int index = scroll; index < Math.min(scroll + lines, uses.size()); index++) {
            var use = uses.get(index);
            int y = detailsY + 19 + (index - scroll) * 11;
            graphics.drawString(font, font.plainSubstrByWidth(use.details().getString(), panelWidth - 8),
                    left + 4, y, TEXT);
            if (mouseX >= left && mouseX < left + panelWidth && mouseY >= y && mouseY < y + 11) {
                graphics.setTooltipForNextFrame(font, use.details(), mouseX, mouseY);
            }
        }
        super.render(graphics, mouseX, mouseY, delta);
    }

    @Override public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    private static boolean shared(List<BridgeKeyUses.Use> uses) {
        return uses.stream().anyMatch(BridgeKeyUses.Use::bridge)
                && uses.stream().anyMatch(entry -> !entry.bridge());
    }

    private static int accent(List<BridgeKeyUses.Use> uses) {
        if (uses.isEmpty()) return FREE;
        if (shared(uses)) return SHARED;
        return uses.getFirst().bridge() ? BRIDGE : CLIENT;
    }

    private static Component status(List<BridgeKeyUses.Use> uses) {
        if (uses.isEmpty()) return ClientBridge.text("keymap_free");
        if (shared(uses)) return ClientBridge.text("keymap_shared");
        return ClientBridge.text(uses.getFirst().bridge() ? "keymap_bridge" : "keymap_game");
    }

    private static float span(int code) {
        return switch (code) {
            case GLFW_KEY_SPACE -> 5.3f;
            case GLFW_KEY_BACKSPACE, GLFW_KEY_TAB, GLFW_KEY_ENTER, GLFW_KEY_CAPS_LOCK,
                 GLFW_KEY_LEFT_SHIFT, GLFW_KEY_RIGHT_SHIFT -> 1.7f;
            default -> 1;
        };
    }

    private static String keyName(int code) {
        return switch (code) {
            case GLFW_KEY_ESCAPE -> "Esc";
            case GLFW_KEY_BACKSPACE -> "Back";
            case GLFW_KEY_ENTER -> "Enter";
            case GLFW_KEY_CAPS_LOCK -> "Caps";
            case GLFW_KEY_TAB -> "Tab";
            case GLFW_KEY_LEFT_SHIFT, GLFW_KEY_RIGHT_SHIFT -> "Shift";
            case GLFW_KEY_LEFT_CONTROL, GLFW_KEY_RIGHT_CONTROL -> "Ctrl";
            case GLFW_KEY_LEFT_ALT, GLFW_KEY_RIGHT_ALT -> "Alt";
            case GLFW_KEY_LEFT_SUPER, GLFW_KEY_RIGHT_SUPER -> "Win";
            case GLFW_KEY_SPACE -> "Space";
            case -9 -> "W↑";
            case -10 -> "W↓";
            case GLFW_KEY_LEFT -> "\u2190";
            case GLFW_KEY_UP -> "\u2191";
            case GLFW_KEY_RIGHT -> "\u2192";
            case GLFW_KEY_DOWN -> "\u2193";
            default -> code >= GLFW_KEY_F1 && code <= GLFW_KEY_F25 ? "F" + (1 + code - GLFW_KEY_F1)
                    : code < 0 ? "M" + (-code) : ClientBridge.keyName(code);
        };
    }

    private final class KeyCap extends Button {
        private final int key;

        KeyCap(int key, int x, int y, int width, int height) {
            super(x, y, width, height, Component.literal(keyName(key)), button -> select(key), DEFAULT_NARRATION);
            this.key = key;
        }

        @Override protected void renderContents(GuiGraphics graphics, int x, int y, float delta) {
            var uses = assignments.getOrDefault(key, List.of());
            int color = accent(uses);
            int left = getX();
            int top = getY();
            boolean emphasized = key == selected || isHoveredOrFocused();
            graphics.fill(left, top, left + width, top + height, emphasized ? color : 0xff414052);
            graphics.fill(left + 1, top + 1, left + width - 1, top + height - 3, BASE);
            graphics.fill(left + 1, top + height - 3, left + width - 1, top + height - 1, 0xff15141e);
            graphics.fill(left + 2, top + 1, left + width - 2, top + 2, color);
            int available = Math.max(1, width - 4);
            graphics.drawCenteredString(font, font.plainSubstrByWidth(getMessage().getString(), available),
                    left + width / 2, top + (height - 8) / 2 - 1, TEXT);
        }

        private void updateTooltip() {
            var uses = assignments.getOrDefault(key, List.of());
            setTooltip(Tooltip.create(Component.literal(getMessage().getString() + " · " + status(uses).getString())));
        }
    }
}
