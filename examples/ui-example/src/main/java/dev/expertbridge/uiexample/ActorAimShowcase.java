package dev.expertbridge.uiexample;

import dev.expertbridge.api.*;

import org.bukkit.entity.Player;

import java.util.*;

/** Independent UI24 directed equipment preview, without a gameplay or item mutation. */
final class ActorAimShowcase {
    static final ActionId TEMPLATE = new ActionId("showcase:actor-aim");

    private record State(
            int point, boolean off, boolean reduced, int clicks, long sequence, String source) {}

    private final Map<UUID, State> states = new HashMap<>();

    private State state(UUID id) {
        return states.getOrDefault(id, new State(-1, false, false, 0, -1, ""));
    }

    void clear(UUID id) {
        states.remove(id);
    }

    void clear() {
        states.clear();
    }

    void action(Uis.Owner owner, Uis.Action event, Player player) {
        if (!event.value().isEmpty()) return;
        var before = states.get(event.player());
        var old = state(event.player());
        State next;
        int point = -1;
        for (int i = 0; i < 5; i++) if (event.key().equals("aim.point" + i)) point = i;
        if (point >= 0)
            next =
                    new State(
                            point,
                            old.off(),
                            old.reduced(),
                            old.clicks() + 1,
                            event.sequence(),
                            event.key());
        else
            next =
                    switch (event.key()) {
                        case "aim.hand" ->
                                new State(
                                        old.point(),
                                        !old.off(),
                                        old.reduced(),
                                        old.clicks() + 1,
                                        event.sequence(),
                                        event.key());
                        case "aim.motion" ->
                                new State(
                                        old.point(),
                                        old.off(),
                                        !old.reduced(),
                                        old.clicks() + 1,
                                        event.sequence(),
                                        event.key());
                        case "aim.clear" ->
                                new State(
                                        -1,
                                        old.off(),
                                        old.reduced(),
                                        old.clicks() + 1,
                                        event.sequence(),
                                        event.key());
                        default -> null;
                    };
        if (next == null) return;
        states.put(event.player(), next);
        if (!owner.update(event.player(), event.session(), document(player))) {
            if (before == null) states.remove(event.player());
            else states.put(event.player(), before);
        }
    }

    UiDocument document(Player player) {
        var state = state(player.getUniqueId());
        boolean ru = player.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");
        var points =
                List.of(
                        new UiCanvas.Point(.12, .12),
                        new UiCanvas.Point(.88, .12),
                        new UiCanvas.Point(.12, .88),
                        new UiCanvas.Point(.88, .88),
                        new UiCanvas.Point(.5, .5));
        var grid = UiNodes.node("aim.grid", UiDocument.Kind.CANVAS).size(240, 220);
        var marks = new ArrayList<UiCanvas.Mark>();
        for (int i = 0; i < points.size(); i++) {
            var p = points.get(i);
            marks.add(
                    new UiCanvas.Mark(
                            "dot" + i,
                            UiCanvas.Shape.RING,
                            List.of(p),
                            .035,
                            .006,
                            i == state.point() ? 0xffff95c8 : 0xff79dfff,
                            UiCanvas.Motion.STILL));
            grid.add(
                    UiNodes.node("aim.point" + i, UiDocument.Kind.BUTTON)
                            .at(p.x() * 240 - 10, p.y() * 220 - 9)
                            .size(20, 18)
                            .text(Integer.toString(i + 1))
                            .action(new ActionId("showcase:aim-point"))
                            .actionVisual(i == state.point(), "aim.status", "aim.status", "◆", null)
                            .build());
        }
        var actor =
                UiNodes.node("aim.actor", UiDocument.Kind.ENTITY_PREVIEW)
                        .size(180, 220)
                        .entityAim(
                                new UiEntityAim(
                                        UiEntityPreview.self(List.of(), 0xffc494e2),
                                        state.point() < 0 ? "" : "aim.point" + state.point(),
                                        state.off()
                                                ? UiEntityAim.Arm.OFF_HAND
                                                : UiEntityAim.Arm.MAIN_HAND,
                                        240))
                        .build();
        var root =
                UiNodes.node("root", UiDocument.Kind.COLUMN)
                        .size(680, 330)
                        .text(ru ? "Направление руки" : "Directed arm")
                        .presentation(
                                new UiPresentation(
                                        UiPresentation.DEFAULT, state.reduced(), false, 0, 0))
                        .add(
                                UiNodes.node("aim.heading", UiDocument.Kind.CARD)
                                        .size(680, 38)
                                        .text(ru ? "Цель и снаряжение" : "Target and equipment")
                                        .enabled(false)
                                        .card(
                                                new UiCard(
                                                        ru
                                                                ? "Независимый SDK · только GUI-поза"
                                                                : "Independent SDK · GUI pose only",
                                                        "UI24",
                                                        0xffc494e2,
                                                        false,
                                                        new UiCanvas.Scene(List.of())))
                                        .build(),
                                UiNodes.node("aim.status", UiDocument.Kind.TEXT)
                                        .size(680, 18)
                                        .text(
                                                (ru ? "Точка: " : "Point: ")
                                                        + (state.point() + 1)
                                                        + (ru ? " · действий: " : " · actions: ")
                                                        + state.clicks())
                                        .build(),
                                UiNodes.node("aim.viewport", UiDocument.Kind.SCROLL)
                                        .size(680, 220)
                                        .add(
                                                UiNodes.node("aim.scene", UiDocument.Kind.ROW)
                                                        .size(680, 220)
                                                        .add(
                                                                actor,
                                                                grid.canvas(
                                                                                new UiCanvas.Scene(
                                                                                        marks))
                                                                        .build())
                                                        .build())
                                        .build(),
                                UiNodes.node("aim.navigation", UiDocument.Kind.ROW)
                                        .size(680, 24)
                                        .add(
                                                UiNodes.node("aim.hand", UiDocument.Kind.BUTTON)
                                                        .size(220, 24)
                                                        .text(
                                                                ru
                                                                        ? (state.off()
                                                                                ? "Рука: вторая"
                                                                                : "Рука: основная")
                                                                        : (state.off()
                                                                                ? "Off hand"
                                                                                : "Main hand"))
                                                        .action(new ActionId("showcase:aim-hand"))
                                                        .build(),
                                                UiNodes.node("aim.motion", UiDocument.Kind.BUTTON)
                                                        .size(220, 24)
                                                        .text(
                                                                ru
                                                                        ? (state.reduced()
                                                                                ? "Движение: выкл."
                                                                                : "Движение: вкл.")
                                                                        : (state.reduced()
                                                                                ? "Motion off"
                                                                                : "Motion on"))
                                                        .action(new ActionId("showcase:aim-motion"))
                                                        .build(),
                                                UiNodes.node("aim.clear", UiDocument.Kind.BUTTON)
                                                        .size(220, 24)
                                                        .text(ru ? "Снять цель" : "Clear target")
                                                        .action(new ActionId("showcase:aim-clear"))
                                                        .build())
                                        .build());
        if (state.sequence() >= 0)
            root.add(
                    UiNodes.node("aim.replies", UiDocument.Kind.ACTION_FEEDBACK)
                            .actionReplies(
                                    List.of(
                                            new UiEffects.Receipt(
                                                    state.source(),
                                                    new UiEffects.Reply(
                                                            state.sequence(),
                                                            UiEffects.Outcome.ACCEPTED,
                                                            "aim.status",
                                                            ru
                                                                    ? "Выбор применён."
                                                                    : "Selection applied."))))
                            .build());
        return new UiDocument(TEMPLATE, 24, root.build());
    }
}
