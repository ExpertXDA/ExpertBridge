package dev.expertbridge.contentdemo;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiHudPlacement;
import dev.expertbridge.api.UiHudProgram;
import dev.expertbridge.api.UiMap;
import dev.expertbridge.api.UiNodes;
import dev.expertbridge.api.UiPresentation;
import dev.expertbridge.api.UiStyledWindow;
import dev.expertbridge.api.UiWidgetPresentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;

final class DemoViews {
    static final String NS = "bridgecontent";
    static final String STYLE_NS = "bridgecontent_style";
    static final ActionId STYLE = new ActionId(STYLE_NS + ":style");
    static final String COMPANION_NS = "bridgecontent_signal";
    static final ActionId STATION = id("station"), SLOTS = id("slots"), HUD = id("hud"), MAP = id("map");
    static final ActionId SIGNAL = new ActionId(COMPANION_NS + ":hud");

    private DemoViews() {}

    static ActionId id(String local) { return new ActionId(NS + ":" + local); }

    static UiDocument station(StationState state, long now, String feedback) {
        var root = UiNodes.node("workbench", UiDocument.Kind.COLUMN).size(312, 145)
                .tooltip(UiDocument.COMPACT_WINDOW).insets(6, 0, 6, 0, 4).text("Fabrication bench");
        root.add(UiNodes.node("recipe", UiDocument.Kind.DROPDOWN).size(312, 22)
                .choices(List.of(new UiDocument.Option("0", "Copper coil", true),
                        new UiDocument.Option("1", "Quartz prism", true)), Integer.toString(state.recipe()))
                .text("Recipe").tooltip("Choose the recipe").action(id("recipe")).enabled(!state.working()).build());
        var slots = UiNodes.node("preview", UiDocument.Kind.ROW).size(312, 47)
                .add(bin("input", "Copper", Material.COPPER_INGOT, state.copper(),
                        "Uses " + state.selected().copper + " per item", "load_copper", "Load copper"))
                .add(bin("catalyst", "Quartz", Material.QUARTZ, state.quartz(),
                        "Uses " + state.selected().quartz + " per item", "load_quartz", "Load quartz"))
                .add(bin("product", "Output", state.output() == 0 ? state.selected().result : state.product().result,
                        state.output(), "Finished items", "collect", "Collect"));
        root.add(slots.build());
        root.add(UiNodes.node("controls", UiDocument.Kind.ROW).size(312, 22)
                .add(UiNodes.node("amount.label", UiDocument.Kind.TEXT).size(75, 20).text("Batch size").build())
                .add(UiNodes.node("amount", UiDocument.Kind.NUMBER_FIELD).size(65, 20).text("Quantity")
                        .tooltip("Items per batch, from 1 to 8").number(state.amount(), 1, StationState.MAX_BATCH, 1)
                        .action(id("amount")).enabled(!state.working()).build())
                .add(UiNodes.node("produce", UiDocument.Kind.BUTTON).size(150, 19)
                        .text(state.working() ? "Processing…" : "Start batch").action(id("produce"))
                        .enabled(!state.working()).tooltip(state.refusal()).build())
                .build());
        root.add(UiNodes.node("progress", UiDocument.Kind.PROGRESS).size(312, 6)
                .text(Double.toString(state.progress(now))).build());
        root.add(UiNodes.node("feedback", UiDocument.Kind.TEXT).size(312, 15)
                .text(feedback.isEmpty() ? state.working() ? "Batch in progress"
                        : "Load items from your inventory, then choose a batch size." : feedback).build());
        return new UiDocument(STATION, UiDocument.SCHEMA, root.build());
    }

