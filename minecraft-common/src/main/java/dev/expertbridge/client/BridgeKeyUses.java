package dev.expertbridge.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.expertbridge.api.ActionDefinition;
import dev.expertbridge.api.EventType;
import dev.expertbridge.mixin.KeyMappingAccessor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** A physical key can be shared by several actions in different contexts. */
final class BridgeKeyUses {
    record Use(boolean bridge, Component owner, Component action, String interaction) {
        String label() {
            return owner.getString() + " · " + action.getString();
        }

        Component details() {
            return Component.literal(interaction.isEmpty() ? label() : label() + " · " + interaction);
        }
    }

    private static final Component MINECRAFT = Component.literal("Minecraft");
    private static final Set<String> VANILLA_BINDINGS = Set.of(
            "key.attack", "key.use", "key.forward", "key.left", "key.back", "key.right", "key.jump",
            "key.sneak", "key.sprint", "key.drop", "key.inventory", "key.chat", "key.playerlist",
            "key.pickItem", "key.command", "key.socialInteractions", "key.screenshot", "key.togglePerspective",
            "key.smoothCamera", "key.fullscreen", "key.spectatorOutlines", "key.swapOffhand",
            "key.saveToolbarActivator", "key.loadToolbarActivator", "key.advancements",
            "key.quickActions", "key.spectatorHotbar");
    private static final Set<Integer> EMERGENCY_KEYS = Set.of(
            GLFW.GLFW_KEY_F8, GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL,
            GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT);

    private BridgeKeyUses() {}

    static List<Use> forKey(int code) {
        List<Use> results = new ArrayList<>();
        ClientBridge.actions.values().stream()
                .filter(action -> !ClientBridge.hidden(action) && ClientBridge.binding(action).contains(code))
                .sorted((a, b) -> a.id().compareTo(b.id()))
                .forEach(action -> results.add(bridge(action)));
        for (var mapping : Minecraft.getInstance().options.keyMappings) {
            if (matches(mapping, code)) results.add(nativeUse(mapping));
        }
        if (EMERGENCY_KEYS.contains(code)) {
            results.add(new Use(true, Component.literal("ExpertBridge"),
                    ClientBridge.text("keymap_emergency"), "Ctrl + Shift + F8"));
        }
        return List.copyOf(results);
    }

    static String conflicts(ActionDefinition action) {
        var keys = new HashSet<>(ClientBridge.binding(action));
        if (keys.isEmpty()) return "";
        Set<String> names = new java.util.LinkedHashSet<>();
        ClientBridge.actions.values().stream()
                .filter(other -> !other.id().equals(action.id()) && !ClientBridge.hidden(other))
                .filter(other -> keys.equals(new HashSet<>(ClientBridge.binding(other))))
                .sorted((a, b) -> a.id().compareTo(b.id()))
                .forEach(other -> names.add(bridge(other).label()));
        for (var mapping : Minecraft.getInstance().options.keyMappings) {
            if (keys.stream().anyMatch(code -> matches(mapping, code))) names.add(nativeUse(mapping).label());
        }
        if (keys.contains(GLFW.GLFW_KEY_F8)
                && (keys.contains(GLFW.GLFW_KEY_LEFT_SHIFT) || keys.contains(GLFW.GLFW_KEY_RIGHT_SHIFT))
                && (keys.contains(GLFW.GLFW_KEY_LEFT_CONTROL) || keys.contains(GLFW.GLFW_KEY_RIGHT_CONTROL))) {
            names.add("ExpertBridge · " + ClientBridge.text("keymap_emergency").getString());
        }
        return String.join(", ", names);
    }

    static Component owner(ActionDefinition action) {
        return owner(action.id().value().split(":", 2)[0]);
    }

    private static Use bridge(ActionDefinition action) {
        String chord = ClientBridge.binding(action).stream().map(ClientBridge::keyName)
                .collect(Collectors.joining(" + "));
        String events = action.events().stream().sorted().map(BridgeKeyUses::event)
                .collect(Collectors.joining(", "));
        return new Use(true, owner(action), Component.literal(ClientBridge.label(action).name()),
                chord + " · " + events);
    }

    private static String event(EventType type) {
        return ClientBridge.text("keymap_event_" + type.name().toLowerCase(Locale.ROOT)).getString();
    }

    private static Use nativeUse(KeyMapping mapping) {
        return new Use(mapping == BridgeKeyControls.openMapping(), owner(mapping),
                Component.translatable(mapping.getName()), mapping.getCategory().label().getString());
    }

    private static Component owner(KeyMapping mapping) {
        String category = mapping.getCategory().id().getNamespace();
        if (!category.equals("minecraft")) return owner(category);
        String name = mapping.getName();
        if (VANILLA_BINDINGS.contains(name) || name.startsWith("key.hotbar.") || name.startsWith("key.debug.")) {
            return MINECRAFT;
        }
        if (name.startsWith("key.")) {
            String[] parts = name.split("\\.", 3);
            if (parts.length == 3 && BridgeKeyControls.knownModName(parts[1]) != null) return owner(parts[1]);
        }
        return ClientBridge.text("keymap_unknown_owner");
    }

    private static Component owner(String id) {
        String name = BridgeKeyControls.knownModName(id);
        return Component.literal(name == null || name.equals(id) ? id : name + " (" + id + ")");
    }

    private static boolean matches(KeyMapping mapping, int code) {
        if (mapping.isUnbound()) return false;
        var key = ((KeyMappingAccessor) (Object) mapping).bridge$key();
        return switch (key.getType()) {
            case MOUSE -> code >= -8 && code <= -1 && key.getValue() == -1 - code;
            case KEYSYM -> key.getValue() == code;
            case SCANCODE -> code > 0 && key.getValue() == GLFW.glfwGetKeyScancode(code);
        };
    }
}
