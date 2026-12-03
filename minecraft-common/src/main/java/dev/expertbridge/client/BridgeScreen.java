package dev.expertbridge.client;

import dev.expertbridge.api.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

public final class BridgeScreen extends Screen {
    private final boolean consent;
    private final Screen parent;
    private boolean advanced;
    private long revision;
    private int page, category;
    private String query = "";
    private EditBox search;
    private List<ActionDefinition> rows = List.of();
    private List<String> categories = List.of();
    private int left, contentWidth, listY, capacity;

    public BridgeScreen(boolean consent) {
        this(consent, null);
    }

    public BridgeScreen(boolean consent, Screen parent) {
        super(Component.literal("ExpertBridge"));
        this.consent = consent;
        this.parent = parent;
    }

    public void refresh() {
        rebuildWidgets();
    }

    private void button(int x, int y, int w, int h, Component text, int color, Runnable action) {
        addRenderableWidget(new BridgeButton(x, y, w, h, text, color, b -> action.run()));
    }

    private static Component t(String key, Object... args) {
        return ClientBridge.text(key, args);
    }

    private static String localized(String key) {
        return Component.translatable(key).getString();
    }

    @Override
    protected void init() {
        contentWidth = Math.min(620, width - 24);
        left = (width - contentWidth) / 2;
        listY = consent ? 92 : 103;
        capacity = Math.max(1, (height - listY - (advanced ? 85 : 61)) / 38);
        categories =
                ClientBridge.actions.values().stream()
                        .map(ActionDefinition::category)
                        .distinct()
                        .sorted()
                        .toList();
        if (category > categories.size()) category = 0;
        if (consent) {
            String[] labels = {"once", "remember", "deny"};
            int w = (contentWidth - 12) / 3;
            for (int i = 0; i < 3; i++) {
                int choice = i == 0 ? 1 : i == 1 ? 2 : 0;
                button(
                        left + i * (w + 6),
                        height - 36,
                        Math.min(w, 116),
                        20,
                        t(labels[i]),
                        i == 2 ? 0xffff95c8 : 0xff79dfff,
                        () -> ClientBridge.consent(choice));
            }
            rows = ClientBridge.actions.values().stream().toList();
        } else {
            int mapWidth = Math.min(104, contentWidth / 3);
            int filtersWidth = contentWidth - mapWidth - 6;
            search = new EditBox(font, left, 70, filtersWidth / 2 - 4, 22, t("search"));
            button(left + filtersWidth + 6, 70, mapWidth, 22, t("keymap"),
                    0xff79dfff, () -> minecraft.setScreen(new BridgeKeyMapScreen(this)));
            search.setMaxLength(96);
            search.setValue(query);
            search.setHint(t("search"));
            search.setResponder(
                    value -> {
                        query = value;
                        page = 0;
                        refresh();
                        setFocused(search);
                    });
            addRenderableWidget(search);
            button(
                    left + filtersWidth / 2 + 3,
                    70,
                    filtersWidth / 2 - 3,
                    22,
                    category == 0
                            ? t("all_categories")
                            : Component.literal(
                                    ClientBridge.actions.values().stream()
                                            .filter(
                                                    a ->
                                                            a.category()
                                                                    .equals(
                                                                            categories.get(
                                                                                    category - 1)))
                                            .map(a -> ClientBridge.label(a).category())
                                            .findFirst()
                                            .orElse(categories.get(category - 1))),
                    0xffd1b8ff,
                    () -> {
                        category = (category + 1) % (categories.size() + 1);
                        page = 0;
                        refresh();
                    });
            rows =
                    ClientBridge.actions.values().stream()
                            .filter(
                                    a ->
                                            category == 0
                                                    || a.category()
                                                            .equals(categories.get(category - 1)))
                            .filter(
                                    a ->
                                            (ClientBridge.label(a).name()
                                                            + " "
                                                            + ClientBridge.label(a).category()
                                                            + " "
                                                            + a.id())
                                                    .toLowerCase(Locale.ROOT)
                                                    .contains(query.toLowerCase(Locale.ROOT)))
                            .toList();
            if (page * capacity >= rows.size()) page = Math.max(0, (rows.size() - 1) / capacity);
            for (int i = page * capacity; i < Math.min(rows.size(), (page + 1) * capacity); i++) {
                var a = rows.get(i);
                int y = listY + (i - page * capacity) * 38;
                int controls = Math.min(150, contentWidth / 2);
                int bindW = controls - (advanced ? 54 : 26);
                String keys =
                        String.join(
                                " + ",
                                ClientBridge.binding(a).stream()
                                        .map(ClientBridge::keyName)
                                        .toList());
                if (keys.isEmpty()) keys = "—";
                var bind =
                        new BridgeButton(
                                left + contentWidth - controls,
                                y + 4,
                                bindW,
                                18,
                                ClientBridge.capturing != null
                                                && ClientBridge.capturing.equals(a.id())
                                        ? t("waiting")
                                        : Component.literal(keys),
                                0xff79dfff,
                                b -> {
                                    ClientBridge.capturing = a.id();
                                    refresh();
                                });
                bind.setTooltip(Tooltip.create(t("bind_help")));
                addRenderableWidget(bind);
                var hide =
                        new BridgeButton(
                                left + contentWidth - (advanced ? 50 : 22),
                                y + 4,
                                22,
                                18,
                                Component.literal(ClientBridge.hidden(a) ? "+" : "−"),
                                0xffff95c8,
                                b -> ClientBridge.hide(a));
                hide.setTooltip(Tooltip.create(t(ClientBridge.hidden(a) ? "show" : "hide")));
                addRenderableWidget(hide);
                var reset =
                        new BridgeButton(
                                left + contentWidth - 24,
                                y + 4,
                                24,
                                18,
                                Component.literal("↺"),
                                0xffd1b8ff,
                                b -> ClientBridge.reset(a));
                reset.setTooltip(Tooltip.create(t("reset")));
                if (advanced) addRenderableWidget(reset);
            }
            button(
                    left,
                    height - 34,
                    92,
                    20,
                    t(advanced ? "simple" : "settings"),
                    0xffd1b8ff,
                    () -> {
                        advanced = !advanced;
                        refresh();
                    });
            button(
                    left + contentWidth - 82,
                    height - 34,
                    82,
                    20,
                    t("close"),
                    0xff79dfff,
                    this::onClose);
            if (advanced) {
                button(left, height - 61, Math.min(140, contentWidth), 18, t("ui_preferences"), 0xffd1b8ff,
                        () -> minecraft.setScreen(new BridgeUiPreferencesScreen(this)));
                if (ClientMultimedia.available() && contentWidth >= 260)
                    button(left + 144, height - 61, Math.min(140, contentWidth - 170), 18, t("media"), 0xff79dfff,
                            () -> minecraft.setScreen(new BridgeMultimediaScreen(this)));
                button(left + 146, height - 85, Math.min(180, contentWidth - 146), 18,
                        Component.literal("Магические эффекты"), 0xffd1b8ff,
                        () -> minecraft.setScreen(new ArcaneVfxScreen(this)));
                button(
                        left,
                        height - 85,
                        140,
                        18,
                        t(ClientBridge.uiEnabled() ? "ui_disable" : "ui_enable"),
                        0xffd1b8ff,
                        () -> {
                            ClientBridge.uiEnabled(!ClientBridge.uiEnabled());
                            refresh();
                        });
                button(
                        left + 98,
                        height - 34,
                        Math.min(120, contentWidth - 186),
                        20,
                        t(ClientBridge.state == ClientState.DENIED ? "allow" : "revoke"),
                        0xffff95c8,
                        () -> {
                            if (ClientBridge.state == ClientState.DENIED)
                                minecraft.setScreen(new BridgeScreen(true));
                            else {
                                ClientBridge.revoke();
                                refresh();
                            }
                        });
                if (contentWidth > 440)
                    button(
                            left + 224,
                            height - 34,
                            110,
                            20,
                            t("reset_all"),
                            0xffd1b8ff,
                            () -> {
                                for (var a : ClientBridge.actions.values()) ClientBridge.reset(a);
                            });
            }
        }
        if (rows.size() > capacity) {
            button(
                    left,
                    height - 61,
                    25,
                    18,
                    Component.literal("<"),
                    0xffd1b8ff,
                    () -> {
                        page = Math.max(0, page - 1);
                        refresh();
                    });
            button(
                    left + contentWidth - 25,
                    height - 61,
                    25,
                    18,
                    Component.literal(">"),
                    0xffd1b8ff,
                    () -> {
                        page = Math.min((rows.size() - 1) / capacity, page + 1);
                        refresh();
                    });
        }
        revision = ClientBridge.actions.hashCode();
    }