    private static UiDocument.Node bin(String key, String title, Material icon, int count,
                                       String tip, String action, String label) {
        var contents = UiNodes.node(key + ".contents", UiDocument.Kind.ROW).size(100, 19)
                .add(UiNodes.node(key + ".item", UiDocument.Kind.ICON).size(18, 18)
                        .text(stack(icon, Math.max(1, count))).tooltip(tip).build())
                .add(UiNodes.node(key + ".count", UiDocument.Kind.TEXT).size(77, 18)
                        .text(title + " · " + count).build()).build();
        return UiNodes.node(key, UiDocument.Kind.COLUMN).size(100, 47).add(contents)
                .add(button(action, label, true, tip)).build();
    }

    private static UiDocument.Node button(String key, String text, boolean enabled, String tooltip) {
        return UiNodes.node(key, UiDocument.Kind.BUTTON).size(106, 19).text(text)
                .action(id(key)).enabled(enabled).tooltip(tooltip).build();
    }

    static UiDocument slots(StationState state) {
        var contents = UiNodes.node("bins", UiDocument.Kind.PANEL).size(126, 62).text("Bench")
                .add(slot("copper", 8, Material.COPPER_INGOT, state.copper(), "Copper input"))
                .add(slot("quartz", 44, Material.QUARTZ, state.quartz(), "Quartz catalyst"))
                .add(slot("output", 80, state.product().result, state.output(), "Collect finished items"))
                .build();
        return new UiDocument(SLOTS, UiDocument.SCHEMA, contents, UiDocument.Surface.PLAYER_INVENTORY);
    }

    private static UiDocument.Node slot(String key, int x, Material material, int count, String tip) {
        return UiNodes.node(key, UiDocument.Kind.ITEM_SLOT).at(x, 24).size(18, 18)
                .text(stack(material, count)).action(id("cursor")).tooltip(tip).build();
    }

    private static String stack(Material material, int amount) {
        return amount == 0 ? "" : "{\"id\":\"" + material.getKey() + "\",\"count\":" + amount + "}";
    }

    static UiDocument hud(StationState state, long now) {
        var skin = UiPresentation.DEFAULT;
        var hud = new UiHudProgram.Builder("station");
        int zero = hud.c(0), seven = hud.c(7), width = hud.input(UiHudProgram.Input.WIDTH);
        int textColor = hud.c(skin.text());
        int middle = hud.op(UiHudProgram.Op.DIV, width, hud.c(2));
        int barWidth = hud.op(UiHudProgram.Op.SUB, width, hud.c(12));
        int fraction = hud.track(new UiHudProgram.Track("processing", state.progress(now), 0, 1, 4));
        hud.text("charge", state.working() ? "Batch processing"
                : "Bench · " + state.copper() + " Cu / " + state.quartz() + " Qz · " + state.output() + " ready");
        hud.draw(new UiHudProgram.Draw(UiHudProgram.Primitive.FILL, -1, zero, zero, width, hud.c(27), hud.c(skin.panel()), "", -1));
        hud.draw(new UiHudProgram.Draw(UiHudProgram.Primitive.TEXT_CENTER, -1, middle, seven, barWidth,
                hud.c(11), textColor, "charge", -1));
        hud.draw(new UiHudProgram.Draw(UiHudProgram.Primitive.FILL, -1, hud.c(6), hud.c(20), barWidth,
                hud.c(3), hud.c(skin.border()), "", -1));
        hud.draw(new UiHudProgram.Draw(UiHudProgram.Primitive.FILL, -1, hud.c(6), hud.c(20),
                hud.op(UiHudProgram.Op.MUL, fraction, barWidth), hud.c(3), hud.c(skin.interactive()), "", -1));
        var root = UiNodes.node("station.hud", UiDocument.Kind.PANEL).size(160, 27).hudProgram(hud.build()).build();
        return new UiDocument(HUD, UiDocument.SCHEMA, root, UiDocument.Surface.HUD,
                new UiHudPlacement(UiHudPlacement.Anchor.TOP_RIGHT, 50, 160, 27, 8));
    }

