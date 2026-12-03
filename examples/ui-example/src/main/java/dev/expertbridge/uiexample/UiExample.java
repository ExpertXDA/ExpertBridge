package dev.expertbridge.uiexample;

import dev.expertbridge.api.*;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

/** Independent server consumer; the client contains no showcase-specific behavior. */
public final class UiExample extends JavaPlugin implements org.bukkit.event.Listener {
    private InventoryProbe inventory;
    private LateWindowProbe late;
    private Uis.Owner owner;
    private Uis service;
    private ChatUiExample chat;
    private final CanvasHitShowcase canvasHits = new CanvasHitShowcase();
    private final ActorAimShowcase actorAim = new ActorAimShowcase();
    private final Map<UUID, UUID> sessions = new HashMap<>();
    private final Map<UUID, Integer> counters = new HashMap<>();

    private record Modes(String primary, String secondary) {}

    private final Map<UUID, Modes> modes = new HashMap<>();
    private final Map<UUID, String> radioValues = new HashMap<>();
    private final Map<UUID, String> noteValues = new HashMap<>();
    private final Map<UUID, String> formValues = new HashMap<>();
    private final Map<UUID, UiEffects.Reply> adaptiveReplies = new HashMap<>();
    private final Map<UUID, String> adaptivePrimary = new HashMap<>();

    private record SceneCue(UiEntityPreview.State state, long revision) {}

    private final Map<UUID, SceneCue> sceneCues = new HashMap<>();
    private final Map<UUID, Integer> illustratedSelected = new HashMap<>();
    private final Set<UUID> canvasReduced = new HashSet<>();
    private final Set<UUID> delegated = new HashSet<>();
    private final Map<UUID, Preferences> preferences = new HashMap<>();
    private final Map<UUID, Integer> catalogSelected = new HashMap<>();
    private Subscription catalogPages, tablePages;
    private final Map<UUID, Map<String, UiDocument.Bounds>> graphPositions = new HashMap<>();
    private final Map<UUID, String> graphSelected = new HashMap<>();

    private record TableState(boolean ascending, long generation, int selected) {}

    private final Map<UUID, TableState> tableStates = new HashMap<>();

    private TableState tableState(UUID player) {
        return tableStates.getOrDefault(player, new TableState(true, 0, -1));
    }

    private UiTables.Definition tableDefinition(boolean russian) {
        return new UiTables.Definition(
                List.of(
                        new UiTables.Column(
                                "id",
                                russian ? "Номер" : "Number",
                                130,
                                new ActionId("showcase:sort")),
                        new UiTables.Column("name", russian ? "Название" : "Name", 130, null)),
                88,
                18);
    }

    private record Preferences(boolean enabled, double volume, int quantity, String query) {
        static Preferences initial() {
            return new Preferences(true, 50, 5, "");
        }
    }

