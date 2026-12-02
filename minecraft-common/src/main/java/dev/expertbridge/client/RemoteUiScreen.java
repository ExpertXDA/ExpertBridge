package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.client.RemoteUiFocus.FocusState;
import dev.expertbridge.core.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/** Client presentation; local scroll, focus and drafts do not assign server values. */
public final class RemoteUiScreen extends Screen {
    private static final UiNavigationMemory navigationMemory = new UiNavigationMemory();

    public static void clearNavigation() {
        navigationMemory.clear();
    }

    private SceneOverlayController sceneOverlay;
    private List<Button> overlayButtons=List.of();
    /** Native widgets supply focus, narration, click sound and keyboard input only. One overlay paints them. */
    private void syncOverlayWidgets(){if(sceneOverlay==null)return;var next=sceneOverlay.controls(width,height);if(next.equals(overlayButtons))return;var focused=getFocused();clearWidgets();overlayButtons=next;for(var button:next)addWidget(button);setFocused(UiWidgetFocus.retain(focused,next));}

    public boolean suppressHud(){return sceneOverlay!=null&&sceneOverlay.hideHud();}
    private void overlayAction(UiDocument.Node node,String value){if(node.action()==null||!enabled.contains(node.key())||!UiSupport.actionValue(node,value))return;ClientBridge.uiSend(new Wire.UiAction(snapshot.epoch(),session(),revision(),sequence++,node.key(),value));}
    private StyledUiController styled;
    private List<AbstractWidget> styledWidgets=List.of();
    private void syncStyledWidgets(){if(styled==null)return;var next=styled.controls(width,height);if(next.equals(styledWidgets))return;var focused=getFocused();clearWidgets();styledWidgets=next;for(var widget:next)addWidget(widget);setFocused(UiWidgetFocus.retain(focused,next));}
    private FocusState reopenedFocus;
    private boolean animateLayout;
    private final long opened = localNow();
    private int surfaceX, surfaceY, surfaceWidth, surfaceHeight;

    private boolean illustrated() {
        return UiResponsiveLayout.illustrated(snapshot.document().root());
    }

    private UiWire.Snapshot snapshot;
    private Map<String, UiDocument.Node> nodes;
    private Set<String> enabled;
    private long sequence;
    private boolean remoteClose;

    private static final class Pending {
        final Wire.UiAction request;
        final long started;
        long sent;
        int retries;
        Wire.UiResult reply;

        Pending(Wire.UiAction request) {
            this.request = request;
            started = sent = System.nanoTime() / 1_000_000;
        }
    }

    private final Map<String, net.minecraft.world.item.ItemStack> icons = new HashMap<>();
    private final Map<String, UiCanvas.Scene> canvasScenes = new HashMap<>();
    private final Map<String, Long> canvasStarted = new HashMap<>(),
            flashes = new LinkedHashMap<>();
    private final Map<String, RemoteEntityPreview> entityScenes = new HashMap<>();
    private final Map<String, RemotePreviewEditor> previewEditors = new HashMap<>();
    private String draggingPreview;
    private void cancelPreviewGestures() {
        previewEditors.values().forEach(RemotePreviewEditor::cancel);
        draggingPreview = null;
    }
    private final RemotePlayerPortrait portraits = new RemotePlayerPortrait();
    private final UiActionVisuals actionVisuals = new UiActionVisuals();
    private final UiScalarTransitions numberTransitions = new UiScalarTransitions();
    private final Map<String, UiActionVisuals.Point> layoutAnchors = new HashMap<>();
    private final Map<String, Integer> metricLabelHeights = new HashMap<>();

    private Map<String, UiActionVisuals.Point> anchors() {
        var result = new HashMap<>(layoutAnchors);
        for (var entry : controls.entrySet()) {
            var w = entry.getValue();
            var clip = clips.get(entry.getKey());
            if (clip == null) continue;
            var visible =
                    clip.intersect(
                            new Rect(
                                    w.getX(),
                                    w.getY(),
                                    w.getX() + w.getWidth(),
                                    w.getY() + w.getHeight()));
            if (!visible.empty())
                result.put(
                        entry.getKey(),
                        new UiActionVisuals.Point(
                                (visible.x + visible.right) / 2.0,
                                (visible.y + visible.bottom) / 2.0));
        }
        return result;
    }

    private void numbers() {
        var keep = new HashSet<String>();
        for (var node : nodes.values())
            if (node.control() instanceof UiMetric metric) {
                keep.add(node.key());
                numberTransitions.target(
                        node.key(),
                        metric.value(),
                        localNow(),
                        presentation().reducedMotion() ? 0 : metric.transitionMillis());
            }
        numberTransitions.retain(keep);
    }

    private void visualReplies() {
        var points = anchors();
        var keep = new HashSet<>(nodes.keySet());
        for (var node : nodes.values()) {
            if (node.control() instanceof UiEffects.Button visual) {
                actionVisuals.caption(
                        node.key(), visual.symbol().isEmpty() ? node.text() : visual.symbol());
                visual.reply()
                        .ifPresent(
                                reply ->
                                        actionVisuals.reply(
                                                node.key(),
                                                reply,
                                                points,
                                                localNow(),
                                                presentation().reducedMotion()));
            }
            if (node.control() instanceof UiEffects.Replies replies)
                for (var receipt : replies.receipts()) {
                    keep.add(receipt.source());
                    actionVisuals.reply(
                            receipt.source(),
                            receipt.reply(),
                            points,
                            localNow(),
                            presentation().reducedMotion());
                }
        }
        actionVisuals.retain(keep);
    }

    private final UiTransitions transitions = new UiTransitions();
    private final Map<String, Integer> viewHeights = new HashMap<>();

    private UiPresentation presentation() {
        return snapshot.document().root().control() instanceof UiPresentation p
                ? p
                : UiPresentation.DEFAULTS;
    }

    private static long localNow() {
        return System.nanoTime() / 1_000_000;
    }

    private void scenes(UiWire.Snapshot value) {
        var keep = new HashSet<String>();
        for (var node : value.document().index().values())
            if (node.control() instanceof UiCanvas.Scene scene) {
                keep.add(node.key());
                if (!scene.equals(canvasScenes.get(node.key())))
                    canvasStarted.put(node.key(), localNow());
                canvasScenes.put(node.key(), scene);
            }
        canvasScenes.keySet().retainAll(keep);
        canvasStarted.keySet().retainAll(keep);
    }

    private void icons(UiWire.Snapshot value) {
        var decoded = new HashMap<String, net.minecraft.world.item.ItemStack>();
        for (var node : value.document().index().values())
            if (node.kind() == UiDocument.Kind.ICON)
                decoded.put(node.key(), UiItemCodec.decode(node.text()));
        icons.clear();
        icons.putAll(decoded);
    }

    private final Map<String, Pending> pending = new HashMap<>();
    private String feedback = "";
    private boolean applying;

    public void result(Wire.UiResult result) {
        for (var entry : List.copyOf(pending.entrySet()))
            if (entry.getValue().request.sequence() == result.sequence()) {
                if (result.revision() > revision()) {
                    entry.getValue().reply = result;
                    return;
                }
                pending.remove(entry.getKey());
                if(styled!=null&&result.outcome()!=Uis.Outcome.DISPATCHED)styled.rejected();
                if (result.outcome() != Uis.Outcome.DISPATCHED && previewEditors.containsKey(entry.getKey()))
                    previewEditors.get(entry.getKey()).reset();
                actionVisuals.transport(
                        result.sequence(),
                        result.outcome() == Uis.Outcome.DISPATCHED,
                        anchors(),
                        localNow(),
                        presentation().reducedMotion());
                var node = nodes.get(entry.getKey());
                var control = controls.get(entry.getKey());
                if (control != null && node != null) {
                    control.active = enabled.contains(node.key());
                    if (node.control() instanceof UiDocument.Graph)
                        for (var child : node.children()) {
                            var nested = controls.get(child.key());
                            if (nested != null)
                                nested.active =
                                        enabled.contains(child.key())
                                                && !pending.containsKey(child.key());
                        }
                    if (node.control() instanceof UiDocument.Toggle toggle) {
                        drafts.put(node.key(), Boolean.toString(toggle.checked()));
                        control.setMessage(label(node));
                    }
                    if (control instanceof RemoteSlider slider)
                        slider.serverValue((UiDocument.Numeric) node.control());
                }
                feedback =
                        result.outcome() == Uis.Outcome.DISPATCHED
                                ? ""
                                : ClientBridge.text("ui_action_error").getString();
            }
    }