    @Override
    public void tick() {
        if (revision != ClientBridge.actions.hashCode()) refresh();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float dt) {
        g.fill(0, 0, width, height, 0xf5101018);
        g.fill(0, 0, width, 2, 0xff79dfff);
        g.fill(width * 3 / 4, 0, width, 2, 0xffff95c8);
        g.drawString(font, title, left, 17, 0xff79dfff);
        g.drawString(font, t("controls"), left + font.width(title) + 12, 18, 0xffd1b8ff);
        String identity =
                advanced
                        ? ClientBridge.origin
                                + " · "
                                + ClientBridge.network
                                + " / "
                                + ClientBridge.server
                        : t("server", ClientBridge.origin).getString();
        g.drawString(font, font.plainSubstrByWidth(identity, contentWidth), left, 36, 0xffe9e4f4);
        g.drawWordWrap(
                font,
                t(consent ? "consent" : advanced ? "advanced_hint" : "subtitle"),
                left,
                52,
                contentWidth,
                0xffb9b4c9);
        if (rows.isEmpty())
            g.drawCenteredString(font, t("empty"), width / 2, listY + 12, 0xffd1b8ff);
        for (int i = page * capacity; i < Math.min(rows.size(), (page + 1) * capacity); i++) {
            var a = rows.get(i);
            int y = listY + (i - page * capacity) * 38;
            g.fill(left, y, left + contentWidth, y + 34, 0xff1b1a25);
            g.fill(left, y, left + 2, y + 34, ClientBridge.hidden(a) ? 0xff726b82 : 0xff79dfff);
            int textW =
                    consent
                            ? contentWidth - 14
                            : contentWidth - Math.min(150, contentWidth / 2) - 12;
            g.drawString(
                    font,
                    font.plainSubstrByWidth(ClientBridge.label(a).name(), textW),
                    left + 7,
                    y + 5,
                    0xfff8f5ff);
            String detail = BridgeKeyUses.owner(a).getString() + " · " + ClientBridge.label(a).category();
            if (!consent && ClientBridge.hidden(a)) detail += " · " + t("hidden").getString();
            String conflict = consent ? "" : ClientBridge.conflicts(a);
            if (!conflict.isEmpty())
                detail = "! " + conflict;
            g.drawString(
                    font,
                    font.plainSubstrByWidth(detail, textW),
                    left + 7,
                    y + 20,
                    conflict.isEmpty() ? 0xffc0b5d6 : 0xffffa7d3);
            if (mx >= left && mx <= left + textW && my >= y && my < y + 34)
                g.setTooltipForNextFrame(
                        font,
                        Component.literal(
                                ClientBridge.label(a).description() + " [" + a.id() + "]"
                                        + (conflict.isEmpty() ? "" : "\n" + t("conflict").getString() + " " + conflict)),
                        mx,
                        my);
        }
        if (rows.size() > capacity)
            g.drawCenteredString(
                    font,
                    Component.literal(
                            (page + 1) + " / " + ((rows.size() + capacity - 1) / capacity)),
                    width / 2,
                    height - 57,
                    0xffd1b8ff);
        super.render(g, mx, my, dt);
        if (ClientBridge.capturing != null) {
            g.fill(left, listY - 15, left + contentWidth, listY, 0xff392737);
            g.drawString(font, t("capture"), left + 3, listY - 12, 0xffffb1da);
        }
        if (!ClientBridge.error().isEmpty()) {
            g.drawCenteredString(font, t("profile_error"), width / 2, height - 12, 0xffffa5d6);
            if (advanced && my > height - 18)
                g.setTooltipForNextFrame(font, Component.literal(ClientBridge.error()), mx, my);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return !consent && ClientBridge.capturing == null;
    }

    @Override
    public void onClose() {
        ClientBridge.capturing = null;
        minecraft.setScreen(parent);
    }
}