    static UiDocument signal(StationState state) {
        boolean low = state.copper() < state.selected().copper || state.quartz() < state.selected().quartz;
        var root = UiNodes.node("signal", UiDocument.Kind.PANEL).size(124, 16).enabled(low)
                .add(UiNodes.node("signal.label", UiDocument.Kind.TEXT).at(4, 3).size(118, 11)
                        .text("△  Materials low").build()).build();
        return new UiDocument(SIGNAL, UiDocument.SCHEMA, root, UiDocument.Surface.HUD,
                new UiHudPlacement(UiHudPlacement.Anchor.TOP_RIGHT, 30, 124, 16, 8));
    }

    static UiDocument map(boolean styled, String marker) {
        var extent = new UiMap.Extent(0, 0, 120, 80);
        var values = new ArrayList<Double>();
        for (int y = 0; y < 16; y++) for (int x = 0; x < 24; x++)
            values.add(0.55 + 0.26 * Math.sin(x * 0.4 + y * 0.38) + 0.16 * Math.cos(y * 0.5 - x * 0.3));
        var tile = UiMap.Tile.field("survey", extent, 24, 16, values, List.of(
                new UiMap.Stop(0, 0xff172d4d), new UiMap.Stop(.6, 0xff347d83), new UiMap.Stop(1, 0xffc4ac67)));
        var area = new UiMap.Area("sector", List.of(new UiMap.Point(65, 24), new UiMap.Point(101, 20),
                new UiMap.Point(105, 50), new UiMap.Point(72, 59)), 0x8097d5f3, 0xffaadcf3,
                UiMap.Pattern.HATCH, 0, "Survey in progress");
        var bench = new UiMap.Marker("fabrication", new UiMap.Point(47, 42), 0xfff0d788,
                "Fabrication bench", "Select the bench", true);
        var scene = new UiMap.Scene("workshop", extent, List.of(
                new UiMap.Layer("field", "Elevation", true, List.of(tile), List.of(), List.of(bench)),
                new UiMap.Layer("sector", "Survey", true, List.of(), List.of(area), List.of())));
        String title = marker.isEmpty() ? "Workshop map" : "Workshop map · Fabrication bench";
        var display = UiNodes.node("field", UiDocument.Kind.MAP).size(300, 180).map(scene)
                .text("Workshop map").action(id("map_marker"));
        var root = styled
                ? UiNodes.node("window", UiDocument.Kind.PANEL).size(320, 204).styledWindow(mapStyle()).text(title)
                : UiNodes.node("window", UiDocument.Kind.COLUMN).size(320, 204).tooltip(UiDocument.VIEWPORT_WINDOW).text(title);
        return new UiDocument(MAP, UiDocument.SCHEMA, root.add(display.build()).build());
    }

    private static UiStyledWindow mapStyle() {
        var theme = UiPresentation.DEFAULT;
        var slice = new UiStyledWindow.Slice(STYLE_NS + ":textures/gui/map_panel.png", 16, 16, 0, 0, 16, 16,
                2, 2, 2, 2, 2);
        var vars = List.of(new UiStyledWindow.Variable("pw", "min(W-20,420)"),
                new UiStyledWindow.Variable("ph", "min(H-20,260)"),
                new UiStyledWindow.Variable("px", "(W-pw)/2"),
                new UiStyledWindow.Variable("py", "(H-ph)/2"));
        var boxes = List.of(new UiStyledWindow.Box("$panel", "px", "py", "pw", "ph"),
                new UiStyledWindow.Box("$title", "px", "py+8", "pw", "12"),
                new UiStyledWindow.Box("field", "px+7", "py+22", "pw-14", "ph-30"));
        var palette = new UiStyledWindow.Palette(theme.text(), theme.interactive(), theme.muted(), theme.text(),
                theme.muted(), theme.border(), theme.interactive(), theme.selected());
        return new UiStyledWindow(vars, boxes, slice, slice, Map.of(), Map.of(), "", palette, Map.of(),
                new UiWidgetPresentation(0x50101018, Map.of(), Map.of()));
    }
}