    private final Map<String, String> drafts = new HashMap<>();
    private final Map<String, Long> dirty = new HashMap<>();
    private final Map<String, AbstractWidget> controls = new LinkedHashMap<>();
    private final List<Placed> labels = new ArrayList<>();
    private final Set<String> canvasLayers = new HashSet<>();
    private final Map<String, Rect> aimSceneClips = new HashMap<>();
    private final Map<String, Rect> clips = new HashMap<>(), scrollRects = new LinkedHashMap<>();
    private final Map<String, UiRadioState> radioStates = new HashMap<>();
    private boolean rebuilding;
    private final Map<String, UiDropdownState> dropdownStates = new HashMap<>();
    private final Map<String, UiGraphViewport> graphViews = new HashMap<>();
    private final Map<String, GraphPlaced> graphPlaces = new LinkedHashMap<>();
    private final Map<String, String> graphParents = new HashMap<>();
    private String panningGraph;
    private UiGraphPan panGesture;

    private record GraphPlaced(UiDocument.Node node, int x, int y, Rect clip) {}

    private final Map<String, Integer> offsets = new HashMap<>(), limits = new HashMap<>();
    private final Map<String, String> requestedRanges = new HashMap<>();
    private final Map<String, Long> requestedAt = new HashMap<>();
    private final Set<String> retryRanges = new HashSet<>();

