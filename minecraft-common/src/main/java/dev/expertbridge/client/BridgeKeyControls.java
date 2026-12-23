package dev.expertbridge.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Function;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/** Entry points shared by the native key bindings menu and the configured shortcut. */
public final class BridgeKeyControls {
    private static final KeyMapping OPEN = new KeyMapping(
            "key.expertbridge.open_controls",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("expertbridge", "controls")));
    private static final KeyMapping TALK = new KeyMapping(
            "key.expertbridge.push_to_talk", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, OPEN.getCategory());

    private static Function<String, String> modNames = ignored -> null;

    private BridgeKeyControls() {}

    public static KeyMapping openMapping() {
        return OPEN;
    }

    public static KeyMapping talkMapping() { return TALK; }

    static boolean talking(Minecraft client) {
        if (TALK.isDown()) return true;
        if (client.screen == null || TALK.isUnbound()) return false;
        var key = InputConstants.getKey(TALK.saveString());
        long window = client.getWindow().handle();
        return switch (key.getType()) {
            case KEYSYM -> GLFW.glfwGetKey(window, key.getValue()) == GLFW.GLFW_PRESS;
            case MOUSE -> GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
            default -> false;
        };
    }

    public static void modNames(Function<String, String> lookup) {
        modNames = lookup;
    }

    static String knownModName(String id) {
        return modNames.apply(id);
    }

    public static void open(Screen parent) {
        ClientBridge.resetControlCapture();
        Minecraft.getInstance().setScreen(new BridgeScreen(false, parent));
    }

    public static boolean keyboard(long window, int action, KeyEvent event) {
        if ((action == GLFW.GLFW_PRESS || action == GLFW.GLFW_REPEAT)
                && (event.modifiers() & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) != 0) {
            var client = Minecraft.getInstance();
            if (ClientBridge.active() && ClientBridge.uiEnabled() && client.getWindow().handle() == window
                    && client.isWindowActive() && client.getOverlay() == null
                    && client.screen instanceof RemoteUiScreen screen
                    && screen.shortcut(event, action == GLFW.GLFW_PRESS)) return true;
        }
        return action == GLFW.GLFW_PRESS && !OPEN.isUnbound() && OPEN.matches(event)
                && openShortcut(window);
    }

    public static boolean mouse(long window, int action, MouseButtonInfo button) {
        return action == GLFW.GLFW_PRESS && !OPEN.isUnbound()
                && OPEN.matchesMouse(new MouseButtonEvent(0, 0, button)) && openShortcut(window);
    }

    private static boolean openShortcut(long window) {
        var client = Minecraft.getInstance();
        if (client.getWindow().handle() != window || !client.isWindowActive() || client.player == null
                || client.screen != null || client.getOverlay() != null) return false;
        open(null);
        return true;
    }
}
