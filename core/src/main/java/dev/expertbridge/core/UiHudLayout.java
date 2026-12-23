package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.UiHudPlacement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Packs HUD viewports with a stable priority order and no overlap. */
public final class UiHudLayout {
    private static final int GAP = 4;

    private UiHudLayout() {}

    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }

        private boolean touches(Rect other) {
            return x < other.right() + GAP && right() + GAP > other.x
                    && y < other.bottom() + GAP && bottom() + GAP > other.y;
        }
    }

    public static Map<ActionId, Rect> place(int width, int height, Map<ActionId, UiHudPlacement> requests,
                                           List<Rect> reserved) {
        var occupied = new ArrayList<>(reserved);
        var result = new LinkedHashMap<ActionId, Rect>();
        var order = Comparator.<Map.Entry<ActionId, UiHudPlacement>>comparingInt(entry -> entry.getValue().priority())
                .reversed().thenComparing(Map.Entry::getKey);
        for (var entry : requests.entrySet().stream().sorted(order).toList()) {
            var request = entry.getValue();
            int margin = request.margin();
            int w = request.width(), h = request.height();
            if (w + 2 * margin > width || h + 2 * margin > height) continue;
            if (request.position() != null) {
                var placed = customPosition(width, height, request, occupied);
                if (placed != null) {
                    occupied.add(placed);
                    result.put(entry.getKey(), placed);
                }
                continue;
            }
            int x = switch (request.anchor()) {
                case TOP_LEFT, BOTTOM_LEFT -> margin;
                case TOP_CENTER, BOTTOM_CENTER -> (width - w) / 2;
                case TOP_RIGHT, BOTTOM_RIGHT -> width - margin - w;
            };
            boolean up = switch (request.anchor()) {
                case BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT -> true;
                default -> false;
            };
            int y = up ? height - margin - h : margin;
            while (y >= margin && y + h <= height - margin) {
                var candidate = new Rect(x, y, w, h);
                int next = y;
                for (var other : occupied) {
                    if (candidate.touches(other)) {
                        next = up ? Math.min(next, other.y() - GAP - h) : Math.max(next, other.bottom() + GAP);
                    }
                }
                if (y == next) {
                    occupied.add(candidate);
                    result.put(entry.getKey(), candidate);
                    break;
                }
                y = next;
            }
        }
        return result;
    }

    private static Rect customPosition(int width, int height, UiHudPlacement request, List<Rect> occupied) {
        int margin = request.margin(), w = request.width(), h = request.height();
        int maxX = width - margin - w, maxY = height - margin - h;
        int wantedX = margin + Math.round((maxX - margin) * request.position().x() / 100f);
        int wantedY = margin + Math.round((maxY - margin) * request.position().y() / 100f);
        var excluded = new ArrayList<>(occupied);
        excluded.add(new Rect(width / 2 - 12, height / 2 - 12, 24, 24));
        excluded.add(new Rect(width / 2 - 96, Math.max(0, height - 42), 192, 42));
        var xSlots = new java.util.LinkedHashSet<>(List.of(wantedX, margin, maxX));
        var ySlots = new java.util.LinkedHashSet<>(List.of(wantedY, margin, maxY));
        for (var other : excluded) {
            xSlots.add(Math.clamp(other.x() - GAP - w, margin, maxX));
            xSlots.add(Math.clamp(other.right() + GAP, margin, maxX));
            ySlots.add(Math.clamp(other.y() - GAP - h, margin, maxY));
            ySlots.add(Math.clamp(other.bottom() + GAP, margin, maxY));
        }
        Rect nearest = null;
        long closest = Long.MAX_VALUE;
        for (int x : xSlots) for (int y : ySlots) {
            long dx = (long) x - wantedX, dy = (long) y - wantedY;
            long distance = dx * dx + dy * dy;
            if (distance >= closest) continue;
            var candidate = new Rect(x, y, w, h);
            if (excluded.stream().noneMatch(candidate::touches)) {
                nearest = candidate;
                closest = distance;
            }
        }
        return nearest;
    }
}