    private record Rect(int x, int y, int right, int bottom) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < right && my >= y && my < bottom;
        }

        boolean empty() {
            return x >= right || y >= bottom;
        }

        Rect intersect(Rect b) {
            return new Rect(
                    Math.max(x, b.x),
                    Math.max(y, b.y),
                    Math.min(right, b.right),
                    Math.min(bottom, b.bottom));
        }
    }

    private record Placed(UiDocument.Node node, int x, int y, int width, int height, Rect clip) {}

    public RemoteUiScreen(UiWire.Snapshot snapshot) { this(snapshot, 0); }

    public RemoteUiScreen(UiWire.Snapshot snapshot, long firstSequence) {
        super(
                Component.literal(
                        snapshot.document().root().text().isBlank()
                                ? "ExpertBridge"
                                : snapshot.document().root().text()));
        sequence = Math.max(0, firstSequence);
        this.snapshot = snapshot;
        this.nodes = snapshot.document().index();
        enabled = snapshot.document().enabledKeys();
        if (snapshot.document().root().control() instanceof UiStyledWindow)
            styled = new StyledUiController(session(), snapshot.document(), this::action,
                    key -> enabled.contains(key) && !pending.containsKey(key));
        if(snapshot.document().root().control() instanceof UiSceneOverlay)sceneOverlay=new SceneOverlayController(snapshot.document(),this::overlayAction);
        icons(snapshot);
        navigationMemory
                .restore(snapshot.document().template().value(), nodes.keySet(), localNow())
                .ifPresent(
                        state -> {
                            offsets.putAll(state.offsets());
                            state.focus()
                                    .filter(
                                            f ->
                                                    nodes.get(f.key()).text().equals(f.text())
                                                            || nodes.get(f.key()).kind()
                                                                            == UiDocument.Kind
                                                                                    .SEARCH
                                                                    && nodes.get(f.key())
                                                                            .text()
                                                                            .equalsIgnoreCase(
                                                                                    f.text()))
                                    .ifPresent(
                                            f ->
                                                    reopenedFocus =
                                                            new FocusState(
                                                                    f.key(),
                                                                    null,
                                                                    f.cursor(),
                                                                    f.highlight(),
                                                                    f.display(),
                                                                    f.scroll()));
                        });
    }

    public UUID session() {
        return snapshot.session();
    }

    public long revision() {
        return snapshot.revision();
    }

    public void update(UiWire.Snapshot value) {
        if (!value.session().equals(session()) || value.revision() <= revision()) return;
        if(value.document().root().control() instanceof UiSceneOverlay){snapshot=value;nodes=value.document().index();enabled=value.document().enabledKeys();if(sceneOverlay==null){sceneOverlay=new SceneOverlayController(value.document(),this::overlayAction);overlayButtons=List.of();clearWidgets();}else sceneOverlay.update(value.document());syncOverlayWidgets();return;}
        if(sceneOverlay!=null){sceneOverlay.clear();sceneOverlay=null;overlayButtons=List.of();clearWidgets();}
        if (value.document().root().control() instanceof UiStyledWindow) {
            snapshot=value; nodes=value.document().index(); enabled=value.document().enabledKeys();
            if(styled==null) styled=new StyledUiController(session(),value.document(),this::action,key->enabled.contains(key)&&!pending.containsKey(key));
            else styled.update(value.document());
            syncStyledWidgets();
            for(var p:List.copyOf(pending.values()))if(p.reply!=null&&p.reply.revision()<=revision())result(p.reply);
            return;
        }
        if(styled!=null){styled.clear();styled=null;styledWidgets=List.of();clearWidgets();}
        var before = nodes;
        var after = value.document().index();
        boolean same =
                before.keySet().equals(after.keySet())
                        && before.entrySet().stream()
                                .allMatch(
                                        e -> {
                                            var n = after.get(e.getKey());
                                            return e.getValue().kind() == n.kind()
                                                    && e.getValue().bounds().equals(n.bounds())
                                                    && Objects.equals(
                                                            (e.getValue().control()
                                                                                    instanceof
                                                                                    UiDocument
                                                                                            .VirtualPage
                                                                            || e.getValue()
                                                                                            .control()
                                                                                    instanceof
                                                                                    UiDocument.Graph
                                                                            || e.getValue()
                                                                                            .control()
                                                                                    instanceof
                                                                                    UiPresentation
                                                                            || e.getValue()
                                                                                            .control()
                                                                                    instanceof
                                                                                    UiDocument
                                                                                            .Adaptive
                                                                            || e.getValue()
                                                                                            .control()
                                                                                    instanceof
                                                                                    UiInsets)
                                                                    ? e.getValue().control()
                                                                    : null,
                                                            (n.control()
                                                                                    instanceof
                                                                                    UiDocument
                                                                                            .VirtualPage
                                                                            || n.control()
                                                                                    instanceof
                                                                                    UiDocument.Graph
                                                                            || n.control()
                                                                                    instanceof
                                                                                    UiPresentation
                                                                            || n.control()
                                                                                    instanceof
                                                                                    UiDocument
                                                                                            .Adaptive
                                                                            || n.control()
                                                                                    instanceof
                                                                                    UiInsets)
                                                                    ? n.control()
                                                                    : null)
                                                    && e.getValue().children().stream()
                                                            .map(UiDocument.Node::key)
                                                            .toList()
                                                            .equals(
                                                                    n.children().stream()
                                                                            .map(
                                                                                    UiDocument.Node
                                                                                            ::key)
                                                                            .toList());
                                        });
        icons(value);
        scenes(value);
        snapshot = value;
        nodes = after;
        for (var key : List.copyOf(previewEditors.keySet())) {
            var next = after.get(key);
            if (next == null || !(next.control() instanceof UiPreviewEditor editor)) {
                previewEditors.remove(key).clear();
            } else {
                previewEditors.get(key).update(editor);
                var previous = before.get(key);
                if (previous != null && !Objects.equals(previous.action(), next.action()))
                    previewEditors.get(key).cancel();
                if (!value.document().enabled(key)) previewEditors.get(key).cancel();
            }
        }
        if (draggingPreview != null && (!previewEditors.containsKey(draggingPreview)
                || !previewEditors.get(draggingPreview).dragging())) draggingPreview = null;
        portraits.retain(
                after.values().stream()
                        .map(UiDocument.Node::control)
                        .filter(c -> c instanceof UiPlayerPortrait)
                        .map(c -> (UiPlayerPortrait) c)
                        .toList());
        enabled = value.document().enabledKeys();
        numbers();
        entityScenes.keySet().retainAll(after.keySet());
        for (var entry : after.entrySet()) {
            var old = before.get(entry.getKey());
            if (old != null
                    && entry.getValue().kind() == UiDocument.Kind.TEXT
                    && !old.text().equals(entry.getValue().text()))
                flashes.put(entry.getKey(), localNow());
        }
        while (flashes.size() > 256) flashes.remove(flashes.keySet().iterator().next());
        flashes.keySet().retainAll(after.keySet());
        for (var entry : before.entrySet()) {
            var next = after.get(entry.getKey());
            if (next == null) continue;
            var old = entry.getValue();
            if (old.kind() != next.kind() || !Objects.equals(old.action(), next.action())) {
                pending.remove(entry.getKey());
                drafts.remove(entry.getKey());
                dirty.remove(entry.getKey());
                graphViews.remove(entry.getKey());
                dropdownStates.remove(entry.getKey());
                radioStates.remove(entry.getKey());
            }
            if (old.control() instanceof UiDocument.VirtualPage previous
                    && (!(next.control() instanceof UiDocument.VirtualPage current)
                            || previous.generation() != current.generation())) {
                offsets.remove(entry.getKey());
                requestedRanges.remove(entry.getKey());
                requestedAt.remove(entry.getKey());
                retryRanges.remove(entry.getKey());
                clearPending(old);
            }
        }
        for (var p : List.copyOf(pending.values()))
            if (p.reply != null && p.reply.revision() <= revision()) result(p.reply);
        pending.keySet().retainAll(after.keySet());
        drafts.keySet().retainAll(after.keySet());
        dirty.keySet().retainAll(after.keySet());
        offsets.keySet().retainAll(after.keySet());
        requestedRanges.keySet().retainAll(after.keySet());
        requestedAt.keySet().retainAll(after.keySet());
        retryRanges.retainAll(after.keySet());
        graphViews.keySet().retainAll(after.keySet());
        dropdownStates.keySet().retainAll(after.keySet());
        radioStates.keySet().retainAll(after.keySet());
        if (panningGraph != null
                && (!after.containsKey(panningGraph)
                        || !(after.get(panningGraph).control() instanceof UiDocument.Graph))) {
            panningGraph = null;
            panGesture = null;
        }
        if (!same
                || UiResponsiveLayout.adaptive(value.document().root())
                        && before.entrySet().stream()
                                .anyMatch(
                                        e ->
                                                (e.getValue().kind() == UiDocument.Kind.TEXT
                                                                && !e.getValue()
                                                                        .text()
                                                                        .equals(
                                                                                after.get(
                                                                                                e
                                                                                                        .getKey())
                                                                                        .text())
                                                        || e.getValue().kind()
                                                                        == UiDocument.Kind.METRIC
                                                                && !e.getValue()
                                                                        .control()
                                                                        .equals(
                                                                                after.get(
                                                                                                e
                                                                                                        .getKey())
                                                                                        .control())))) {
            animateLayout = UiTransitions.canAnimateLayout(before, after);
            rebuildWidgets();
            return;
        }
        for (var e : controls.entrySet()) {
            var node = after.get(e.getKey());
            if (node == null) continue;
            var widget = e.getValue();
            widget.active =
                    enabled.contains(node.key())
                            && (textWidget(widget) || !pending.containsKey(e.getKey()))
                            && !pending.containsKey(graphParents.get(e.getKey()));
            widget.setTooltip(
                    node.tooltip().isBlank()
                            ? null
                            : Tooltip.create(Component.literal(node.tooltip())));
            if (!enabled.contains(node.key()) && widget == getFocused()) setFocused(null);
            if (node.control() instanceof UiDocument.Toggle toggle
                    && !pending.containsKey(node.key()))
                drafts.put(node.key(), Boolean.toString(toggle.checked()));
            if (widget instanceof EditBox field) {
                if (!field.isFocused()
                        && !dirty.containsKey(node.key())
                        && !pending.containsKey(node.key())) {
                    String next = initial(node);
                    drafts.put(node.key(), next);
                    applying = true;
                    try {
                        field.setValue(next);
                    } finally {
                        applying = false;
                    }
                }
            } else if (widget instanceof RemoteChoiceCard card) {
                card.document(Component.literal(node.text()), (UiCard) node.control());
            } else if (widget instanceof RemoteRadio radio) {
                radio.document(node.text(), (UiDocument.Choice) node.control());
            } else if (widget instanceof RemoteDropdown dropdown) {
                dropdown.document(node.text(), (UiDocument.Choice) node.control());
            } else if (widget instanceof MultiLineEditBox field) {
                if (!field.isFocused()
                        && !dirty.containsKey(node.key())
                        && !pending.containsKey(node.key())) {
                    String next = initial(node);
                    drafts.put(node.key(), next);
                    applying = true;
                    try {
                        field.setValue(next);
                    } finally {
                        applying = false;
                    }
                }
            } else if (widget instanceof RemoteGraphPane) {
                widget.setMessage(
                        ClientBridge.text("ui_graph_narration", Component.literal(node.text())));
            } else if (widget instanceof RemoteSlider slider) {
                if (!pending.containsKey(node.key()))
                    slider.serverValue((UiDocument.Numeric) node.control());
            } else if (widget instanceof RemoteTableRow row)
                row.label(
                        Component.literal(node.text()),
                        ((UiDocument.Selection) node.control()).selected());
            else widget.setMessage(label(node));
        }
        for (int i = 0; i < labels.size(); i++) {
            var p = labels.get(i);
            labels.set(i, new Placed(after.get(p.node.key()), p.x, p.y, p.width, p.height, p.clip));
        }
        visualReplies();
    }

    private void clearPending(UiDocument.Node node) {
        pending.remove(node.key());
        for (var child : node.children()) clearPending(child);
    }

    private static boolean textWidget(Object widget) {
        return widget instanceof EditBox || widget instanceof MultiLineEditBox;
    }

    private static String initial(UiDocument.Node node) {
        return node.control() instanceof UiDocument.Numeric number
                ? RemoteSlider.format(number.value())
                : node.control() instanceof UiDocument.Toggle toggle
                        ? Boolean.toString(toggle.checked())
                        : node.text();
    }

    private Component label(UiDocument.Node node) {
        return Component.literal(
                node.control() instanceof UiDocument.Toggle
                        ? (Boolean.parseBoolean(drafts.getOrDefault(node.key(), initial(node)))
                                        ? "[Р Р†РЎС™РІР‚Сљ] "
                                        : "[ ] ")
                                + node.text()
                        : node.text());
    }

    private void action(UiDocument.Node node, String value) {
        if (node.action() == null
                || !enabled.contains(node.key())
                || pending.containsKey(node.key())
                || !UiSupport.actionValue(node, value)) return;
        var request =
                new Wire.UiAction(
                        snapshot.epoch(), session(), revision(), sequence++, node.key(), value);
        pending.put(node.key(), new Pending(request));
        if (node.control() instanceof UiEffects.Button visual)
            actionVisuals.begin(
                    node.key(),
                    request.sequence(),
                    visual.symbol().isEmpty() ? node.text() : visual.symbol(),
                    visual,
                    anchors(),
                    localNow());
        var control = controls.get(node.key());
        if (control != null && !textWidget(control)) control.active = false;
        if (node.control() instanceof UiDocument.Graph)
            for (var child : node.children()) {
                var nested = controls.get(child.key());
                if (nested != null) nested.active = false;
            }
        ClientBridge.uiSend(request);
    }

    private FocusState focusState() {
        return RemoteUiFocus.capture(controls, graphParents, this::getFocused);
    }

    private void restoreFocus(FocusState state) {
        RemoteUiFocus.restore(state, controls, enabled, this::setFocused);
    }

    @Override
    protected void rebuildWidgets() {
        cancelPreviewGestures();
        var focus = focusState();
        rebuilding = true;
        try {
            super.rebuildWidgets();
            restoreFocus(focus);
        } finally {
            rebuilding = false;
        }
    }

    @Override
    protected void init() {
        if(sceneOverlay!=null){overlayButtons=List.of();syncOverlayWidgets();return;}
        if(styled!=null){styled.cancel();styledWidgets=List.of();syncStyledWidgets();return;}
        controls.clear();
        labels.clear();
        canvasLayers.clear();
        aimSceneClips.clear();
        layoutAnchors.clear();
        metricLabelHeights.clear();
        clips.clear();
        scrollRects.clear();
        limits.clear();
        graphPlaces.clear();
        graphParents.clear();
        viewHeights.clear();
        scenes(snapshot);
        numbers();
        var style = presentation();
        if (!illustrated() && snapshot.document().root().control() instanceof UiPresentation) {
            var children = snapshot.document().root().children();
            var flexible =
                    children.stream().filter(n -> n.kind() == UiDocument.Kind.SCROLL).findFirst();
            if (flexible.isPresent()) {
                int fixed =
                        children.stream()
                                        .filter(n -> n != flexible.get())
                                        .mapToInt(n -> (int) n.bounds().height())
                                        .sum()
                                + Math.max(0, children.size() - 1) * 4;
                viewHeights.put(flexible.get().key(), Math.max(32, height - 64 - fixed));
            }
        }
        var root =
                UiResponsiveLayout.window(
                        snapshot.document().root(),
                        width,
                        height,
                        (text, available) ->
                                Math.max(
                                        font.lineHeight,
                                        font.split(Component.literal(text), available).size()
                                                * font.lineHeight));
        int left = Math.max(8, (width - (int) root.bounds().width()) / 2);
        int top =
                illustrated() ? Math.max(36, (height - (int) root.bounds().height()) / 2 + 6) : 30;
        surfaceX = left - 10;
        surfaceY = top - 26;
        surfaceWidth = (int) root.bounds().width() + 20;
        surfaceHeight = (int) root.bounds().height() + 38;
        place(root, left, top, new Rect(left, top, width - left, height - 24));
        var close =
                new BridgeButton(
                        illustrated() ? surfaceX + surfaceWidth - 21 : width - 74,
                        illustrated() ? surfaceY + 5 : height - 26,
                        illustrated() ? 15 : 66,
                        illustrated() ? 15 : 18,
                        illustrated() ? Component.literal("×") : Component.translatable("gui.done"),
                        0xff79dfff,
                        b -> onClose());
        controls.put("$close", close);
        clips.put("$close", new Rect(0, 0, width, height));
        addRenderableWidget(close);
        var targets = new HashMap<String, UiTransitions.Position>();
        for (var label : labels)
            targets.put(label.node.key(), new UiTransitions.Position(label.x, label.y));
        for (var entry : controls.entrySet())
            targets.put(
                    entry.getKey(),
                    new UiTransitions.Position(entry.getValue().getX(), entry.getValue().getY()));
        transitions.retarget(
                targets,
                localNow(),
                !animateLayout || style == UiPresentation.DEFAULTS || style.reducedMotion()
                        ? 0
                        : style.transitionMillis());
        animateLayout = false;
        if (reopenedFocus != null) {
            restoreFocus(reopenedFocus);
            reopenedFocus = null;
        }
        visualReplies();
    }

    private void place(UiDocument.Node node, int parentX, int parentY, Rect clip) {
        if (node.kind() == UiDocument.Kind.CANVAS)
            for (var child : node.children())
                if (child.kind() == UiDocument.Kind.CANVAS) canvasLayers.add(child.key());
        var bounds = node.bounds();
        int x = parentX + (int) bounds.x(), y = parentY + (int) bounds.y();
        int w = (int) bounds.width(),
                h = viewHeights.getOrDefault(node.key(), (int) bounds.height());
        if (w < 1 || h < 1) return;
        if (node.control() instanceof UiDocument.Graph graph) {
            placeGraph(node, graph, x, y, w, h, clip);
            return;
        }
        boolean scroll =
                node.kind() == UiDocument.Kind.SCROLL || node.kind() == UiDocument.Kind.LIST;
        Rect childClip = scroll ? clip.intersect(new Rect(x, y, x + w, y + h)) : clip;
        int content = 0;
        if (scroll) {
            if (node.control() instanceof UiDocument.VirtualPage page)
                content = UiListWindow.contentHeight(page);
            else {
                int cursor = 0;
                for (var child : node.children()) {
                    content =
                            Math.max(
                                    content,
                                    cursor
                                            + (int) child.bounds().y()
                                            + (int) child.bounds().height());
                    cursor += (int) child.bounds().height() + 4;
                }
            }
            int limit = Math.max(0, content - h);
            limits.put(node.key(), limit);
            offsets.compute(node.key(), (k, old) -> Math.clamp(old == null ? 0 : old, 0, limit));
            scrollRects.put(node.key(), childClip);
        }
        if (node.kind() == UiDocument.Kind.ROW
                && node.children().stream()
                        .anyMatch(child -> child.control() instanceof UiEntityAim)) {
            var sceneClip = clip.intersect(new Rect(x, y, x + w, y + h));
            for (var child : node.children()) {
                if (child.control() instanceof UiEntityAim)
                    aimSceneClips.put(child.key(), sceneClip);
                if (child.kind() == UiDocument.Kind.CANVAS) canvasLayers.add(child.key());
            }
        }
        Rect visible = clip.intersect(new Rect(x, y, x + w, y + h));
        if (!visible.empty()) {
            layoutAnchors.put(
                    node.key(),
                    new UiActionVisuals.Point(
                            (visible.x + visible.right) / 2.0, (visible.y + visible.bottom) / 2.0));
            if (node.control() instanceof UiDocument.Selection selection) {
                var row =
                        new RemoteTableRow(
                                x,
                                y,
                                w,
                                h,
                                Component.literal(node.text()),
                                selection.selected(),
                                b -> action(nodes.get(node.key()), ""));
                row.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
                row.setTooltip(
                        node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), row);
                clips.put(node.key(), clip);
                addRenderableWidget(row);
            } else if (node.control() instanceof UiCard card) {
                var widget =
                        new RemoteChoiceCard(
                                x,
                                y,
                                w,
                                h,
                                Component.literal(node.text()),
                                card,
                                b -> action(nodes.get(node.key()), ""));
                widget.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
                widget.setTooltip(
                        node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), widget);
                clips.put(node.key(), clip);
                addRenderableWidget(widget);
            } else if (node.kind() == UiDocument.Kind.BUTTON
                    || node.control() instanceof UiDocument.Toggle) {
                var widget =
                        new BridgeButton(
                                x,
                                y,
                                w,
                                Math.min(h, 24),
                                label(node),
                                0xff79dfff,
                                b -> {
                                    var current = nodes.get(node.key());
                                    if (current.control() instanceof UiDocument.Toggle) {
                                        String value =
                                                Boolean.toString(
                                                        !Boolean.parseBoolean(
                                                                drafts.getOrDefault(
                                                                        current.key(),
                                                                        initial(current))));
                                        drafts.put(current.key(), value);
                                        b.setMessage(label(current));
                                        action(current, value);
                                    } else action(current, "");
                                });
                widget.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
                widget.setTooltip(
                        node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), widget);
                clips.put(node.key(), clip);
                addRenderableWidget(widget);
            } else if (node.kind() == UiDocument.Kind.SLIDER) {
                var slider =
                        new RemoteSlider(
                                x,
                                y,
                                w,
                                Math.min(h, 24),
                                node.text(),
                                (UiDocument.Numeric) node.control(),
                                value -> action(nodes.get(node.key()), value));
                slider.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
                slider.setTooltip(
                        node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), slider);
                clips.put(node.key(), clip);
                addRenderableWidget(slider);
            } else if (node.kind() == UiDocument.Kind.RADIO) {
                var radio =
                        new RemoteRadio(
                                font,
                                x,
                                y,
                                w,
                                h,
                                node.text(),
                                (UiDocument.Choice) node.control(),
                                radioStates.computeIfAbsent(node.key(), key -> new UiRadioState()),
                                value -> action(nodes.get(node.key()), value));
                radio.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
                radio.setTooltip(
                        node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), radio);
                clips.put(node.key(), clip);
                addRenderableWidget(radio);
            } else if (node.kind() == UiDocument.Kind.DROPDOWN) {
                var state =
                        dropdownStates.computeIfAbsent(node.key(), key -> new UiDropdownState());
                var dropdown =
                        new RemoteDropdown(
                                font,
                                x,
                                y,
                                w,
                                Math.min(h, 24),
                                node.text(),
                                (UiDocument.Choice) node.control(),
                                state,
                                8,
                                30,
                                width - 8,
                                height - 34,
                                () -> {
                                    for (var entry : dropdownStates.entrySet())
                                        if (!entry.getKey().equals(node.key()))
                                            entry.getValue().close();
                                },
                                value -> action(nodes.get(node.key()), value),
                                () -> rebuilding);
                dropdown.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
                dropdown.setTooltip(
                        node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), dropdown);
                clips.put(node.key(), clip);
                addRenderableWidget(dropdown);
            } else if (node.kind() == UiDocument.Kind.MULTILINE) {
                var field =
                        MultiLineEditBox.builder()
                                .setX(x)
                                .setY(y)
                                .setPlaceholder(ClientBridge.text("ui_multiline_hint"))
                                .setTextColor(0xffeeeeff)
                                .setCursorColor(0xff79dfff)
                                .build(font, w, h, ClientBridge.text("ui_multiline_label"));
                field.setCharacterLimit(4096);
                field.setValue(drafts.getOrDefault(node.key(), initial(node)));
                field.setValueListener(
                        value -> {
                            if (!applying && !Objects.equals(drafts.get(node.key()), value)) {
                                drafts.put(node.key(), value);
                                dirty.put(node.key(), System.nanoTime() / 1_000_000);
                            }
                        });
                field.active = enabled.contains(node.key());
                field.setTooltip(
                        node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), field);
                clips.put(node.key(), clip);
                addRenderableWidget(field);
            } else if (node.kind() == UiDocument.Kind.TEXT_FIELD
                    || node.kind() == UiDocument.Kind.NUMBER_FIELD
                    || node.kind() == UiDocument.Kind.SEARCH) {
                var field =
                        new EditBox(font, x, y, w, Math.min(h, 24), Component.literal(node.text()));
                field.setMaxLength(node.kind() == UiDocument.Kind.NUMBER_FIELD ? 64 : 4096);
                field.setValue(drafts.getOrDefault(node.key(), initial(node)));
                if (node.kind() == UiDocument.Kind.NUMBER_FIELD)
                    field.setFilter(
                            value -> value.isEmpty() || value.matches("[-+]?[0-9]*\\.?[0-9]*"));
                if (node.kind() == UiDocument.Kind.SEARCH)
                    field.setHint(Component.literal(node.text()));
                field.setTooltip(
                        node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                drafts.putIfAbsent(node.key(), field.getValue());
                field.setResponder(
                        value -> {
                            if (!applying && !Objects.equals(drafts.get(node.key()), value)) {
                                drafts.put(node.key(), value);
                                dirty.put(node.key(), System.nanoTime() / 1_000_000);
                                if (node.kind() == UiDocument.Kind.NUMBER_FIELD)
                                    field.setTextColor(
                                            UiSupport.actionValue(nodes.get(node.key()), value)
                                                    ? 0xffeeeeee
                                                    : 0xffff8585);
                            }
                        });
                field.active = enabled.contains(node.key());
                controls.put(node.key(), field);
                clips.put(node.key(), clip);
                addRenderableWidget(field);
            } else if (node.kind() == UiDocument.Kind.METRIC) {
                metricLabelHeights.put(
                        node.key(),
                        Math.max(
                                font.lineHeight,
                                font.split(
                                                        Component.literal(
                                                                ((UiMetric) node.control())
                                                                        .label(node.text())),
                                                        w)
                                                .size()
                                        * font.lineHeight));
                labels.add(new Placed(node, x, y, w, h, visible));
            } else if (node.kind() == UiDocument.Kind.TEXT
                    || node.kind() == UiDocument.Kind.PROGRESS
                    || node.kind() == UiDocument.Kind.ICON
                    || node.kind() == UiDocument.Kind.PREVIEW_EDITOR
                    || node.kind() == UiDocument.Kind.MESH
                    || node.kind() == UiDocument.Kind.CANVAS
                    || (node.kind() == UiDocument.Kind.ENTITY_PREVIEW
                            || node.kind() == UiDocument.Kind.ACTOR_SCENE
                            || node.kind() == UiDocument.Kind.PLAYER_PORTRAIT))
                labels.add(
                        new Placed(
                                node, x, y, w, h, aimSceneClips.getOrDefault(node.key(), visible)));
        }
        var padding = node.control() instanceof UiInsets pad ? pad : new UiInsets(0, 0, 0, 0, 4);
        if (node.control() instanceof UiInsets)
            childClip =
                    childClip.intersect(
                            new Rect(
                                    x + padding.left(),
                                    y + padding.top(),
                                    x + w - padding.right(),
                                    y + h - padding.bottom()));
        int flow = scroll ? -offsets.get(node.key()) : 0;
        if (node.control() instanceof UiDocument.VirtualPage page)
            flow += page.start() * (page.rowHeight() + 4);
        for (var child : node.children()) {
            if (child.kind() == UiDocument.Kind.ACTION_FEEDBACK) continue;
            int dx = (node.kind() == UiDocument.Kind.ROW ? flow : 0) + padding.left(),
                    dy =
                            (scroll
                                                    || node.kind() == UiDocument.Kind.COLUMN
                                                    || node.control() instanceof UiInsets
                                            ? flow
                                            : 0)
                                    + padding.top();
            if (node.control() instanceof UiDocument.Selection) {
                var cellClip =
                        childClip.intersect(
                                new Rect(
                                        x + dx + 4,
                                        y + 1,
                                        x + dx + (int) child.bounds().width() - 4,
                                        y + h - 1));
                place(child, x + dx + 4, y + dy, cellClip);
            } else place(child, x + dx, y + dy, childClip);
            if (node.kind() == UiDocument.Kind.ROW) flow += (int) child.bounds().width() + 4;
            else if (scroll
                    || node.kind() == UiDocument.Kind.COLUMN
                    || node.control() instanceof UiInsets)
                flow +=
                        viewHeights.getOrDefault(child.key(), (int) child.bounds().height())
                                + padding.gap();
        }
    }

    private void placeGraph(
            UiDocument.Node node, UiDocument.Graph graph, int x, int y, int w, int h, Rect parent) {
        Rect clip = parent.intersect(new Rect(x, y, x + w, y + h));
        if (clip.empty()) return;
        var view = graphViews.computeIfAbsent(node.key(), k -> new UiGraphViewport());
        graphPlaces.put(node.key(), new GraphPlaced(node, x, y, clip));
        var pane =
                new RemoteGraphPane(
                        x,
                        y,
                        w,
                        h,
                        Component.literal(node.text()),
                        () -> {
                            view.reset();
                            rebuildWidgets();
                        });
        pane.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
        pane.setTooltip(Tooltip.create(ClientBridge.text("ui_graph_help")));
        controls.put(node.key(), pane);
        clips.put(node.key(), clip);
        addRenderableWidget(pane);
        for (var child : node.children()) {
            var bounds = child.bounds();
            int nx = x + (int) Math.round(view.x(bounds.x())),
                    ny = y + (int) Math.round(view.y(bounds.y())),
                    nw = Math.max(8, (int) Math.round(bounds.width() * view.zoom())),
                    nh = Math.max(7, (int) Math.round(bounds.height() * view.zoom()));
            if (clip.intersect(new Rect(nx, ny, nx + nw, ny + nh)).empty()) continue;
            var widget =
                    new RemoteGraphNode(
                            child.key(),
                            nx,
                            ny,
                            nw,
                            nh,
                            Component.literal(child.text()),
                            (int) Math.round(bounds.x()),
                            (int) Math.round(bounds.y()),
                            view.zoom(),
                            graph.movable(),
                            () -> action(nodes.get(child.key()), ""),
                            move -> action(nodes.get(node.key()), move.value()));
            widget.active =
                    enabled.contains(child.key())
                            && !pending.containsKey(node.key())
                            && !pending.containsKey(child.key());
            widget.setTooltip(
                    child.tooltip().isBlank()
                            ? null
                            : Tooltip.create(Component.literal(child.tooltip())));
            controls.put(child.key(), widget);
            clips.put(child.key(), clip);
            graphParents.put(child.key(), node.key());
            addRenderableWidget(widget);
        }
    }

    private int[] graphCenter(GraphPlaced placed, UiGraphViewport view, String key) {
        var control = controls.get(key);
        if (control instanceof RemoteGraphNode)
            return new int[] {
                control.getX() + control.getWidth() / 2, control.getY() + control.getHeight() / 2
            };
        var bounds = nodes.get(key).bounds();
        return new int[] {
            placed.x + (int) Math.round(view.x(bounds.x() + bounds.width() / 2)),
            placed.y + (int) Math.round(view.y(bounds.y() + bounds.height() / 2))
        };
    }

    private void renderGraphs(GuiGraphics graphics) {
        for (var placed : graphPlaces.values()) {
            var clip = placed.clip;
            graphics.enableScissor(clip.x, clip.y, clip.right, clip.bottom);
            graphics.fill(clip.x, clip.y, clip.right, clip.bottom, 0xff171620);
            var view = graphViews.get(placed.node.key());
            for (var link : ((UiDocument.Graph) placed.node.control()).links()) {
                var from = graphCenter(placed, view, link.from());
                var to = graphCenter(placed, view, link.to());
                int middle = (from[0] + to[0]) / 2, color = 0xff89819f;
                graphics.fill(
                        Math.min(from[0], middle),
                        from[1],
                        Math.max(from[0], middle) + 1,
                        from[1] + 1,
                        color);
                graphics.fill(
                        middle,
                        Math.min(from[1], to[1]),
                        middle + 1,
                        Math.max(from[1], to[1]) + 1,
                        color);
                graphics.fill(
                        Math.min(middle, to[0]),
                        to[1],
                        Math.max(middle, to[0]) + 1,
                        to[1] + 1,
                        color);
            }
            if (placed.node.children().isEmpty())
                graphics.drawString(
                        font, ClientBridge.text("ui_empty"), clip.x + 4, clip.y + 4, 0xffb9b4c9);
            graphics.disableScissor();
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if(styled!=null)return styled.wheel(mx,my,vertical);
        for (var widget : controls.values())
            if (widget instanceof RemoteDropdown dropdown && dropdown.popupScroll(mx, my, vertical))
                return true;
        for (var entry : controls.entrySet())
            if (entry.getValue() instanceof RemoteRadio radio
                    && clips.get(entry.getKey()).contains(mx, my)
                    && radio.scroll(mx, my, vertical)) return true;
        for (var placed : graphPlaces.values())
            if (placed.clip.contains(mx, my) && vertical != 0) {
                graphViews
                        .get(placed.node.key())
                        .zoom(vertical > 0 ? 1.15 : 1 / 1.15, mx - placed.x, my - placed.y);
                rebuildWidgets();
                return true;
            }
        var keys = new ArrayList<>(scrollRects.keySet());
        Collections.reverse(keys);
        for (var key : keys)
            if (scrollRects.get(key).contains(mx, my)) {
                offsets.put(
                        key,
                        Math.clamp(
                                offsets.getOrDefault(key, 0) - (int) Math.signum(vertical) * 24,
                                0,
                                limits.get(key)));
                retryRanges.add(key);
                rebuildWidgets();
                return true;
            }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if(sceneOverlay!=null){if(sceneOverlay.closeKey(event.key())){onClose();return true;}return super.keyPressed(event);}
        if(styled!=null){if(styled.closeKey(event.key())){onClose();return true;}return super.keyPressed(event);}
        int key = event.key();
        if (getFocused() instanceof RemoteRadio radio && radio.keyPressed(event)) return true;
        if (getFocused() instanceof RemoteDropdown dropdown && dropdown.keyPressed(event))
            return true;
        String focused =
                controls.entrySet().stream()
                        .filter(e -> e.getValue() == getFocused())
                        .map(Map.Entry::getKey)
                        .findFirst()
                        .orElse(null);
        String graph = graphPlaces.containsKey(focused) ? focused : graphParents.get(focused);
        if (graph != null && Set.of(263, 262, 265, 264, 61, 45, 334, 333, 268).contains(key)) {
            var view = graphViews.get(graph);
            var placed = graphPlaces.get(graph);
            if (key == 268) view.reset();
            else if (key == 61 || key == 334 || key == 45 || key == 333)
                view.zoom(
                        key == 61 || key == 334 ? 1.15 : 1 / 1.15,
                        placed.node.bounds().width() / 2,
                        placed.node.bounds().height() / 2);
            else
                view.pan(
                        key == 263 ? 16 : key == 262 ? -16 : 0,
                        key == 265 ? 16 : key == 264 ? -16 : 0);
            rebuildWidgets();
            return true;
        }
        if (!textWidget(getFocused())
                && !scrollRects.isEmpty()
                && Set.of(
                                org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN,
                                org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP,
                                org.lwjgl.glfw.GLFW.GLFW_KEY_HOME,
                                org.lwjgl.glfw.GLFW.GLFW_KEY_END)
                        .contains(key)) {
            String target = scrollRects.keySet().iterator().next();
            var rect = scrollRects.get(target);
            int distance = Math.max(1, rect.bottom - rect.y - 4),
                    next =
                            key == org.lwjgl.glfw.GLFW.GLFW_KEY_HOME
                                    ? 0
                                    : key == org.lwjgl.glfw.GLFW.GLFW_KEY_END
                                            ? limits.get(target)
                                            : offsets.getOrDefault(target, 0)
                                                    + (key == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN
                                                            ? distance
                                                            : -distance);
            offsets.put(target, Math.clamp(next, 0, limits.get(target)));
            retryRanges.add(target);
            rebuildWidgets();
            return true;
        }
        return super.keyPressed(event);
    }

    private void requestRanges() {
        var index = nodes;
        for (var entry : scrollRects.entrySet()) {
            var node = index.get(entry.getKey());
            var rect = entry.getValue();
            if (node == null
                    || rect.empty()
                    || !node.enabled()
                    || !(node.control() instanceof UiDocument.VirtualPage page)) continue;
            var view =
                    UiListWindow.visible(
                            page,
                            Math.max(1, (int) node.bounds().height()),
                            offsets.getOrDefault(node.key(), 0));
            String value =
                    new Uis.PageRequest(
                                    page.generation(),
                                    view.loaded() ? page.start() : view.requestedStart())
                            .value();
            String previous = requestedRanges.get(node.key());
            if (!pending.containsKey(node.key())
                    && (!view.loaded()
                                    && (retryRanges.contains(node.key()) || !value.equals(previous))
                            || view.loaded() && previous != null && !value.equals(previous))) {
                requestedRanges.put(node.key(), value);
                requestedAt.put(node.key(), System.nanoTime() / 1_000_000);
                retryRanges.remove(node.key());
                action(node, value);
            }
        }
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean twice) {
        if(sceneOverlay!=null){if(super.mouseClicked(event,twice))return true;return sceneOverlay.click(event.x(),event.y(),event.button());}
        if(styled!=null){if(super.mouseClicked(event,twice))return true;return styled.click(event.x(),event.y(),event.button());}
        for (var widget : List.copyOf(controls.values()))
            if (widget instanceof RemoteDropdown dropdown && dropdown.open()) {
                if (dropdown.popupClick(event.x(), event.y(), event.button())) {
                    setFocused(dropdown);
                    return true;
                }
                if (!dropdown.isMouseOver(event.x(), event.y())) dropdown.closePopup();
            }
        var previewPlaces = new ArrayList<>(labels);
        Collections.reverse(previewPlaces);
        for (var placed : previewPlaces) {
            if (placed.node.kind() == UiDocument.Kind.PREVIEW_EDITOR && enabled.contains(placed.node.key())
                    && !pending.containsKey(placed.node.key()) && placed.clip.contains(event.x(), event.y())) {
                var editor = previewEditors.get(placed.node.key());
                if (editor != null && editor.click(event.x(), event.y(), event.button())) {
                    draggingPreview = placed.node.key(); setFocused(null); return true;
                }
            }
        }
        if (event.button() == 2)
            for (var placed : graphPlaces.values())
                if (placed.clip.contains(event.x(), event.y())) {
                    panningGraph = placed.node.key();
                    panGesture = new UiGraphPan(graphViews.get(panningGraph), event.x(), event.y());
                    setFocused(controls.get(panningGraph));
                    return true;
                }
        var keys = new ArrayList<>(controls.keySet());
        Collections.reverse(keys);
        for (var key : keys) {
            var widget = controls.get(key);
            if (clips.get(key).contains(event.x(), event.y())
                    && widget.isMouseOver(event.x(), event.y())) {
                if (widget.mouseClicked(event, twice)) {
                    setFocused(widget);
                    setDragging(event.button() == 0);
                }
                return true;
            }
        }
        if (event.button() == 0) setFocused(null);
        return false;
    }

    @Override
    public void mouseMoved(double x, double y) {
        if (panningGraph != null && panGesture != null && panGesture.move(x, y)) rebuildWidgets();
        for (var widget : controls.values())
            if (widget instanceof RemoteDropdown dropdown) dropdown.pointerMoved(x, y);
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseDragged(
            net.minecraft.client.input.MouseButtonEvent event, double dx, double dy) {
        if(styled!=null){if(super.mouseDragged(event,dx,dy))return true;return styled.drag(event.x(),event.y(),event.button(),dx,dy);}
        if (draggingPreview != null) {
            var editor = previewEditors.get(draggingPreview);
            return editor != null && editor.move(event.x(), event.y(), event.button(), dx, dy);
        }
        if (panningGraph != null) return true;
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        if(sceneOverlay!=null){super.mouseReleased(event);return sceneOverlay.release(event.button());}
        if(styled!=null){if(minecraft.screen!=this||!minecraft.isWindowActive()||minecraft.getOverlay()!=null){styled.cancel();return true;}super.mouseReleased(event);return styled.release(event.x(),event.y(),event.button());}
        if (draggingPreview != null) {
            String key = draggingPreview; var editor = previewEditors.get(key);
            if (minecraft.screen != this || !minecraft.isWindowActive() || minecraft.getOverlay() != null
                    || !ClientBridge.active() || !ClientBridge.uiEnabled()) { cancelPreviewGestures(); return true; }
            if (editor != null) {
                var commit = editor.release(event.x(), event.y(), event.button());
                if (!editor.dragging()) draggingPreview = null;
                var node = nodes.get(key);
                if (node != null) commit.ifPresent(value -> action(node, value));
            }
            return true;
        }
        if (event.button() == 2 && panningGraph != null) {
            boolean changed = panGesture != null && panGesture.move(event.x(), event.y());
            panningGraph = null;
            panGesture = null;
            if (changed) rebuildWidgets();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public void tick() {
        if(sceneOverlay!=null){sceneOverlay.tick(minecraft.screen==this&&minecraft.isWindowActive()&&minecraft.getOverlay()==null&&ClientBridge.active()&&ClientBridge.uiEnabled());return;}
        if(styled!=null&&(minecraft.screen!=this||!minecraft.isWindowActive()||minecraft.getOverlay()!=null||!ClientBridge.active()||!ClientBridge.uiEnabled()))styled.cancel();
        if (minecraft.screen != this || !minecraft.isWindowActive() || minecraft.getOverlay() != null
                || !ClientBridge.active() || !ClientBridge.uiEnabled()) cancelPreviewGestures();
        requestRanges();
        long now = System.nanoTime() / 1_000_000;
        for (var p : pending.values()) {
            if (now - p.sent > 1500 && p.retries < 2) {
                p.retries++;
                p.sent = now;
                ClientBridge.uiSend(p.request);
            }
            if (now - p.started > 6000) feedback = ClientBridge.text("ui_timeout").getString();
        }
        for (var key : List.copyOf(dirty.keySet()))
            if (now - dirty.get(key) >= 150 && !pending.containsKey(key)) {
                dirty.remove(key);
                var node = nodes.get(key);
                if (node != null) {
                    String value = drafts.getOrDefault(key, "");
                    if (node.kind() == UiDocument.Kind.NUMBER_FIELD
                            && !UiSupport.actionValue(node, value))
                        feedback = ClientBridge.text("ui_number_invalid").getString();
                    else {
                        if (feedback.equals(ClientBridge.text("ui_number_invalid").getString()))
                            feedback = "";
                        action(node, value);
                    }
                }
            }
    }

    private String windowTitle() {
        String value = snapshot.document().root().text();
        return value.isBlank() ? "ExpertBridge" : value;
    }

    @Override
    public Component getTitle() {
        return snapshot == null ? super.getTitle() : Component.literal(windowTitle());
    }

    /** Scene controls overlay the live world, as the source's empty background pass did.
     * Screen calls this before render(), so render's early return cannot suppress menu blur.
     * Keep deferred accessibility subtitles, and leave every ordinary Bridge screen native. */
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float dt) {
        if (sceneOverlay != null) {
            minecraft.gui.renderDeferredSubtitles();
            return;
        }
        super.renderBackground(g, mx, my, dt);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float dt) {
        if(sceneOverlay!=null){sceneOverlay.render(g,width,height,mx,my,dt);return;}
        if(styled!=null){syncStyledWidgets();styled.render(g,width,height,mx,my,localNow());syncStyledWidgets();return;}
        var style = presentation();
        var theme = style.theme();
        long now = localNow();
        if (illustrated()) {
            ArcaneSurface.backdrop(
                    g,
                    width,
                    height,
                    surfaceX,
                    surfaceY,
                    surfaceWidth,
                    surfaceHeight,
                    theme.arcane(),
                    now - opened,
                    style.reducedMotion());
            g.drawCenteredString(
                    font,
                    font.plainSubstrByWidth(windowTitle(), Math.max(1, surfaceWidth - 48)),
                    surfaceX + surfaceWidth / 2,
                    surfaceY + 9,
                    theme.text());
        } else {
            g.fill(0, 0, width, height, theme.background());
            g.fill(0, 0, width, 2, theme.interactive());
            g.drawString(font, windowTitle(), 10, 10, theme.arcane());
        }
        if (!feedback.isEmpty())
            g.drawString(
                    font,
                    font.plainSubstrByWidth(feedback, width - 90),
                    8,
                    height - 20,
                    0xffff95c8);
        renderGraphs(g);
        for (var p : labels) {
            g.enableScissor(p.clip.x, p.clip.y, p.clip.right, p.clip.bottom);
            var position = transitions.sample(p.node.key(), now);
            g.pose().pushMatrix();
            if (position != null && p.node.kind() != UiDocument.Kind.PREVIEW_EDITOR)
                g.pose().translate((float) (position.x() - p.x), (float) (position.y() - p.y));
            if (p.node.kind() == UiDocument.Kind.PREVIEW_EDITOR) {
                var editor = previewEditors.computeIfAbsent(p.node.key(), key ->
                        new RemotePreviewEditor(session(), key, (UiPreviewEditor) p.node.control()));
                editor.update((UiPreviewEditor) p.node.control());
                editor.render(g, p.x, p.y, p.width, p.height, now,
                        enabled.contains(p.node.key()) && !pending.containsKey(p.node.key()));
            } else if (p.node.kind() == UiDocument.Kind.PLAYER_PORTRAIT) {
                portraits.render(
                        g, (UiPlayerPortrait) p.node.control(), p.x, p.y, p.width, p.height, style);
            } else if (p.node.kind() == UiDocument.Kind.ENTITY_PREVIEW
                    || p.node.kind() == UiDocument.Kind.ACTOR_SCENE) {
                renderEntityScene(g, p, mx, my, now, style);
            } else if (p.node.kind() == UiDocument.Kind.MESH) {
                RemoteMesh.render(
                        g,
                        (UiMesh.Scene) p.node.control(),
                        p.x,
                        p.y,
                        p.width,
                        p.height,
                        now,
                        style.reducedMotion(),
                        p.clip.x,
                        p.clip.y,
                        p.clip.right - p.clip.x,
                        p.clip.bottom - p.clip.y);
            } else if (p.node.kind() == UiDocument.Kind.CANVAS) {
                if (!canvasLayers.contains(p.node.key()))
                    g.fill(p.x, p.y, p.x + p.width, p.y + p.height, theme.panel());
                RemoteCanvas.render(
                        g,
                        (UiCanvas.Scene) p.node.control(),
                        p.x,
                        p.y,
                        p.width,
                        p.height,
                        now - canvasStarted.getOrDefault(p.node.key(), now),
                        style.reducedMotion());
                if (!p.node.text().isBlank())
                    g.drawString(
                            font,
                            font.plainSubstrByWidth(p.node.text(), p.width - 8),
                            p.x + 4,
                            p.y + 2,
                            theme.muted());
            } else if (p.node.kind() == UiDocument.Kind.METRIC) {
                var metric = (UiMetric) p.node.control();
                g.drawWordWrap(
                        font,
                        Component.literal(metric.label(p.node.text())),
                        p.x,
                        p.y,
                        p.width,
                        theme.text());
                if (numberTransitions.moving(p.node.key(), now)
                        && !style.reducedMotion()
                        && (position == null ? p.y : position.y()) >= p.clip.y
                        && (position == null ? p.y : position.y())
                                        + metricLabelHeights.getOrDefault(
                                                p.node.key(), font.lineHeight)
                                <= p.clip.bottom)
                    g.drawWordWrap(
                            font,
                            Component.literal(
                                    metric.transition(numberTransitions.sample(p.node.key(), now))),
                            p.x,
                            p.y + metricLabelHeights.getOrDefault(p.node.key(), font.lineHeight),
                            p.width,
                            theme.arcane());
            } else if (p.node.kind() == UiDocument.Kind.PROGRESS) {
                g.fill(p.x, p.y, p.x + p.width, p.y + p.height, theme.elevated());
                g.fill(
                        p.x,
                        p.y,
                        p.x + (int) (p.width * Double.parseDouble(p.node.text())),
                        p.y + p.height,
                        theme.interactive());
            } else if (p.node.kind() == UiDocument.Kind.ICON) {
                var stack = icons.get(p.node.key());
                g.renderItem(stack, p.x, p.y);
                g.renderItemDecorations(font, stack, p.x, p.y);
                if (p.clip.contains(mx, my)
                        && mx >= p.x
                        && mx < p.x + 16
                        && my >= p.y
                        && my < p.y + 16) g.setTooltipForNextFrame(font, stack, mx, my);
            } else
                g.drawWordWrap(
                        font,
                        Component.literal(p.node.text()),
                        p.x,
                        p.y,
                        p.width,
                        now - flashes.getOrDefault(p.node.key(), -10000L)
                                        < (style.reducedMotion() ? 60 : 160)
                                ? theme.interactive()
                                : theme.text());
            g.pose().popMatrix();
            g.disableScissor();
        }
        for (var entry : controls.entrySet()) {
            var node = nodes.get(entry.getKey());
            var widget = entry.getValue();
            var position = transitions.sample(entry.getKey(), now);
            if (position != null) {
                widget.setX((int) Math.round(position.x()));
                widget.setY((int) Math.round(position.y()));
            }
            if (widget instanceof BridgeButton button)
                button.presentation(
                        style,
                        node != null
                                && (node.control() instanceof UiDocument.ButtonState state
                                                && state.selected()
                                        || node.control() instanceof UiEffects.Button visual
                                                && visual.selected()
                                        || node.control() instanceof UiDocument.Toggle toggle
                                                && toggle.checked()),
                        pending.containsKey(entry.getKey()));
            var clip = clips.get(entry.getKey());
            g.enableScissor(clip.x, clip.y, clip.right, clip.bottom);
            entry.getValue()
                    .render(
                            g,
                            clip.contains(mx, my) ? mx : -10000,
                            clip.contains(mx, my) ? my : -10000,
                            dt);
            g.disableScissor();
        }
        for (var entry : scrollRects.entrySet()) {
            var r = entry.getValue();
            var node = nodes.get(entry.getKey());
            if (node.control() instanceof UiDocument.VirtualPage page && !r.empty()) {
                var view =
                        UiListWindow.visible(
                                page,
                                Math.max(1, (int) node.bounds().height()),
                                offsets.getOrDefault(node.key(), 0));
                if (page.total() == 0
                        || view.first() >= page.start() + page.count()
                        || view.last() < page.start()) {
                    g.enableScissor(r.x, r.y, r.right, r.bottom);
                    boolean failed =
                            page.failed()
                                    || requestedAt.containsKey(node.key())
                                            && System.nanoTime() / 1_000_000
                                                            - requestedAt.get(node.key())
                                                    > 6000;
                    g.drawCenteredString(
                            font,
                            ClientBridge.text(
                                    page.total() == 0
                                            ? "ui_empty"
                                            : failed ? "ui_page_error" : "ui_loading"),
                            (r.x + r.right) / 2,
                            r.y + 4,
                            failed ? 0xffff8585 : 0xffb9b4c9);
                    g.disableScissor();
                }
            }
            int limit = limits.get(entry.getKey());
            if (limit > 0 && !r.empty()) {
                int size = r.bottom - r.y,
                        thumb = Math.min(size, Math.max(8, size * size / (size + limit))),
                        y =
                                r.y
                                        + (int)
                                                ((long) offsets.get(entry.getKey())
                                                        * (size - thumb)
                                                        / limit);
                g.fill(r.right - 2, r.y, r.right, r.bottom, 0xff252333);
                g.fill(r.right - 2, y, r.right, y + thumb, 0xffd1b8ff);
            }
        }
        RemoteActionVisuals.render(
                g,
                font,
                actionVisuals.frames(anchors(), now, style.reducedMotion()),
                style,
                width,
                height);
        for (var widget : controls.values())
            if (widget instanceof RemoteDropdown dropdown) dropdown.renderPopup(g, mx, my);
    }

    private void renderEntityScene(
            GuiGraphics g, Placed p, int mx, int my, long now, UiPresentation style) {
        var authored = p.node.control() instanceof UiActorScene a ? a : null;
        var aimed = p.node.control() instanceof UiEntityAim a ? a : null;
        var scene =
                authored != null
                        ? authored.actor()
                        : aimed != null ? aimed.actor() : (UiEntityPreview) p.node.control();
        double tx = p.x + p.width * .5, ty = p.y + p.height * .38;
        String focused = null;
        for (var key : scene.lookTargets()) {
            var widget = controls.get(key);
            var clip = clips.get(key);
            if (widget != null && widget.active && clip != null && !clip.empty()) {
                if (widget == getFocused() || widget.isFocused()) focused = key;
                if (clip.contains(mx, my)
                        && mx >= widget.getX()
                        && mx < widget.getX() + widget.getWidth()
                        && my >= widget.getY()
                        && my < widget.getY() + widget.getHeight()) {
                    focused = key;
                    break;
                }
            }
        }
        if (focused != null) {
            var widget = controls.get(focused);
            tx = widget.getX() + widget.getWidth() * .5;
            ty = widget.getY() + widget.getHeight() * .5;
        } else
            for (var label : labels)
                if (scene.lookTargets().contains(label.node.key())
                        && label.clip.contains(mx, my)
                        && mx >= label.x
                        && mx < label.x + label.width
                        && my >= label.y
                        && my < label.y + label.height) {
                    tx = label.x + label.width * .5;
                    ty = label.y + label.height * .5;
                    break;
                }
        boolean visibleAim = false;
        if (aimed != null) {
            tx = p.x + p.width * .5;
            ty = p.y + p.height * .38;
            var point = anchors().get(aimed.target());
            if (point != null) {
                tx = point.x();
                ty = point.y();
                visibleAim = true;
            }
        }
        var renderer = entityScenes.computeIfAbsent(p.node.key(), key -> new RemoteEntityPreview());
        renderer.authoredModel(authored != null);
        renderer.handsForward(
                authored != null && authored.pose() == UiActorScene.Pose.HANDS_FORWARD);
        renderer.render(
                g,
                scene,
                p.x,
                p.y,
                p.width,
                p.height,
                (p.x + p.width * .5 - tx) / Math.max(80, p.width),
                (ty - p.y - p.height * .38) / Math.max(80, p.height),
                now,
                style,
                aimed,
                visibleAim,
                session(),
                p.node.key());
        if (authored != null) {
            int s =
                    Math.max(
                            32,
                            (int)
                                    (Math.min(p.width * 1.5, p.height * .8)
                                            * .43
                                            * renderer.modelGestureScale()));
            int cx = p.x + p.width / 2,
                    cy =
                            (int)
                                    (p.y
                                            + p.height * .87
                                            - Math.min(p.width * 1.5, p.height * .8) * .64);
            RemoteMesh.render(
                    g,
                    authored.model(),
                    cx - s / 2,
                    cy - s / 2,
                    s,
                    s,
                    now,
                    style.reducedMotion(),
                    p.clip.x,
                    p.clip.y,
                    p.clip.right - p.clip.x,
                    p.clip.bottom - p.clip.y);
        }
    }

    public Map<String, Object> entityPreviewDiagnostics() {
        var result = new LinkedHashMap<String, Object>();
        entityScenes.forEach(
                (key, value) -> {
                    var data = new LinkedHashMap<String, Object>(value.diagnostics());
                    var node = nodes.get(key);
                    if (node != null && node.control() instanceof UiActorScene scene) {
                        data.put(
                                "model_parts",
                                scene.model().parts().stream().map(UiMesh.Part::key).toList());
                        data.put(
                                "model_triangles",
                                scene.model().parts().stream()
                                        .mapToInt(p -> p.faces().size())
                                        .sum());
                    }
                    result.put(key, data);
                });
        result.put("profiles", portraits.diagnostics());
        return result;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if(sceneOverlay!=null)sceneOverlay.removed(false);
        ClientBridge.uiClose(session());
        remoteClose = true;
        super.onClose();
    }

    public void closeRemote() {
        remoteClose = true;
        if (minecraft.screen == this) minecraft.setScreen(null);
    }

    @Override
    public void removed() {
        if(sceneOverlay!=null)sceneOverlay.removed(remoteClose);
        if(styled!=null)styled.clear();
        previewEditors.values().forEach(RemotePreviewEditor::clear);
        previewEditors.clear(); draggingPreview = null;
        var focus = focusState();
        UiNavigationMemory.Focus saved = null;
        if (focus != null && nodes.containsKey(focus.key()))
            saved =
                    new UiNavigationMemory.Focus(
                            focus.key(),
                            drafts.getOrDefault(focus.key(), nodes.get(focus.key()).text()),
                            focus.cursor(),
                            focus.highlight(),
                            focus.display(),
                            focus.scroll());
        navigationMemory.remember(
                snapshot.document().template().value(), offsets, saved, localNow());
        portraits.clear();
        ClientAnimations.closePreview(session());
        entityScenes.values().forEach(RemoteEntityPreview::clear);
        entityScenes.clear();
        transitions.clear();
        actionVisuals.clear();
        numberTransitions.clear();
        layoutAnchors.clear();
        metricLabelHeights.clear();
        canvasScenes.clear();
        canvasStarted.clear();
        flashes.clear();
        if (!remoteClose) ClientBridge.uiClose(session());
    }
}