    @Override
    public void onEnable() {
        for (String name :
                List.of(
                        "bridgeaim",
                        "bridgeentity",
                        "bridgecardclip",
                        "bridgecards",
                        "bridgepanes",
                        "bridgecanvas",
                        "bridgecanvasinput",
                        "bridgeradio",
                        "bridgeselect",
                        "bridgenotes",
                        "bridgedraft",
                        "bridgecomposer",
                        "bridgefeed",
                        "bridgegraph",
                        "bridgetable",
                        "bridgeui",
                        "bridgecontrols",
                        "bridgecatalog",
                        "bridgeslot",
                        "bridgehud",
                        "bridgeuilate")) Objects.requireNonNull(getCommand(name)).setExecutor(this);
        var api =
                Objects.requireNonNull(
                        getServer().getServicesManager().load(ExpertBridgeApi.class));
        if (!api.hasUis()) {
            getLogger()
                    .warning(
                            "UI service unavailable on this server adapter; using command fallback");
            return;
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        service = api.uis();
        chat = new ChatUiExample(service);
        owner = service.register("showcase");
        inventory =
                Boolean.getBoolean("expertbridge.lab") ? new InventoryProbe(this, service) : null;
        late = Boolean.getBoolean("expertbridge.lab") ? new LateWindowProbe(this, api) : null;
        owner.onAction(this::action);
        owner.onReady(
                event -> {
                    if (Boolean.getBoolean("expertbridge.lab"))
                        getLogger()
                                .info(
                                        "UI_READY template="
                                                + event.template()
                                                + " revision="
                                                + event.revision());
                });
        owner.onClose(
                event -> {
                    if (sessions.remove(event.player(), event.session()))
                        delegated.remove(event.player());
                });
        tablePages =
                UiPages.bind(
                        owner,
                        "table.rows",
                        request -> {
                            var player = Bukkit.getPlayer(request.player());
                            return player != null
                                    && (delegated.contains(request.player())
                                            || player.hasPermission("expertbridge.ui-example"));
                        },
                        request -> {
                            var player = Objects.requireNonNull(Bukkit.getPlayer(request.player()));
                            boolean russian = ru(player);
                            var state = tableState(request.player());
                            return java.util.concurrent.CompletableFuture.supplyAsync(
                                    () ->
                                            tableRows(
                                                    request.start(),
                                                    request.count(),
                                                    state,
                                                    russian));
                        },
                        task -> Bukkit.getScheduler().runTask(this, task),
                        error ->
                                getLogger()
                                        .warning(
                                                "Table page unavailable: "
                                                        + error.getClass().getSimpleName()));
        catalogPages =
                UiPages.bind(
                        owner,
                        "records",
                        request -> {
                            var player = Bukkit.getPlayer(request.player());
                            return player != null
                                    && (delegated.contains(request.player())
                                            || player.hasPermission("expertbridge.ui-example"));
                        },
                        request -> {
                            var player = Objects.requireNonNull(Bukkit.getPlayer(request.player()));
                            boolean russian = ru(player);
                            return java.util.concurrent.CompletableFuture.supplyAsync(
                                    () -> catalogRows(request.start(), request.count(), russian));
                        },
                        task -> Bukkit.getScheduler().runTask(this, task),
                        error ->
                                getLogger()
                                        .warning(
                                                "Catalog page unavailable: "
                                                        + error.getClass().getSimpleName()));
    }

    private boolean ru(Player player) {
        return player.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");
    }

    private String text(Player player, String ru, String en) {
        return ru(player) ? ru : en;
    }

    private void action(Uis.Action event) {
        var node =
                owner.document(event.player(), event.session())
                        .map(document -> document.index().get(event.key()))
                        .orElse(null);
        boolean pageNavigation = node != null && node.control() instanceof UiDocument.VirtualPage;
        var player = Bukkit.getPlayer(event.player());
        if (player == null
                || !pageNavigation
                        && !owner.current(event.player(), event.session(), event.revision())
                || !delegated.contains(event.player())
                        && !player.hasPermission("expertbridge.ui-example")) {
            owner.close(event.player(), event.session());
            return;
        }
        // Opt-in, isolated laboratory logging only; normal operation does not log form contents.
        if (Boolean.getBoolean("expertbridge.lab"))
            getLogger().info("UI_ACTION key=" + event.key() + " value=" + event.value());
        if (pageNavigation)
            return; // UiPages owns read-only ranges, including its validated older-revision
                    // exception.
        if (event.template().equals(ActorAimShowcase.TEMPLATE)) {
            actorAim.action(owner, event, player);
            return;
        }
        if (event.template().equals(CanvasHitShowcase.TEMPLATE)) {
            canvasHits.action(owner, event, player);
            return;
        }
        if (event.template().equals(new ActionId("showcase:adaptive"))) {
            if (event.key().startsWith("adaptive.tab.")) {
                String key = event.key().substring("adaptive.tab.".length());
                if (Set.of("library", "details", "activity").contains(key)) {
                    String prior = adaptivePrimary.put(event.player(), key);
                    if (!owner.update(event.player(), event.session(), adaptive(player))) {
                        if (prior == null) adaptivePrimary.remove(event.player());
                        else adaptivePrimary.put(event.player(), prior);
                    }
                }
            } else if (event.key().equals("adaptive.increment")) {
                int prior = counters.getOrDefault(event.player(), 0);
                var previousReply = adaptiveReplies.get(event.player());
                counters.put(event.player(), prior + 1);
                adaptiveReplies.put(
                        event.player(),
                        new UiEffects.Reply(
                                event.sequence(),
                                UiEffects.Outcome.ACCEPTED,
                                "details.title",
                                text(player, "Счётчик обновлён.", "Counter updated.")));
                if (!owner.update(event.player(), event.session(), adaptive(player))) {
                    counters.put(event.player(), prior);
                    if (previousReply == null) adaptiveReplies.remove(event.player());
                    else adaptiveReplies.put(event.player(), previousReply);
                }
            }
            return;
        }
        if (event.template().equals(new ActionId("showcase:entity"))) {
            if (!event.value().isEmpty()) return;
            if (event.key().equals("scene.motion")) {
                if (!canvasReduced.add(event.player())) canvasReduced.remove(event.player());
            } else {
                UiEntityPreview.State state;
                try {
                    state =
                            UiEntityPreview.State.valueOf(
                                    event.key()
                                            .substring("scene.".length())
                                            .toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException invalid) {
                    return;
                }
                sceneCues.put(event.player(), new SceneCue(state, event.sequence()));
            }
            owner.update(event.player(), event.session(), entityScene(player));
            return;
        }
        if (event.template().equals(new ActionId("showcase:cards"))) {
            int choice = List.of("palette0", "palette1", "palette2").indexOf(event.key());
            if (choice >= 0 && event.value().isEmpty()) {
                illustratedSelected.put(event.player(), choice);
                owner.update(event.player(), event.session(), cards(player));
            } else if (event.key().equals("motion") && event.value().isEmpty()) {
                if (!canvasReduced.add(event.player())) canvasReduced.remove(event.player());
                owner.update(event.player(), event.session(), cards(player));
            }
            return;
        }
        if (event.template().equals(new ActionId("showcase:canvas"))) {
            if (event.key().equals("motion") && event.value().isEmpty()) {
                if (!canvasReduced.add(event.player())) canvasReduced.remove(event.player());
                owner.update(event.player(), event.session(), canvas(player));
            }
            return;
        }
        if (event.template().equals(new ActionId("showcase:radio"))) {
            String previous = radioValues.getOrDefault(event.player(), "mode-0");
            radioValues.put(event.player(), event.value());
            if (!owner.update(event.player(), event.session(), radio(player)))
                radioValues.put(event.player(), previous);
        } else if (event.template().equals(new ActionId("showcase:select"))) {
            var old = modes.getOrDefault(event.player(), new Modes("mode-0", "mode-0"));
            var next =
                    event.key().equals("mode")
                            ? new Modes(event.value(), old.secondary())
                            : event.key().equals("secondary")
                                    ? new Modes(old.primary(), event.value())
                                    : old;
            modes.put(event.player(), next);
            if (!owner.update(event.player(), event.session(), select(player)))
                modes.put(event.player(), old);
        } else if (event.template().equals(new ActionId("showcase:notes"))) {
            if (event.key().equals("notes")) {
                String old = noteValues.getOrDefault(event.player(), "");
                noteValues.put(event.player(), event.value());
                if (!owner.update(event.player(), event.session(), notes(player)))
                    noteValues.put(event.player(), old);
                else if (Boolean.getBoolean("expertbridge.lab"))
                    getLogger()
                            .info(
                                    "UI_NOTES_PROOF value="
                                            + Base64.getEncoder()
                                                    .encodeToString(
                                                            event.value()
                                                                    .getBytes(
                                                                            java.nio.charset
                                                                                    .StandardCharsets
                                                                                    .UTF_8)));
            } else if (event.key().equals("increment")) {
                int old = counters.getOrDefault(event.player(), 0);
                counters.put(event.player(), old + 1);
                if (!owner.update(event.player(), event.session(), notes(player)))
                    counters.put(event.player(), old);
            }
        } else if (event.template().equals(new ActionId("showcase:graph"))) {
            if (event.key().equals("graph")) {
                var move = UiGraphs.Move.parse(event.value());
                var positions =
                        graphPositions.computeIfAbsent(event.player(), key -> new HashMap<>());
                var old =
                        positions.put(
                                move.key(),
                                new UiDocument.Bounds(
                                        move.x(),
                                        move.y(),
                                        move.key().equals("node-c") ? 100 : 90,
                                        18));
                if (!owner.update(event.player(), event.session(), graph(player))) {
                    if (old == null) positions.remove(move.key());
                    else positions.put(move.key(), old);
                }
            } else if (event.key().startsWith("node-")) {
                var old = graphSelected.put(event.player(), event.key());
                if (!owner.update(event.player(), event.session(), graph(player))) {
                    if (old == null) graphSelected.remove(event.player());
                    else graphSelected.put(event.player(), old);
                }
            }
        } else if (event.template().equals(new ActionId("showcase:table"))) {
            var previous = tableState(event.player());
            if (event.key().equals("table.sort.id")) {
                var next =
                        new TableState(
                                !previous.ascending(),
                                previous.generation() + 1,
                                previous.selected());
                tableStates.put(event.player(), next);
                if (!owner.update(event.player(), event.session(), table(player)))
                    tableStates.put(event.player(), previous);
            } else if (event.key().startsWith("table-record-")) {
                int selected = Integer.parseInt(event.key().substring(13));
                var next = new TableState(previous.ascending(), previous.generation(), selected);
                tableStates.put(event.player(), next);
                var current = owner.document(event.player(), event.session()).orElseThrow();
                var old = current.index().get("table.rows");
                var page = (UiDocument.VirtualPage) old.control();
                var list =
                        new UiDocument.Node(
                                old.key(),
                                old.kind(),
                                old.bounds(),
                                old.text(),
                                old.action(),
                                old.enabled(),
                                tableRows(page.start(), page.count(), next, ru(player)),
                                page,
                                old.tooltip());
                if (!owner.update(
                        event.player(),
                        event.session(),
                        UiTrees.replace(current, "table.rows", list)))
                    tableStates.put(event.player(), previous);
            }
        } else if (event.template().equals(new ActionId("showcase:catalog"))) {
            if (event.key().startsWith("record-")) {
                int previous = catalogSelected.getOrDefault(event.player(), -1),
                        selected = Integer.parseInt(event.key().substring(7));
                catalogSelected.put(event.player(), selected);
                var current = owner.document(event.player(), event.session()).orElseThrow();
                var label =
                        UiNodes.node("selected", UiDocument.Kind.TEXT)
                                .at(0, 118)
                                .size(270, 18)
                                .text(text(player, "Выбрано: ", "Selected: ") + selected)
                                .build();
                if (!owner.update(
                        event.player(),
                        event.session(),
                        UiTrees.replace(current, "selected", label)))
                    catalogSelected.put(event.player(), previous);
            }
        } else if (event.template().equals(new ActionId("showcase:settings"))) {
            var previous = preferences.getOrDefault(event.player(), Preferences.initial());
            var next =
                    switch (event.key()) {
                        case "enabled" ->
                                new Preferences(
                                        Boolean.parseBoolean(event.value()),
                                        previous.volume,
                                        previous.quantity,
                                        previous.query);
                        case "volume" ->
                                new Preferences(
                                        previous.enabled,
                                        Double.parseDouble(event.value()),
                                        previous.quantity,
                                        previous.query);
                        case "quantity" ->
                                new Preferences(
                                        previous.enabled,
                                        (previous.volume),
                                        (int) Double.parseDouble(event.value()),
                                        previous.query);
                        case "query" ->
                                new Preferences(
                                        previous.enabled,
                                        previous.volume,
                                        previous.quantity,
                                        event.value());
                        default -> previous;
                    };
            preferences.put(event.player(), next);
            if (!owner.update(event.player(), event.session(), settings(player)))
                preferences.put(event.player(), previous);
        } else if (event.key().equals("input")) {
            String previous = formValues.getOrDefault(event.player(), "");
            formValues.put(event.player(), event.value());
            if (!owner.update(event.player(), event.session(), document(player)))
                formValues.put(event.player(), previous);
        } else if (event.key().equals("increment")) {
            int previous = counters.getOrDefault(event.player(), 0);
            counters.put(event.player(), previous + 1);
            if (!owner.update(event.player(), event.session(), document(player)))
                counters.put(event.player(), previous);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (service == null) {
            sender.sendMessage("This adapter does not support Bridge UI yet.");
            return true;
        }
        Player player =
                args.length == 1
                        ? Bukkit.getPlayerExact(args[0])
                        : sender instanceof Player p ? p : null;
        if (player == null) {
            sender.sendMessage("Usage: " + cmd.getName() + " <online player>");
            return true;
        }
        if (!service.supported(player.getUniqueId())) {
            sender.sendMessage("UI capability not negotiated");
            return true;
        }
        if (Set.of("bridgedraft", "bridgecomposer", "bridgefeed").contains(cmd.getName())) {
            chat.open(player, cmd.getName());
            return true;
        }
        if (cmd.getName().equals("bridgeuilate")) {
            if (late != null) late.open(player.getUniqueId());
            else
                sender.sendMessage("Delayed snapshot proof is restricted to the laboratory server");
            return true;
        }
        if (cmd.getName().equals("bridgeslot")) {
            if (inventory == null) {
                sender.sendMessage(
                        "Cursor proof is restricted to the isolated -Dexpertbridge.lab=true server");
                return true;
            }
            inventory.open(player);
            return true;
        }
        if (cmd.getName().equals("bridgehud")) {
            var nodes =
                    List.of(
                            UiDocument.Node.leaf(
                                    "label",
                                    UiDocument.Kind.TEXT,
                                    new UiDocument.Bounds(0, 0, 140, 14),
                                    text(player, "Состояние Bridge", "Bridge status")),
                            UiDocument.Node.leaf(
                                    "bar",
                                    UiDocument.Kind.PROGRESS,
                                    new UiDocument.Bounds(0, 18, 100, 6),
                                    "0.65"));
            owner.hud(
                    player.getUniqueId(),
                    new UiDocument(
                            new ActionId("showcase:hud"),
                            UiDocument.SCHEMA,
                            new UiDocument.Node(
                                    "root",
                                    UiDocument.Kind.PANEL,
                                    new UiDocument.Bounds(8, 8, 150, 28),
                                    "",
                                    null,
                                    true,
                                    nodes),
                            UiDocument.Surface.HUD));
            return true;
        }
        if (cmd.getName().equals("bridgecardclip") && !Boolean.getBoolean("expertbridge.lab")) {
            sender.sendMessage("Card clipping probe is restricted to the isolated laboratory");
            return true;
        }
        var next =
                cmd.getName().equals("bridgeaim")
                        ? actorAim.document(player)
                        : cmd.getName().equals("bridgecanvasinput")
                                ? canvasHits.document(player)
                                : cmd.getName().equals("bridgeentity")
                                        ? entityScene(player)
                                        : cmd.getName().equals("bridgecardclip")
                                                ? cardClip(player)
                                                : cmd.getName().equals("bridgecards")
                                                        ? cards(player)
                                                        : cmd.getName().equals("bridgepanes")
                                                                ? adaptive(player)
                                                                : cmd.getName()
                                                                                .equals(
                                                                                        "bridgecanvas")
                                                                        ? canvas(player)
                                                                        : cmd.getName()
                                                                                        .equals(
                                                                                                "bridgeradio")
                                                                                ? radio(player)
                                                                                : cmd.getName()
                                                                                                .equals(
                                                                                                        "bridgeselect")
                                                                                        ? select(
                                                                                                player)
                                                                                        : cmd.getName()
                                                                                                        .equals(
                                                                                                                "bridgenotes")
                                                                                                ? notes(
                                                                                                        player)
                                                                                                : cmd.getName()
                                                                                                                .equals(
                                                                                                                        "bridgegraph")
                                                                                                        ? graph(
                                                                                                                player)
                                                                                                        : cmd.getName()
                                                                                                                        .equals(
                                                                                                                                "bridgetable")
                                                                                                                ? table(
                                                                                                                        player)
                                                                                                                : cmd.getName()
                                                                                                                                .equals(
                                                                                                                                        "bridgecontrols")
                                                                                                                        ? settings(
                                                                                                                                player)
                                                                                                                        : cmd.getName()
                                                                                                                                        .equals(
                                                                                                                                                "bridgecatalog")
                                                                                                                                ? catalog(
                                                                                                                                        player)
                                                                                                                                : document(
                                                                                                                                        player);
        if (!service.capabilities(player.getUniqueId()).orElseThrow().supports(next)) {
            sender.sendMessage(
                    text(
                            player,
                            "Для этого окна нужна новая версия мода ExpertBridge. Обнови мод и зайди заново.",
                            "This window requires a newer ExpertBridge mod. Update the mod and reconnect."));
            return true;
        }
        var previous = sessions.remove(player.getUniqueId());
        if (previous != null) owner.close(player.getUniqueId(), previous);
        if (sender != player) delegated.add(player.getUniqueId());
        else delegated.remove(player.getUniqueId());
        sessions.put(player.getUniqueId(), owner.open(player.getUniqueId(), next));
        return true;
    }

    private UiDocument entityScene(Player player) {
        var cue =
                sceneCues.getOrDefault(
                        player.getUniqueId(), new SceneCue(UiEntityPreview.State.IDLE, 0));
        var buttons = UiNodes.node("scene.controls", UiDocument.Kind.COLUMN).size(250, 220);
        var targets = new ArrayList<String>();
        for (var state : UiEntityPreview.State.values()) {
            String key = "scene." + state.name().toLowerCase(Locale.ROOT);
            targets.add(key);
            buttons.add(
                    UiNodes.node(key, UiDocument.Kind.BUTTON)
                            .size(250, 18)
                            .text(state.name())
                            .action(new ActionId("showcase:scene"))
                            .build());
        }
        buttons.add(
                UiNodes.node("scene.motion", UiDocument.Kind.BUTTON)
                        .size(250, 18)
                        .text(text(player, "Уменьшить движение", "Reduce motion"))
                        .action(new ActionId("showcase:scene"))
                        .build());
        var scene =
                new UiEntityPreview(
                        Optional.empty(),
                        cue.state(),
                        cue.revision(),
                        targets,
                        0xff9f7aed,
                        24,
                        true,
                        Set.of());
        boolean mesh =
                service.capabilities(player.getUniqueId()).map(c -> c.schema() >= 21).orElse(false);
        var bodyBuilder =
                UiNodes.node("scene.body", UiDocument.Kind.ROW)
                        .size(540, 240)
                        .add(
                                UiNodes.node("scene.actor", UiDocument.Kind.ENTITY_PREVIEW)
                                        .size(240, 220)
                                        .entityPreview(scene)
                                        .build(),
                                buttons.build());
        if (mesh)
            bodyBuilder.add(
                    UiNodes.node("scene.mesh", UiDocument.Kind.MESH)
                            .size(120, 140)
                            .mesh(exampleMesh())
                            .build());
        var body = bodyBuilder.build();
        var defaults = UiPresentation.DEFAULTS;
        var style =
                new UiPresentation(
                        defaults.theme(),
                        canvasReduced.contains(player.getUniqueId()),
                        false,
                        0,
                        180);
        var root =
                UiNodes.node("root", UiDocument.Kind.COLUMN)
                        .size(540, 300)
                        .text(text(player, "Независимая сцена SDK", "Independent SDK scene"))
                        .presentation(style)
                        .add(
                                UiNodes.node("scene.caption", UiDocument.Kind.TEXT)
                                        .size(540, 24)
                                        .text(
                                                text(
                                                        player,
                                                        "Локальные реакции; никаких наград и игровых действий",
                                                        "Local reactions; no gameplay or rewards"))
                                        .build(),
                                UiNodes.node("scene.viewport", UiDocument.Kind.SCROLL)
                                        .size(540, 240)
                                        .add(body)
                                        .build())
                        .build();
        return new UiDocument(new ActionId("showcase:entity"), mesh ? 21 : 20, root);
    }

    /** Independent consumer-owned geometry, deliberately unrelated to any gameplay plugin. */
    private static UiMesh.Scene exampleMesh() {
        var vertices =
                List.of(
                        new UiMesh.Vertex(0, .85f, 0),
                        new UiMesh.Vertex(0, -.85f, 0),
                        new UiMesh.Vertex(.6f, 0, 0),
                        new UiMesh.Vertex(0, 0, .6f),
                        new UiMesh.Vertex(-.6f, 0, 0),
                        new UiMesh.Vertex(0, 0, -.6f));
        var faces = new ArrayList<UiMesh.Face>();
        for (int i = 0; i < 4; i++) {
            int a = 2 + i, b = 2 + (i + 1) % 4;
            faces.add(new UiMesh.Face(0, a, b, i % 2 == 0 ? 0xff9beaf4 : 0xffd48cf0));
            faces.add(new UiMesh.Face(1, b, a, 0xff8056ba));
        }
        var part =
                new UiMesh.Part(
                        "showcase",
                        vertices,
                        faces,
                        new UiMesh.Vertex(0, 0, .2f),
                        new UiMesh.Vertex(.13f, .28f, 0),
                        .03f,
                        0);
        return new UiMesh.Scene(List.of(part), .3f, .2f, .9f);
    }

    private UiDocument adaptive(Player player) {
        boolean effects =
                service.capabilities(player.getUniqueId()).map(c -> c.schema() >= 18).orElse(false);
        String primary = adaptivePrimary.getOrDefault(player.getUniqueId(), "library"),
                secondary = primary.equals("details") ? "library" : "details";
        var panes =
                UiNodes.node("adaptive.panes", UiDocument.Kind.ADAPTIVE)
                        .size(860, 160)
                        .adaptive(primary, secondary, 420, 680);
        var tabs = UiNodes.node("adaptive.tabs", UiDocument.Kind.ROW).size(860, 20);
        for (String key : List.of("library", "details", "activity")) {
            String title =
                    switch (key) {
                        case "library" -> text(player, "Каталог", "Catalog");
                        case "details" -> text(player, "Подробности", "Details");
                        default -> text(player, "Активность", "Activity");
                    };
            tabs.add(
                    UiNodes.node("adaptive.tab." + key, UiDocument.Kind.BUTTON)
                            .size(100, 20)
                            .text(title)
                            .buttonState(primary.equals(key))
                            .action(new ActionId("showcase:tab-" + key))
                            .build());
            var body =
                    UiNodes.node(key + ".body", UiDocument.Kind.COLUMN)
                            .size(280, 200)
                            .add(
                                    UiNodes.node(key + ".title", UiDocument.Kind.TEXT)
                                            .size(272, 18)
                                            .text(title)
                                            .build());
            for (int i = 0; i < 8; i++)
                body.add(
                        UiNodes.node(key + ".row" + i, UiDocument.Kind.TEXT)
                                .size(272, 18)
                                .text(
                                        title
                                                + " "
                                                + (i + 1)
                                                + text(
                                                        player,
                                                        " — общий контент независимого SDK-плагина.",
                                                        " — generic independent SDK consumer content."))
                                .build());
            if (key.equals("details")) {
                if (effects)
                    body.add(
                            UiNodes.node("adaptive.count", UiDocument.Kind.METRIC)
                                    .size(272, 24)
                                    .text(text(player, "Счётчик", "Counter"))
                                    .metric(
                                            counters.getOrDefault(player.getUniqueId(), 0),
                                            0,
                                            "",
                                            180)
                                    .build(),
                            UiNodes.node("adaptive.increment", UiDocument.Kind.BUTTON)
                                    .size(200, 20)
                                    .text(text(player, "Увеличить", "Increment"))
                                    .action(new ActionId("showcase:increment"))
                                    .actionVisual(
                                            false,
                                            "details.title",
                                            "adaptive.tab.details",
                                            "+1",
                                            adaptiveReplies.get(player.getUniqueId()))
                                    .build());
                else
                    body.add(
                            UiNodes.node("adaptive.count", UiDocument.Kind.TEXT)
                                    .size(272, 18)
                                    .text(
                                            text(player, "Счётчик: ", "Counter: ")
                                                    + counters.getOrDefault(
                                                            player.getUniqueId(), 0))
                                    .build(),
                            UiNodes.node("adaptive.increment", UiDocument.Kind.BUTTON)
                                    .size(200, 20)
                                    .text(text(player, "Увеличить", "Increment"))
                                    .action(new ActionId("showcase:increment"))
                                    .build());
            }
            panes.add(
                    UiNodes.node(key, UiDocument.Kind.SCROLL)
                            .size(280, 160)
                            .add(body.build())
                            .build());
        }
        return new UiDocument(
                new ActionId("showcase:adaptive"),
                effects ? 18 : 17,
                UiNodes.node("root", UiDocument.Kind.COLUMN)
                        .size(860, 240)
                        .text(text(player, "Общие адаптивные панели", "Generic adaptive panes"))
                        .presentation(
                                new UiPresentation(UiPresentation.DEFAULT, false, false, 0, 180))
                        .add(tabs.build(), panes.build())
                        .build());
    }

    private UiDocument cardClip(Player player) {
        var scene =
                new UiCanvas.Scene(
                        List.of(
                                new UiCanvas.Mark(
                                        "oversized",
                                        UiCanvas.Shape.LINE,
                                        List.of(
                                                new UiCanvas.Point(-4, .5),
                                                new UiCanvas.Point(4, .5)),
                                        0,
                                        .1,
                                        0xffff0102,
                                        UiCanvas.Motion.STILL)));
        var card =
                UiNodes.node("clip_card", UiDocument.Kind.CARD)
                        .size(160, 126)
                        .text("Bounded")
                        .enabled(false)
                        .card(new UiCard("Vector clipping", "", 0xff82d7df, false, scene))
                        .build();
        var side =
                UiNodes.node("sibling", UiDocument.Kind.TEXT)
                        .size(356, 126)
                        .text("Adjacent content remains outside the card's drawing region")
                        .build();
        var row = UiNodes.node("row", UiDocument.Kind.ROW).size(520, 126).add(card, side).build();
        return new UiDocument(
                new ActionId("showcase:card_clip"),
                19,
                UiNodes.node("root", UiDocument.Kind.COLUMN)
                        .size(520, 240)
                        .text("SDK bounds probe")
                        .presentation(new UiPresentation(UiPresentation.DEFAULT, true, false, 0, 0))
                        .add(
                                UiNodes.node("viewport", UiDocument.Kind.SCROLL)
                                        .size(520, 180)
                                        .add(row)
                                        .build())
                        .build());
    }

    private UiDocument cards(Player player) {
        int selected = illustratedSelected.getOrDefault(player.getUniqueId(), 0);
        boolean reduced = canvasReduced.contains(player.getUniqueId());
        String[] labels = {
            text(player, "Заря", "Dawn"),
            text(player, "Прилив", "Tide"),
            text(player, "Сумерки", "Dusk")
        };
        int[] colors = {0xffe8bd81, 0xff82d7df, 0xffbfabe8};
        var row = UiNodes.node("palette", UiDocument.Kind.ROW).size(520, 126);
        for (int i = 0; i < 3; i++) {
            var scene =
                    new UiCanvas.Scene(
                            List.of(
                                    new UiCanvas.Mark(
                                            "outline",
                                            i == 1 ? UiCanvas.Shape.RING : UiCanvas.Shape.PATH,
                                            i == 1
                                                    ? List.of(new UiCanvas.Point(.5, .5))
                                                    : i == 0
                                                            ? List.of(
                                                                    new UiCanvas.Point(.5, .1),
                                                                    new UiCanvas.Point(.85, .8),
                                                                    new UiCanvas.Point(.15, .8),
                                                                    new UiCanvas.Point(.5, .1))
                                                            : List.of(
                                                                    new UiCanvas.Point(.5, .1),
                                                                    new UiCanvas.Point(.9, .5),
                                                                    new UiCanvas.Point(.5, .9),
                                                                    new UiCanvas.Point(.1, .5),
                                                                    new UiCanvas.Point(.5, .1)),
                                            .3,
                                            .015,
                                            colors[i],
                                            UiCanvas.Motion.STILL)));
            row.add(
                    UiNodes.node("palette" + i, UiDocument.Kind.CARD)
                            .size(170, 126)
                            .text(labels[i])
                            .card(
                                    new UiCard(
                                            text(player, "Палитра", "Palette"),
                                            selected == i
                                                    ? text(player, "Выбрано", "Selected")
                                                    : "",
                                            colors[i],
                                            selected == i,
                                            scene))
                            .action(new ActionId("showcase:palette" + i))
                            .build());
        }
        return new UiDocument(
                new ActionId("showcase:cards"),
                19,
                UiNodes.node("root", UiDocument.Kind.COLUMN)
                        .size(520, 240)
                        .text(text(player, "Иллюстрированный выбор SDK", "SDK illustrated choices"))
                        .presentation(
                                new UiPresentation(UiPresentation.DEFAULT, reduced, false, 0, 180))
                        .add(
                                UiNodes.node("caption", UiDocument.Kind.TEXT)
                                        .size(520, 12)
                                        .text(
                                                text(
                                                        player,
                                                        "Независимый потребитель: формы и палитры",
                                                        "Independent consumer: shapes and palettes"))
                                        .build(),
                                UiNodes.node("viewport", UiDocument.Kind.SCROLL)
                                        .size(520, 140)
                                        .add(row.build())
                                        .build(),
                                UiNodes.node("motion", UiDocument.Kind.BUTTON)
                                        .size(520, 22)
                                        .text(
                                                text(
                                                        player,
                                                        reduced
                                                                ? "Анимация выключена"
                                                                : "Анимация включена",
                                                        reduced ? "Motion off" : "Motion on"))
                                        .action(new ActionId("showcase:motion"))
                                        .build())
                        .build());
    }

    private UiDocument canvas(Player player) {
        var marks = new ArrayList<UiCanvas.Mark>();
        for (int row = 0; row < 5; row++)
            for (int col = 0; col < 5; col++)
                marks.add(
                        new UiCanvas.Mark(
                                "point" + row + "_" + col,
                                UiCanvas.Shape.DOT,
                                List.of(new UiCanvas.Point(.1 + col * .2, .25 + row * .15)),
                                .015,
                                .01,
                                0xffb9b4c9,
                                UiCanvas.Motion.STILL));
        marks.add(
                new UiCanvas.Mark(
                        "path",
                        UiCanvas.Shape.LINE,
                        List.of(new UiCanvas.Point(.1, .25), new UiCanvas.Point(.9, .85)),
                        0,
                        .012,
                        0xff79dfff,
                        UiCanvas.Motion.STILL));
        marks.add(
                new UiCanvas.Mark(
                        "moving",
                        UiCanvas.Shape.RING,
                        List.of(new UiCanvas.Point(.1, .25)),
                        .06,
                        .015,
                        0xffff95c8,
                        new UiCanvas.Motion(
                                List.of(
                                        new UiCanvas.Frame(0, 0, 0, 1, 1),
                                        new UiCanvas.Frame(1000, .8, .6, 1, 1)),
                                true)));
        boolean reduced = canvasReduced.contains(player.getUniqueId());
        var root =
                UiNodes.node("root", UiDocument.Kind.COLUMN)
                        .size(280, 160)
                        .text(
                                text(
                                        player,
                                        "Общий canvas и таймлайн",
                                        "Generic canvas and timeline"))
                        .presentation(
                                new UiPresentation(UiPresentation.DEFAULT, reduced, false, 0, 180))
                        .add(
                                UiNodes.node("canvas_label", UiDocument.Kind.TEXT)
                                        .size(280, 18)
                                        .text(
                                                text(
                                                        player,
                                                        "Точки, путь и локальное движение без игровых действий",
                                                        "Points, path, local motion without gameplay actions"))
                                        .build(),
                                UiNodes.node("generic_canvas", UiDocument.Kind.CANVAS)
                                        .size(280, 96)
                                        .canvas(new UiCanvas.Scene(marks))
                                        .build(),
                                UiNodes.node("motion", UiDocument.Kind.BUTTON)
                                        .size(200, 20)
                                        .buttonState(reduced)
                                        .text(
                                                reduced
                                                        ? "Движение: выкл. / Motion off"
                                                        : "Движение: вкл. / Motion on")
                                        .action(new ActionId("showcase:motion"))
                                        .build())
                        .build();
        return new UiDocument(new ActionId("showcase:canvas"), 16, root);
    }

    private UiDocument radio(Player player) {
        String selected = radioValues.getOrDefault(player.getUniqueId(), "mode-0");
        var options = new ArrayList<UiDocument.Option>();
        for (int i = 0; i < 12; i++) {
            String label = text(player, "Режим ", "Mode ") + i;
            if (i == 1) label += text(player, " (недоступен)", " (unavailable)");
            if (i == 4)
                label +=
                        text(
                                player,
                                " — подробное название варианта, которое помещается в подсказке",
                                " — a detailed option name that remains available through its tooltip");
            options.add(new UiDocument.Option("mode-" + i, label, i != 1));
        }
        var root =
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .at(0, 32)
                        .size(280, 136)
                        .text(text(player, "Выбор одного режима", "Exclusive mode selection"))
                        .add(
                                UiNodes.node("selection", UiDocument.Kind.TEXT)
                                        .size(270, 18)
                                        .text(
                                                text(player, "Выбрано: ", "Selected: ")
                                                        + selected.substring(5))
                                        .build(),
                                UiNodes.node("mode", UiDocument.Kind.RADIO)
                                        .at(0, 24)
                                        .size(270, 88)
                                        .text(text(player, "Режим", "Mode"))
                                        .choices(options, selected)
                                        .action(new ActionId("showcase:radio-mode"))
                                        .build(),
                                UiNodes.node("hint", UiDocument.Kind.TEXT)
                                        .at(0, 116)
                                        .size(270, 18)
                                        .text(
                                                text(
                                                        player,
                                                        "Стрелки меняют выбор, колесо листает варианты.",
                                                        "Arrows change selection; the wheel scrolls options."))
                                        .build())
                        .build();
        return new UiDocument(new ActionId("showcase:radio"), UiDocument.SCHEMA, root);
    }

    private UiDocument select(Player player) {
        var selected = modes.getOrDefault(player.getUniqueId(), new Modes("mode-0", "mode-0"));
        var options = new ArrayList<UiDocument.Option>();
        for (int i = 0; i < 12; i++) {
            String label = text(player, "Режим ", "Mode ") + i;
            if (i == 1) label += text(player, " (недоступен)", " (unavailable)");
            if (i == 4)
                label +=
                        text(
                                player,
                                " — подробное название варианта, которое помещается в подсказке",
                                " — a detailed option name that remains available through its tooltip");
            options.add(new UiDocument.Option("mode-" + i, label, i != 1));
        }
        var root =
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .at(0, 32)
                        .size(280, 144)
                        .text(text(player, "Выбор режима", "Mode selection"))
                        .add(
                                UiNodes.node("selection", UiDocument.Kind.TEXT)
                                        .size(270, 18)
                                        .text(
                                                text(player, "Основной: ", "Primary: ")
                                                        + selected.primary().substring(5)
                                                        + text(
                                                                player,
                                                                " · Запасной: ",
                                                                " · Secondary: ")
                                                        + selected.secondary().substring(5))
                                        .build(),
                                UiNodes.node("mode", UiDocument.Kind.DROPDOWN)
                                        .at(0, 24)
                                        .size(270, 18)
                                        .text(text(player, "Основной", "Primary"))
                                        .choices(options, selected.primary())
                                        .action(new ActionId("showcase:mode"))
                                        .build(),
                                UiNodes.node("hint", UiDocument.Kind.TEXT)
                                        .at(0, 52)
                                        .size(270, 56)
                                        .text(
                                                text(
                                                        player,
                                                        "Enter открывает список. Стрелки выбирают, Enter подтверждает. Escape закрывает только список. Колесо прокручивает варианты.",
                                                        "Enter opens the list. Arrows navigate; Enter confirms. Escape closes only the list. Use the wheel to scroll options."))
                                        .build(),
                                UiNodes.node("secondary", UiDocument.Kind.DROPDOWN)
                                        .at(0, 118)
                                        .size(270, 18)
                                        .text(text(player, "Запасной", "Secondary"))
                                        .choices(options, selected.secondary())
                                        .action(new ActionId("showcase:secondary-mode"))
                                        .build())
                        .build();
        return new UiDocument(new ActionId("showcase:select"), UiDocument.SCHEMA, root);
    }

    private UiDocument notes(Player player) {
        var root =
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .at(0, 32)
                        .size(280, 126)
                        .text(text(player, "Заметки", "Notes"))
                        .add(
                                UiNodes.node("counter", UiDocument.Kind.TEXT)
                                        .size(270, 18)
                                        .text(
                                                text(player, "Счётчик: ", "Counter: ")
                                                        + counters.getOrDefault(
                                                                player.getUniqueId(), 0))
                                        .build(),
                                UiNodes.node("notes", UiDocument.Kind.MULTILINE)
                                        .at(0, 24)
                                        .size(270, 70)
                                        .text(noteValues.getOrDefault(player.getUniqueId(), ""))
                                        .tooltip(
                                                text(
                                                        player,
                                                        "Enter — новая строка; Tab — следующий элемент",
                                                        "Enter: new line; Tab: next control"))
                                        .action(new ActionId("showcase:notes"))
                                        .build(),
                                UiNodes.node("increment", UiDocument.Kind.BUTTON)
                                        .at(0, 104)
                                        .size(130, 18)
                                        .text(text(player, "Увеличить", "Increment"))
                                        .action(new ActionId("showcase:increment"))
                                        .build())
                        .build();
        return new UiDocument(new ActionId("showcase:notes"), UiDocument.SCHEMA, root);
    }

    private UiDocument graph(Player player) {
        var positions = graphPositions.getOrDefault(player.getUniqueId(), Map.of());
        var graph =
                UiNodes.node("graph", UiDocument.Kind.GRAPH)
                        .at(0, 20)
                        .size(280, 120)
                        .text(text(player, "Схема", "Diagram"))
                        .graph(
                                List.of(
                                        new UiDocument.Link("node-a", "node-b"),
                                        new UiDocument.Link("node-a", "node-c"),
                                        new UiDocument.Link("node-b", "node-c")),
                                true)
                        .action(new ActionId("showcase:move"));
        for (String key : List.of("node-a", "node-b", "node-c")) {
            var initial =
                    key.equals("node-a")
                            ? new UiDocument.Bounds(12, 22, 90, 18)
                            : key.equals("node-b")
                                    ? new UiDocument.Bounds(166, 22, 90, 18)
                                    : new UiDocument.Bounds(86, 88, 100, 18);
            var bounds = positions.getOrDefault(key, initial);
            graph.add(
                    UiNodes.node(key, UiDocument.Kind.BUTTON)
                            .at(bounds.x(), bounds.y())
                            .size(bounds.width(), bounds.height())
                            .text(
                                    text(player, "Узел ", "Node ")
                                            + key.substring(5).toUpperCase(Locale.ROOT))
                            .tooltip(text(player, "Нажми или перетащи", "Click or drag"))
                            .action(new ActionId("showcase:node"))
                            .build());
        }
        var root =
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .at(0, 32)
                        .size(280, 140)
                        .text(text(player, "Граф узлов", "Node graph"))
                        .add(
                                UiNodes.node("selection", UiDocument.Kind.TEXT)
                                        .size(280, 18)
                                        .text(
                                                graphSelected.containsKey(player.getUniqueId())
                                                        ? text(
                                                                        player,
                                                                        "Выбран: Узел ",
                                                                        "Selected: Node ")
                                                                + graphSelected
                                                                        .get(player.getUniqueId())
                                                                        .substring(5)
                                                                        .toUpperCase(Locale.ROOT)
                                                        : text(player, "Выбран: —", "Selected: —"))
                                        .build(),
                                graph.build())
                        .build();
        return new UiDocument(new ActionId("showcase:graph"), UiDocument.SCHEMA, root);
    }

    private UiDocument table(Player player) {
        var state = tableState(player.getUniqueId());
        boolean russian = ru(player);
        var definition = tableDefinition(russian);
        var page = new UiDocument.VirtualPage(10000, 0, 64, 18, state.generation());
        var table =
                UiTables.table(
                        "table",
                        definition,
                        page,
                        tableRows(0, 64, state, russian),
                        new ActionId("showcase:table-page"),
                        "id",
                        state.ascending());
        var root =
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .at(0, 32)
                        .size(280, 128)
                        .text(text(player, "Таблица", "Table"))
                        .add(table)
                        .build();
        return new UiDocument(new ActionId("showcase:table"), UiDocument.SCHEMA, root);
    }

    private List<UiDocument.Node> tableRows(
            int start, int count, TableState state, boolean russian) {
        var rows = new ArrayList<UiDocument.Node>();
        var definition = tableDefinition(russian);
        for (int index = start; index < start + count; index++) {
            int id = state.ascending() ? index : 9999 - index;
            rows.add(
                    UiTables.row(
                            definition,
                            "table-record-" + id,
                            List.of(Integer.toString(id), (russian ? "Запись " : "Record ") + id),
                            state.selected() == id,
                            new ActionId("showcase:table-select")));
        }
        return List.copyOf(rows);
    }

    private UiDocument catalog(Player player) {
        var list =
                UiNodes.node("records", UiDocument.Kind.LIST)
                        .at(0, 24)
                        .size(270, 88)
                        .page(10000, 0, 64, 18)
                        .action(new ActionId("showcase:page"))
                        .add(catalogRows(0, 64, ru(player)).toArray(UiDocument.Node[]::new));
        var root =
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .at(0, 32)
                        .size(280, 144)
                        .text(text(player, "Каталог", "Catalog"))
                        .add(
                                UiNodes.node("caption", UiDocument.Kind.TEXT)
                                        .size(270, 18)
                                        .text(
                                                text(
                                                        player,
                                                        "10 000 записей · Home / End",
                                                        "10,000 records · Home / End"))
                                        .build(),
                                list.build(),
                                UiNodes.node("selected", UiDocument.Kind.TEXT)
                                        .at(0, 118)
                                        .size(270, 18)
                                        .text(
                                                text(player, "Выбрано: ", "Selected: ")
                                                        + catalogSelected.getOrDefault(
                                                                player.getUniqueId(), -1))
                                        .build())
                        .build();
        return new UiDocument(new ActionId("showcase:catalog"), UiDocument.SCHEMA, root);
    }

    private List<UiDocument.Node> catalogRows(int start, int count, boolean russian) {
        var rows = new ArrayList<UiDocument.Node>();
        for (int index = start; index < start + count; index++)
            rows.add(
                    UiNodes.node("record-" + index, UiDocument.Kind.BUTTON)
                            .size(260, 18)
                            .text((russian ? "Запись " : "Record ") + index)
                            .action(new ActionId("showcase:record"))
                            .build());
        return List.copyOf(rows);
    }

    private UiDocument settings(Player player) {
        var value = preferences.getOrDefault(player.getUniqueId(), Preferences.initial());
        var root =
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .size(280, 144)
                        .text(text(player, "Настройки примера", "Example settings"))
                        .add(
                                UiNodes.node("enabled", UiDocument.Kind.CHECKBOX)
                                        .at(0, 4)
                                        .size(130, 18)
                                        .text(text(player, "Включено", "Enabled"))
                                        .checked(value.enabled)
                                        .tooltip(
                                                text(
                                                        player,
                                                        "Состояние подтверждает сервер",
                                                        "The server confirms this value"))
                                        .action(new ActionId("showcase:enabled"))
                                        .build(),
                                UiNodes.node("volume", UiDocument.Kind.SLIDER)
                                        .at(0, 32)
                                        .size(270, 18)
                                        .text(text(player, "Значение", "Value"))
                                        .number(value.volume, 0, 100, 5)
                                        .tooltip(
                                                text(
                                                        player,
                                                        "Мышь или стрелки; шаг 5",
                                                        "Mouse or arrows; step 5"))
                                        .action(new ActionId("showcase:volume"))
                                        .build(),
                                UiNodes.node("quantity", UiDocument.Kind.NUMBER_FIELD)
                                        .at(0, 62)
                                        .size(130, 18)
                                        .text(text(player, "Количество", "Quantity"))
                                        .number(value.quantity, 1, 20, 1)
                                        .tooltip(
                                                text(
                                                        player,
                                                        "Целое число от 1 до 20",
                                                        "Integer from 1 to 20"))
                                        .action(new ActionId("showcase:quantity"))
                                        .build(),
                                UiNodes.node("query", UiDocument.Kind.SEARCH)
                                        .at(140, 62)
                                        .size(130, 18)
                                        .text(value.query)
                                        .tooltip(
                                                text(
                                                        player,
                                                        "Поиск в данных примера",
                                                        "Search example data"))
                                        .action(new ActionId("showcase:query"))
                                        .build(),
                                UiNodes.node("status", UiDocument.Kind.TEXT)
                                        .at(0, 94)
                                        .size(270, 36)
                                        .text(
                                                text(player, "Сервер: ", "Server: ")
                                                        + value.enabled
                                                        + " / "
                                                        + value.volume
                                                        + " / "
                                                        + value.quantity
                                                        + " / "
                                                        + value.query)
                                        .build())
                        .build();
        return new UiDocument(new ActionId("showcase:settings"), UiDocument.SCHEMA, root);
    }

    private UiDocument document(Player player) {
        var entries = new ArrayList<UiDocument.Node>();
        for (int i = 0; i < 10; i++)
            entries.add(
                    new UiDocument.Node(
                            "entry-" + i,
                            UiDocument.Kind.BUTTON,
                            new UiDocument.Bounds(0, 0, 110, 18),
                            text(player, "Строка ", "Row ") + i,
                            new ActionId("showcase:select"),
                            true,
                            List.of()));
        var children =
                List.of(
                        UiDocument.Node.leaf(
                                "counter",
                                UiDocument.Kind.TEXT,
                                new UiDocument.Bounds(0, 0, 270, 20),
                                text(player, "Счётчик: ", "Counter: ")
                                        + counters.getOrDefault(player.getUniqueId(), 0)),
                        new UiDocument.Node(
                                "increment",
                                UiDocument.Kind.BUTTON,
                                new UiDocument.Bounds(0, 30, 130, 20),
                                "+1",
                                new ActionId("showcase:increment"),
                                true,
                                List.of()),
                        new UiDocument.Node(
                                "input",
                                UiDocument.Kind.TEXT_FIELD,
                                new UiDocument.Bounds(0, 60, 130, 20),
                                formValues.getOrDefault(player.getUniqueId(), ""),
                                new ActionId("showcase:input"),
                                true,
                                List.of()),
                        new UiDocument.Node(
                                "list",
                                UiDocument.Kind.LIST,
                                new UiDocument.Bounds(150, 30, 120, 66),
                                "",
                                null,
                                true,
                                entries));
        return new UiDocument(
                new ActionId("showcase:main"),
                UiDocument.SCHEMA,
                new UiDocument.Node(
                        "root",
                        UiDocument.Kind.PANEL,
                        new UiDocument.Bounds(0, 0, 280, 110),
                        "",
                        null,
                        true,
                        children));
    }

    @org.bukkit.event.EventHandler
    public void quit(org.bukkit.event.player.PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        canvasHits.clear(id);
        actorAim.clear(id);
        sceneCues.remove(id);
        adaptiveReplies.remove(id);
        adaptivePrimary.remove(id);
        canvasReduced.remove(id);
        sessions.remove(id);
        delegated.remove(id);
        counters.remove(id);
        formValues.remove(id);
        noteValues.remove(id);
        modes.remove(id);
        radioValues.remove(id);
        preferences.remove(id);
        catalogSelected.remove(id);
        tableStates.remove(id);
        graphPositions.remove(id);
        graphSelected.remove(id);
    }

    @Override
    public void onDisable() {
        canvasHits.clear();
        actorAim.clear();
        sceneCues.clear();
        adaptiveReplies.clear();
        adaptivePrimary.clear();
        canvasReduced.clear();
        if (tablePages != null) tablePages.close();
        tableStates.clear();
        graphPositions.clear();
        graphSelected.clear();
        if (catalogPages != null) catalogPages.close();
        if (late != null) late.close();
        if (inventory != null) inventory.close();
        if (owner != null) owner.close();
        if (chat != null) chat.close();
        sessions.clear();
        delegated.clear();
        counters.clear();
        preferences.clear();
        catalogSelected.clear();
        formValues.clear();
        noteValues.clear();
        modes.clear();
        radioValues.clear();
    }
}
