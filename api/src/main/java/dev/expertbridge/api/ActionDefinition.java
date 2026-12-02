package dev.expertbridge.api;

import java.util.*;

public record ActionDefinition(
        ActionId id,
        String category,
        String name,
        String description,
        Set<EventType> events,
        List<Integer> recommendedKeys,
        Scope scope,
        Map<String, Text> translations) {
    public record Text(String category, String name, String description) {
        public Text {
            category = check(category, 96);
            name = check(name, 160);
            description = check(description, 512);
        }
    }

    public ActionDefinition(
            ActionId id,
            String category,
            String name,
            String description,
            Set<EventType> events,
            List<Integer> keys,
            Scope scope) {
        this(id, category, name, description, events, keys, scope, Map.of());
    }

    public ActionDefinition localized(
            String language, String category, String name, String description) {
        var next = new HashMap<>(translations);
        next.put(language, new Text(category, name, description));
        return new ActionDefinition(
                id,
                this.category,
                this.name,
                this.description,
                events,
                recommendedKeys,
                scope,
                next);
    }

    public Text text(String language) {
        return translations.getOrDefault(
                language,
                translations.getOrDefault("en_us", new Text(category, name, description)));
    }

    public ActionDefinition {
        Objects.requireNonNull(id);
        Objects.requireNonNull(scope);
        category = check(category, 96);
        name = check(name, 160);
        description = check(description, 512);
        translations = Map.copyOf(translations);
        if (translations.size() > 2
                || translations.keySet().stream()
                        .anyMatch(k -> !Set.of("ru_ru", "en_us").contains(k)))
            throw new IllegalArgumentException("Supported action languages: ru_ru, en_us");
        events = Set.copyOf(events);
        recommendedKeys = List.copyOf(recommendedKeys);
        if (events.isEmpty()
                || recommendedKeys.size() > 4
                || recommendedKeys.stream().distinct().count() != recommendedKeys.size()
                || recommendedKeys.stream().anyMatch(k -> !validKey(k)))
            throw new IllegalArgumentException("Invalid action events/keys");
    }

    private static String check(String s, int max) {
        Objects.requireNonNull(s);
        if (s.isBlank() || s.length() > max || s.chars().anyMatch(c -> c < 32))
            throw new IllegalArgumentException("Invalid action text");
        return s;
    }

    // Positive GLFW keys; mouse buttons -1..-8, wheel up/down -9/-10. No character text.
    public static boolean validKey(int key) {
        return (key >= 32 && key <= 348) || (key >= -10 && key <= -1);
    }
}
