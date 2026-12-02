package dev.expertbridge.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;

import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.InputContext;
import dev.expertbridge.core.ContextInput;
import dev.expertbridge.core.InputEngine;
import dev.expertbridge.core.Profiles;
import dev.expertbridge.mixin.KeyMappingAccessor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Routes physical input and owns the local gesture, context and binding-capture state. */
final class ClientInputRouter {
    private static final Set<Integer> LOGGED_KEYS =
            Set.of(
                    GLFW.GLFW_KEY_LEFT_CONTROL,
                    GLFW.GLFW_KEY_RIGHT_CONTROL,
                    GLFW.GLFW_KEY_LEFT_SHIFT,
                    GLFW.GLFW_KEY_RIGHT_SHIFT,
                    GLFW.GLFW_KEY_F8);

    private InputEngine input = new InputEngine(250, 300, ClientBridge::sendInput);
    private final ContextInput contextInput =
            new ContextInput(
                    (id, type) -> {
                        var definition = ClientBridge.actions.get(id);
                        if (ClientBridge.active()
                                && definition != null
                                && !ClientBridge.hidden(definition)
                                && definition.events().contains(type)) {
                            ClientBridge.sendInput(id, type);
                        }
                    });
    private final Set<Integer> pressedModifiers = new HashSet<>();
    private final Set<Integer> capturedKeys = new LinkedHashSet<>();
    private List<InputContext> contexts = List.of();
    private long lastHeartbeat;

    void loadTiming(Profiles profiles) {
        reset();
        input =
                new InputEngine(
                        profiles.timing("double-press-ms", 250),
                        profiles.timing("hold-ms", 300),
                        ClientBridge::sendInput);
    }

    void reset() {
        input.reset();
        contextInput.reset();
    }

    void clearContexts() {
        contexts = List.of();
        contextInput.configure(List.of(), Map.of());
    }

    void contexts(List<InputContext> contexts) {
        contextInput.reset();
        this.contexts = contexts;
        ClientBridge.rebind();
    }

    void cancelCapture() {
        ClientBridge.capturing = null;
        capturedKeys.clear();
    }

    boolean routeKey(int key, int action, int modifiers) {
        var minecraft = Minecraft.getInstance();
        if (key > 0) {
            if (action == GLFW.GLFW_PRESS) pressedModifiers.add(key);
            if (action == GLFW.GLFW_RELEASE) pressedModifiers.remove(key);
        }
        if (Boolean.getBoolean("expertbridge.lab") && LOGGED_KEYS.contains(key)) {
            LogUtils.getLogger()
                    .info(
                            "BRIDGE_UI_MODIFIER key={} action={} modifiers={} active={}",
                            key,
                            action,
                            modifiers,
                            minecraft.isWindowActive());
        }
        boolean control =
                (modifiers & GLFW.GLFW_MOD_CONTROL) != 0
                        || pressedModifiers.contains(GLFW.GLFW_KEY_LEFT_CONTROL)
                        || pressedModifiers.contains(GLFW.GLFW_KEY_RIGHT_CONTROL);
        boolean shift =
                (modifiers & GLFW.GLFW_MOD_SHIFT) != 0
                        || pressedModifiers.contains(GLFW.GLFW_KEY_LEFT_SHIFT)
                        || pressedModifiers.contains(GLFW.GLFW_KEY_RIGHT_SHIFT);
        if (key == GLFW.GLFW_KEY_F8 && action == GLFW.GLFW_PRESS && control && shift) {
            ClientBridge.uiEnabled(false);
            pressedModifiers.clear();
            if (minecraft.player != null) {
                minecraft.player.displayClientMessage(ClientBridge.text("ui_emergency"), false);
            }
            return true;
        }
        boolean chat = minecraft.screen instanceof ChatScreen;
        updateContextScreen(minecraft, chat);
        if (minecraft.screen instanceof RemoteRadialScreen) {
            // GLFW still updates physical state; the screen polls release itself.
            // Do not let context-mode dispatch consume Escape or start gameplay here.
            input.reset();
            contextInput.reset();
            return false;
        }
        if (ClientBridge.active()
                && !(minecraft.screen instanceof BridgeScreen)
                && contextInput.key(key, action, chat)) {
            return true;
        }
        if (!chat) key(key, action);
        return false;
    }

    boolean scroll(double delta) {
        var minecraft = Minecraft.getInstance();
        if (!Double.isFinite(delta) || delta == 0) return false;
        if (InventoryUiOverlay.scroll(delta)) return true;
        if (ClientBridge.capturing != null && minecraft.screen instanceof BridgeScreen) {
            int wheel = delta > 0 ? -9 : -10;
            key(wheel, GLFW.GLFW_PRESS);
            key(wheel, GLFW.GLFW_RELEASE);
            return true;
        }
        return ClientBridge.active()
                && minecraft.screen == null
                && minecraft.isWindowActive()
                && (input.scroll(delta, ClientBridge.now())
                        || contextInput.scroll(delta, ClientBridge.now()));
    }

