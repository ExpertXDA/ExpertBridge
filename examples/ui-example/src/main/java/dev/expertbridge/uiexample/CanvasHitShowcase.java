package dev.expertbridge.uiexample;

import dev.expertbridge.api.*;

import org.bukkit.entity.Player;

import java.util.*;

/** An independent, non-gameplay consumer of UI23 canvas hit areas and responsive centering. */
final class CanvasHitShowcase {
    static final ActionId TEMPLATE = new ActionId("showcase:canvas-input");

    private record State(int point, int clicks, long sequence) {}

    private final Map<UUID, State> states = new HashMap<>();

    private State state(UUID player) {
        return states.getOrDefault(player, new State(-1, 0, -1));
    }

    void clear(UUID player) {
        states.remove(player);
    }

    void clear() {
        states.clear();
    }

    void action(Uis.Owner owner, Uis.Action event, Player player) {
        if (!event.value().isEmpty()) return;
        int selected = -1;
        for (int i = 0; i < 12; i++) if (event.key().equals("grid.hit" + i)) selected = i;
        if (selected < 0 || selected == 5) return;
        var previous = states.get(event.player());
        var old = state(event.player());
        states.put(event.player(), new State(selected, old.clicks() + 1, event.sequence()));
        if (!owner.update(event.player(), event.session(), document(player))) {
            if (previous == null) states.remove(event.player());
            else states.put(event.player(), previous);
        }
    }

    UiDocument document(Player player) {
        var state = state(player.getUniqueId());
        boolean ru = player.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");
        var marks = new ArrayList<UiCanvas.Mark>();
        var grid = UiNodes.node("grid", UiDocument.Kind.CANVAS).size(300, 200);
        for (int i = 0; i < 12; i++) {
            var point = new UiCanvas.Point(.1 + (i % 4) * .8 / 3, .12 + (i / 4) * .76 / 2);
            boolean selected = state.point() == i;
            marks.add(
                    new UiCanvas.Mark(
                            "dot" + i,
                            UiCanvas.Shape.DOT,
                            List.of(point),
                            .018,
                            .006,
                            i == 5 ? 0xff555563 : selected ? 0xffeeaadd : 0xff81cad8,
                            UiCanvas.Motion.STILL));
            if (selected)
                marks.add(
                        new UiCanvas.Mark(
                                "selected",
                                UiCanvas.Shape.RING,
                                List.of(point),
                                .06,
                                .008,
                                0xffeeaadd,
                                new UiCanvas.Motion(
                                        List.of(
                                                new UiCanvas.Frame(0, 0, 0, 1, .65),
                                                new UiCanvas.Frame(700, 0, 0, 1.15, 1),
                                                new UiCanvas.Frame(1400, 0, 0, 1, .65)),
                                        true)));
            String key = "grid.hit" + i;
            grid.add(
                    UiNodes.node(key, UiDocument.Kind.BUTTON)
                            .at(point.x() * 300 - 10, point.y() * 200 - 9)
                            .size(20, 18)
                            .text(Integer.toString(i + 1))
                            .enabled(i != 5)
                            .tooltip(
                                    i == 5
                                            ? (ru ? "Недоступная точка" : "Unavailable point")
                                            : (ru ? "Выбрать точку " : "Select point ") + (i + 1))
                            .action(new ActionId("showcase:canvas-point"))
                            .actionVisual(selected, key, key, "◆", null)
                            .build());
        }
        grid.canvas(new UiCanvas.Scene(marks));
        grid.add(
                UiNodes.node("grid.layer", UiDocument.Kind.CANVAS)
                        .size(300, 200)
                        .canvas(
                                new UiCanvas.Scene(
                                        List.of(
                                                new UiCanvas.Mark(
                                                        "outline",
                                                        UiCanvas.Shape.PATH,
                                                        List.of(
                                                                new UiCanvas.Point(.1, .12),
                                                                new UiCanvas.Point(.9, .12),
                                                                new UiCanvas.Point(.9, .88),
                                                                new UiCanvas.Point(.1, .88),
                                                                new UiCanvas.Point(.1, .12)),
                                                        0,
                                                        .004,
                                                        0xff51476b,
                                                        UiCanvas.Motion.STILL))))
                        .build());
        var root =
                UiNodes.node("root", UiDocument.Kind.COLUMN)
                        .size(680, 300)
                        .text(ru ? "Калибровка схемы" : "Canvas calibration")
                        .presentation(UiPresentation.DEFAULTS)
                        .add(
                                UiNodes.node("heading", UiDocument.Kind.CARD)
                                        .size(680, 40)
                                        .text(ru ? "Точки и области клика" : "Points and hit areas")
                                        .enabled(false)
                                        .card(
                                                new UiCard(
                                                        ru
                                                                ? "Независимый пример SDK"
                                                                : "Independent SDK example",
                                                        "UI23",
                                                        0xffb48ad4,
                                                        false,
                                                        new UiCanvas.Scene(List.of())))
                                        .build(),
                                UiNodes.node("selection", UiDocument.Kind.TEXT)
                                        .size(680, 18)
                                        .text(
                                                (ru ? "Выбрано: " : "Selected: ")
                                                        + (state.point() + 1)
                                                        + (ru ? " · действий: " : " · actions: ")
                                                        + state.clicks())
                                        .build(),
                                UiNodes.node("viewport", UiDocument.Kind.SCROLL)
                                        .size(680, 200)
                                        .add(grid.build())
                                        .build(),
                                UiNodes.node("hint", UiDocument.Kind.TEXT)
                                        .size(680, 18)
                                        .text(
                                                ru
                                                        ? "Точка 6 недоступна. Размер кнопок сохраняется при смене масштаба."
                                                        : "Point 6 is unavailable. Buttons keep their size when the scale changes.")
                                        .build());
        if (state.sequence() >= 0)
            root.add(
                    UiNodes.node("replies", UiDocument.Kind.ACTION_FEEDBACK)
                            .actionReplies(
                                    List.of(
                                            new UiEffects.Receipt(
                                                    "grid.hit" + state.point(),
                                                    new UiEffects.Reply(
                                                            state.sequence(),
                                                            UiEffects.Outcome.ACCEPTED,
                                                            "selection",
                                                            ru
                                                                    ? "Точка выбрана."
                                                                    : "Point selected."))))
                            .build());
        return new UiDocument(TEMPLATE, 23, root.build());
    }
}