    void key(int key, int action) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null) return;
        if (minecraft.screen instanceof BridgeScreen screen && ClientBridge.capturing != null) {
            captureKey(screen, key, action);
            return;
        }
        if (key == GLFW.GLFW_KEY_F8 && action == GLFW.GLFW_PRESS && minecraft.screen == null) {
            reset();
            minecraft.setScreen(new BridgeScreen(false));
            return;
        }
        if (!ClientBridge.active()
                || minecraft.screen != null
                || minecraft.getOverlay() != null
                || !minecraft.isWindowActive()) {
            reset();
            return;
        }
        input.key(key, action, ClientBridge.now());
    }

    private void captureKey(BridgeScreen screen, int key, int action) {
        if (action == GLFW.GLFW_PRESS) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                cancelCapture();
                screen.refresh();
                return;
            }
            if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
                var definition = ClientBridge.actions.get(ClientBridge.capturing);
                if (definition != null) ClientBridge.bind(definition, List.of());
                cancelCapture();
                screen.refresh();
                return;
            }
            if (ActionDefinition.validKey(key) && capturedKeys.size() < 4) capturedKeys.add(key);
        }
        if (action == GLFW.GLFW_RELEASE && !capturedKeys.isEmpty()) {
            var definition = ClientBridge.actions.get(ClientBridge.capturing);
            if (definition != null) ClientBridge.bind(definition, List.copyOf(capturedKeys));
            cancelCapture();
            screen.refresh();
        }
    }

    void tick(Minecraft minecraft, long now) {
        updateContextScreen(minecraft, minecraft.screen instanceof ChatScreen);
        if (!minecraft.isWindowActive()) pressedModifiers.clear();
        if (minecraft.screen != null
                || !minecraft.isWindowActive()
                || minecraft.getOverlay() != null) {
            input.reset();
        } else {
            input.tick(now);
        }
        if (ClientBridge.active() && now - lastHeartbeat >= 250) {
            lastHeartbeat = now;
            var held = new HashSet<>(input.held());
            held.addAll(contextInput.held());
            if (!held.isEmpty())
                ClientBridge.send(
                        new dev.expertbridge.core.Wire.Held(
                                ClientBridge.epoch(), List.copyOf(held)));
        }
    }

    private void updateContextScreen(Minecraft minecraft, boolean chat) {
        contextInput.screen(
                chat,
                minecraft.screen != null && !chat,
                minecraft.isWindowActive() && minecraft.getOverlay() == null);
    }

    void rebind() {
        var actions = ClientBridge.actions;
        var visible =
                contexts.stream()
                        .filter(context -> actions.keySet().containsAll(context.actions()))
                        .toList();
        var bindings = new HashMap<ActionId, List<Integer>>();
        for (var action : actions.values()) {
            if (!ClientBridge.hidden(action))
                bindings.put(action.id(), ClientBridge.binding(action));
        }
        contextInput.configure(visible, bindings);
        var managed = contextInput.managed();
        input.configure(
                actions.values().stream()
                        .filter(
                                action ->
                                        !ClientBridge.hidden(action)
                                                && !managed.contains(action.id()))
                        .map(action -> new InputEngine.Bound(action, ClientBridge.binding(action)))
                        .toList());
        if (Minecraft.getInstance().screen instanceof BridgeScreen screen) screen.refresh();
    }

    static String keyName(int key) {
        if (key == -9) return "Wheel Up";
        if (key == -10) return "Wheel Down";
        if (key < 0) return "Mouse " + (-key);
        String value = GLFW.glfwGetKeyName(key, 0);
        return value == null
                ? switch (key) {
                    case GLFW.GLFW_KEY_LEFT_SHIFT -> "LShift";
                    case GLFW.GLFW_KEY_RIGHT_SHIFT -> "RShift";
                    case GLFW.GLFW_KEY_LEFT_CONTROL -> "LCtrl";
                    case GLFW.GLFW_KEY_RIGHT_CONTROL -> "RCtrl";
                    case GLFW.GLFW_KEY_LEFT_ALT -> "LAlt";
                    case GLFW.GLFW_KEY_RIGHT_ALT -> "RAlt";
                    default -> "Key " + key;
                }
                : value.toUpperCase(Locale.ROOT);
    }

    static ActionDefinition.Text label(ActionDefinition action) {
        var text = action.text(Minecraft.getInstance().options.languageCode);
        return new ActionDefinition.Text(
                Component.translatable(text.category()).getString(),
                Component.translatable(text.name()).getString(),
                Component.translatable(text.description()).getString());
    }

    static String conflicts(ActionDefinition action) {
        var keys = ClientBridge.binding(action);
        if (keys.isEmpty()) return "";
        var names = new ArrayList<String>();
        for (var other : ClientBridge.actions.values()) {
            if (!other.id().equals(action.id())
                    && !ClientBridge.hidden(other)
                    && new HashSet<>(ClientBridge.binding(other)).equals(new HashSet<>(keys))) {
                names.add(label(other).name());
            }
        }
        for (var mapping : Minecraft.getInstance().options.keyMappings) {
            var key = ((KeyMappingAccessor) (Object) mapping).bridge$key();
            int code =
                    key.getType() == InputConstants.Type.MOUSE
                            ? -1 - key.getValue()
                            : key.getValue();
            if (keys.contains(code))
                names.add(Component.translatable(mapping.getName()).getString());
        }
        if (keys.contains(GLFW.GLFW_KEY_F8)) names.add("ExpertBridge F8");
        return String.join(", ", names);
    }
}
