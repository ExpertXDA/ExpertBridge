package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.client.RemoteUiFocus.FocusState;
import dev.expertbridge.core.*;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.*;

/** Client presentation; local scroll, focus and drafts do not assign server values. */
public final class RemoteUiScreen extends Screen {
    private final RemoteUiAppearance appearance = new RemoteUiAppearance();
    private static final UiNavigationMemory navigationMemory = new UiNavigationMemory();
    private static final String COMPACT_SCROLL = "$compact";
    private static final int COMPACT_MIN_TOP = 32;
    private static final int COMPACT_BOTTOM_MARGIN = 9;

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
    private boolean inkControls;
    private long pageTurnAt;
    private int pageDirection;
    private final long opened = localNow();
    private int surfaceX, surfaceY, surfaceWidth, surfaceHeight;

    private boolean illustrated() {
        return UiResponsiveLayout.illustrated(snapshot.document().root());
    }

    private UiWire.Snapshot snapshot;
    private Map<String, UiDocument.Node> nodes;
    private Set<String> enabled;
    private long sequence;
    private long videoGestureUntil;
    private VideoVoice videoVoice;

    private boolean openingVideoPicker;

    private record VideoVoice(String key, UiLiveVideo view) { }

    boolean allowsVoiceForLiveVideo(MultimediaClientLink link) {
        if (closing() || link == null || videoVoice == null || textWidget(getFocused()) || sceneOverlay != null || styled != null)
            return false;
        UUID channel = videoVoice.view().channel();
        return link.canReceive(channel, link.grantGeneration(channel)) && labels.stream().anyMatch(placed ->
                placed.node().key().equals(videoVoice.key()) && enabled.contains(videoVoice.key())
                        && videoVoice.view().equals(placed.node().control()));
    }

    boolean allowsVoiceForCall(UUID channel) {
        if (closing() || channel == null || textWidget(getFocused()) || ClientImageViewer.active(this)) return false;
        return nodes.values().stream().anyMatch(node -> enabled.contains(node.key())
                && node.control() instanceof UiVoiceParticipant participant && channel.equals(participant.channel()));
    }

    private void updateVideoGesture(UiDocument document, Map<String, UiDocument.Node> nextNodes) {
        if (videoVoice != null) {
            var next = nextNodes.get(videoVoice.key());
            if (next != null && document.enabled(next.key()) && videoVoice.view().equals(next.control())) return;
            videoVoice = null;
        }
        if (videoGestureUntil == 0 || localNow() > videoGestureUntil) return;
        for (var node : nextNodes.values()) {
            if (!(node.control() instanceof UiLiveVideo view) || !document.enabled(node.key())) continue;
            var old = nodes.get(node.key());
            if (old != null && enabled.contains(old.key()) && view.equals(old.control())) continue;
            videoVoice = new VideoVoice(node.key(), view);
            videoGestureUntil = 0;
            return;
        }
    }
    private boolean remoteClose;
    private long closingStarted;
    private int closingMillis;
    private double closingFrom;
    private long backRequest = -1;
    private Screen returnScreen;
    private LinkedHashMap<ActionId, BackView> backViews = new LinkedHashMap<>();

    private record LocalText(String scope, String text) {}
    private record BackView(Map<String, Integer> offsets, Map<String, RemoteMeasuredList.State> measured,
                            Map<String, LocalText> drafts, FocusState focus) {}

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
    private final Map<String, List<net.minecraft.world.item.ItemStack>> itemGrids = new HashMap<>();
    private final Map<String, UiCanvas.Scene> canvasScenes = new HashMap<>();
    private final Map<String, Long> canvasStarted = new HashMap<>(),
            flashes = new LinkedHashMap<>();
    private final Map<String, RemoteEntityPreview> entityScenes = new HashMap<>();
    private final Map<String, RemotePreviewEditor> previewEditors = new HashMap<>();
    private final RemoteBlockScene blockScene = new RemoteBlockScene();
    private Placed blockScenePlace;
    private boolean draggingBlockScene;
    private String draggingPreview;
    private void cancelPreviewGestures() {
        previewEditors.values().forEach(RemotePreviewEditor::cancel);
        maps.values().forEach(RemoteMap::cancelPointer);
        draggingPreview = null;
        blockScene.cancel();
        draggingBlockScene = false;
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
    private float windowScale = 1;

    private boolean flatWindow() {
        return compactWindow() || UiResponsiveLayout.viewport(snapshot.document().root())
                || snapshot.document().root().tooltip().equals("bridge.window/flat/1");
    }

    private boolean compactWindow() {
        return snapshot.document().root().tooltip().equals(UiDocument.COMPACT_WINDOW);
    }

    private UiPresentation presentation() {
        var style = snapshot.document().root().control() instanceof UiPresentation p
                ? p
                : UiPresentation.DEFAULTS;
        if (!style.reducedMotion() && ClientUiPreferences.enabled(ClientUiPreferences.Option.REDUCE_MOTION))
            return new UiPresentation(style.theme(), true, style.sounds(), style.volume(), style.transitionMillis(),
                    style.glass(), style.windowTransition(), style.appearance(), style.scalePercent());
        return style;
    }

    Font uiFont() { return appearance.body == null ? font : appearance.body; }
    UiPresentation windowPresentation() { return presentation(); }

    private EditBox editBox(int x, int y, int width, int height, String name) {
        var style = presentation();
        return style.appearance() == null ? new EditBox(uiFont(), x, y, width, height, Component.literal(name))
                : new RemoteEditBox(uiFont(), x, y, width, height, name, style.theme());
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
        var grids = new HashMap<String, List<net.minecraft.world.item.ItemStack>>();
        for (var node : value.document().index().values()) {
            if (node.kind() == UiDocument.Kind.ICON)
                decoded.put(node.key(), UiItemCodec.decode(node.text()));
            else if (node.control() instanceof UiItemGrid grid) {
                var previous = nodes.get(node.key());
                var stacks = previous != null && previous.control().equals(grid) ? itemGrids.get(node.key()) : null;
                grids.put(node.key(), stacks == null ? grid.slots().stream().map(UiItemCodec::decode).toList() : stacks);
            }
        }
        icons.clear();
        icons.putAll(decoded);
        itemGrids.clear();
        itemGrids.putAll(grids);
    }

    private final Map<String, Pending> pending = new HashMap<>();
    private String feedback = "";
    private boolean applying;
    private String composingDraft;
    private long draftTypedAt, draftHeartbeatAt;

    public void result(Wire.UiResult result) {
        if (result.sequence() == backRequest) {
            backRequest = -1;
            if (result.outcome() != Uis.Outcome.DISPATCHED) feedback = ClientBridge.text("ui_action_error").getString();
            return;
        }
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
                if (node != null && node.control() instanceof UiDraft) {
                    var reply = result.draftReply();
                    if (reply == null) feedback = ClientBridge.text("ui_action_error").getString();
                    else if (!reply.accepted()) feedback = reply.reason();
                    else {
                        feedback = "";
                        String sent = entry.getValue().request.value().substring(2);
                        if (sent.equals(drafts.getOrDefault(node.key(), ""))) {
                            drafts.put(node.key(), "");
                            if (control instanceof MultiLineEditBox editor) {
                                applying = true;
                                try { editor.setValue(""); }
                                finally { applying = false; }
                            }
                        }
                    }
                    return;
                }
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
    private final Map<String, RemoteMeasuredList.State> measuredStates = new HashMap<>();
    private final Map<String, RemoteMap> maps = new HashMap<>();
    private final Map<String, RemoteMediaView.Resource> mediaResources = new HashMap<>();
    private final Map<String, RemoteAttachmentInput.State> attachmentStates = new HashMap<>();
    private final RemoteGlassRefraction glassRefraction = new RemoteGlassRefraction();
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

    record Rect(int x, int y, int right, int bottom) {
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

    ActionId template() { return snapshot.document().template(); }
    void returnTo(Screen parent) { returnScreen = parent; }

    RemoteUiScreen routed(UiWire.Snapshot destination) {
        var local = new HashMap<String, LocalText>();
        for (var entry : drafts.entrySet()) {
            var node = nodes.get(entry.getKey());
            if (node != null && node.control() instanceof UiDraft draft)
                local.put(entry.getKey(), new LocalText(draft.scope(), entry.getValue()));
        }
        backViews.put(template(), new BackView(Map.copyOf(offsets), Map.copyOf(measuredStates), Map.copyOf(local), focusState()));
        while (backViews.size() > 5) backViews.pollFirstEntry();
        remoteClose = true;
        var next = new RemoteUiScreen(destination, sequence);
        next.returnScreen = returnScreen;
        next.backViews = backViews;
        var view = backViews.remove(next.template());
        if (view == null) return next;
        next.offsets.putAll(view.offsets());
        next.measuredStates.putAll(view.measured());
        view.drafts().forEach((key, prior) -> {
            var node = next.nodes.get(key);
            if (node != null && node.control() instanceof UiDraft draft && draft.scope().equals(prior.scope()))
                next.drafts.put(key, prior.text());
        });
        if (view.focus() != null && next.nodes.containsKey(view.focus().key())) next.reopenedFocus = view.focus();
        return next;
    }

    public void update(UiWire.Snapshot value) {
        if (!value.session().equals(session()) || value.revision() <= revision()) return;
        var nextNodes = value.document().index();
        var oldPage = nodes.get("article.page");
        var nextPage = nextNodes.get("article.page");
        if (inkControls && oldPage != null && nextPage != null && !oldPage.text().equals(nextPage.text())) {
            pageDirection = nextPage.text().compareTo(oldPage.text()) > 0 ? 1 : -1;
            pageTurnAt = localNow();
        }
        maps.entrySet().removeIf(entry -> {
            var node = nextNodes.get(entry.getKey());
            return node == null || !(node.control() instanceof UiMap.Scene)
                    || value.document().root().control() instanceof UiStyledWindow;
        });
        maps.values().forEach(RemoteMap::cancelPointer);
        updateVideoGesture(value.document(), nextNodes);
        mediaResources.entrySet().removeIf(entry -> {
            var node = nextNodes.get(entry.getKey());
            if (node != null && node.control() instanceof MediaView && value.document().enabled(node.key())) return false;
            entry.getValue().clear();
            return true;
        });
        attachmentStates.entrySet().removeIf(entry -> {
            var node = nextNodes.get(entry.getKey());
            if (node != null && node.control() instanceof AttachmentInput && value.document().enabled(node.key())) return false;
            entry.getValue().clear();
            return true;
        });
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
        if (composingDraft != null && (!sameDraftScope(before.get(composingDraft), after.get(composingDraft))
                || !value.document().enabled(composingDraft))) composingDraft = null;
        boolean same =
                before.keySet().equals(after.keySet())
                        && before.entrySet().stream()
                                .allMatch(
                                        e -> {
                                            var n = after.get(e.getKey());
                                            return e.getValue().kind() == n.kind()
                                                    && e.getValue().bounds().equals(n.bounds())
                                                    && (!(n.control() instanceof UiVoiceParticipant)
                                                            || e.getValue().control().equals(n.control())
                                                                    && e.getValue().text().equals(n.text()))
                                                    && (!(n.control() instanceof UiDraft)
                                                            || e.getValue().control().equals(n.control()))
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
            if (old.kind() != next.kind() || !Objects.equals(old.action(), next.action())
                    || old.control() instanceof UiDraft && !sameDraftScope(old, next)) {
                pending.remove(entry.getKey());
                drafts.remove(entry.getKey());
                dirty.remove(entry.getKey());
                graphViews.remove(entry.getKey());
                dropdownStates.remove(entry.getKey());
                radioStates.remove(entry.getKey());
                var previousList = measuredStates.remove(entry.getKey());
                if (previousList != null) previousList.clearMedia();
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
        measuredStates.entrySet().removeIf(entry -> {
            if (after.containsKey(entry.getKey())) return false;
            entry.getValue().clearMedia();
            return true;
        });
        dirty.keySet().retainAll(after.keySet());
        offsets.keySet().removeIf(key -> !key.equals(COMPACT_SCROLL) && !after.containsKey(key));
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
            if (widget instanceof RemoteMap map && node.control() instanceof UiMap.Scene scene)
                map.update(scene, node.text(), node.action() != null, localNow());
            widget.active =
                    enabled.contains(node.key())
                            && (textWidget(widget) || !pending.containsKey(e.getKey()))
                            && !pending.containsKey(graphParents.get(e.getKey()));
            widget.setTooltip(controlTooltip(node));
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
            } else if (widget instanceof RemoteMeasuredList list) {
                list.update((MeasuredList) node.control(), node.tooltip());
            } else if (widget instanceof RemoteMediaView media) {
                media.update((MediaView) node.control());
            } else if (widget instanceof RemoteAttachmentInput attachment) {
                attachment.update((AttachmentInput) node.control());
            } else if (widget instanceof MultiLineEditBox field) {
                if (!(node.control() instanceof UiDraft) && !field.isFocused()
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
                var previous = before.get(e.getKey());
                if (!widget.active || previous != null && !Objects.equals(previous.action(), node.action()))
                    slider.cancelPointer();
                if (!pending.containsKey(node.key()))
                    slider.serverValue(MediaView.VOICE_VOLUME.equals(node.tooltip()) ? VoiceNoteVolume.range()
                            : (UiDocument.Numeric) node.control());
            } else if (widget instanceof VoiceParticipantSlider slider) {
                slider.ready(enabled.contains(node.key()));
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
        if (node.control() instanceof UiDraft) return "";
        return node.control() instanceof UiDocument.Numeric number
                ? RemoteSlider.format(number.value())
                : node.control() instanceof UiDocument.Toggle toggle
                        ? Boolean.toString(toggle.checked())
                        : node.text();
    }

    private static boolean sameDraftScope(UiDocument.Node previous, UiDocument.Node current) {
        return previous != null && current != null && previous.control() instanceof UiDraft a
                && current.control() instanceof UiDraft b && a.scope().equals(b.scope());
    }

    private void updateDraft(UiDocument.Node node, String text) {
        drafts.put(node.key(), text);
        if (text.isBlank()) {
            if (node.key().equals(composingDraft)) stopDraftActivity();
            return;
        }
        draftTypedAt = localNow();
        if (!node.key().equals(composingDraft)) {
            stopDraftActivity();
            composingDraft = node.key();
            sendDraftActivity("START");
        }
    }

    private void sendDraftActivity(String activity) {
        if (composingDraft != null && ClientBridge.active() && ClientBridge.uiEnabled()) {
            ClientBridge.uiSend(new Wire.UiAction(snapshot.epoch(), session(), revision(), sequence++, composingDraft, activity));
            draftHeartbeatAt = localNow();
        }
    }

    private void stopDraftActivity() {
        sendDraftActivity("STOP");
        composingDraft = null;
    }

    private Component label(UiDocument.Node node) {
        return Component.literal(
                node.control() instanceof UiDocument.Toggle
                        ? (Boolean.parseBoolean(drafts.getOrDefault(node.key(), initial(node)))
                                        ? "[\u2713] "
                                        : "[ ] ")
                                + node.text()
                        : node.text());
    }

    private static Tooltip controlTooltip(UiDocument.Node node) {
        String hint = node.tooltip();
        if (hint.isBlank() || hint.startsWith("bridge.draft.insert/1:")
                || hint.startsWith(RemoteMeasuredList.BUBBLE_PREFIX)) return null;
        if (MediaView.PREVIEW_BUTTON.equals(hint)) return Tooltip.create(Component.literal(node.text()));
        return Tooltip.create(Component.literal(ComposerIcon.from(hint) == null ? hint : node.text()));
    }

    private void submitEditor(UiDocument.Node editor) {
        if (!(editor.control() instanceof UiDraft draft) || !enabled.contains(editor.key())
                || pending.containsKey(editor.key())) return;
        String text = drafts.getOrDefault(editor.key(), "");
        if (draft.accepts(text)) {
            stopDraftActivity();
            action(editor, "S:" + text);
        } else feedback = ClientBridge.text("ui_draft_invalid").getString();
    }

    private boolean insertDraftText(UiDocument.Node button) {
        String prefix = "bridge.draft.insert/1:";
        if (!button.tooltip().startsWith(prefix)) return false;
        String key = button.tooltip().substring(prefix.length());
        var node = nodes.get(key);
        if (node == null || !enabled.contains(key) || !enabled.contains(button.key()) || pending.containsKey(key)
                || !(node.control() instanceof UiDraft draft) || !(controls.get(key) instanceof MultiLineEditBox field)) return true;
        String insert = button.text();
        if (insert.isEmpty() || insert.codePointCount(0, insert.length()) > 8 || insert.codePoints().anyMatch(Character::isISOControl))
            return true;
        String value = field.getValue() + insert;
        if (draft.accepts(value)) {
            field.setValue(value);
            setFocused(field);
        }
        return true;
    }

    private boolean action(UiDocument.Node node, String value) {
        if (closing()) return false;
        if (node.action() == null
                || !enabled.contains(node.key())
                || pending.containsKey(node.key())
                || !UiSupport.actionValue(node, value)) return false;
        if (node.kind() == UiDocument.Kind.BUTTON && "bridge.voice-devices/1".equals(node.tooltip())) {
            openingVideoPicker = true;
            try { minecraft.setScreen(new BridgeVoiceDeviceScreen(this)); }
            finally { openingVideoPicker = false; }
            return true;
        }
        if (node.kind() == UiDocument.Kind.BUTTON && "bridge.voice-levels/1".equals(node.tooltip())) {
            openingVideoPicker = true;
            try { minecraft.setScreen(new BridgeVoiceLevelsScreen(this)); }
            finally { openingVideoPicker = false; }
            return true;
        }
        if (node.kind() == UiDocument.Kind.BUTTON && "bridge.key-bindings/1".equals(node.tooltip())) {
            openingVideoPicker = true;
            try { BridgeKeyControls.open(this); }
            finally { openingVideoPicker = false; }
            return true;
        }
        var request =
                new Wire.UiAction(
                        snapshot.epoch(), session(), revision(), sequence++, node.key(), value);
        pending.put(node.key(), new Pending(request));
        if (node.kind() == UiDocument.Kind.BUTTON) videoGestureUntil = localNow() + 2_500;
        if (node.control() instanceof UiEffects.Button visual)
            actionVisuals.begin(
                    node.key(),
                    request.sequence(),
                    visual.symbol().isEmpty() ? node.text() : visual.symbol(),
                    visual,
                    anchors(),
                    localNow());
        var control = controls.get(node.key());
        if (control != null && !textWidget(control) && !(control instanceof RemoteMeasuredList)) control.active = false;
        if (node.control() instanceof UiDocument.Graph)
            for (var child : node.children()) {
                var nested = controls.get(child.key());
                if (nested != null) nested.active = false;
            }
        ClientBridge.uiSend(request);
        return true;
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
        blockScenePlace = null;
        var focus = focusState();
        rebuilding = true;
        try {
            super.rebuildWidgets();
            restoreFocus(focus);
            for (var entry : dropdownStates.entrySet()) {
                var popup = entry.getValue();
                if (!popup.open()) continue;
                var widget = controls.get(entry.getKey());
                if (widget == null || !widget.active || widget != getFocused()) popup.close();
            }
        } finally {
            rebuilding = false;
        }
    }

    @Override
    protected void init() {
        windowScale = presentation().scalePercent() / 100f;
        if (windowScale > 1) windowScale = Math.max(1, Math.min(windowScale, Math.min(width / 300f, height / 180f)));
        if (compactWindow() && presentation().appearance() != null
                && (nativeWindowSurface().isPresent() || nativeWindowTexture(".png").isPresent())) {
            var bounds = snapshot.document().root().bounds();
            windowScale = (float) Math.min(windowScale, Math.min(width / (bounds.width() + 15), height / (bounds.height() + 35)));
        }
        int actualWidth = width, actualHeight = height;
        width = (int) Math.ceil(width / windowScale);
        height = (int) Math.ceil(height / windowScale);
        try {
            initLayout();
        } finally {
            width = actualWidth;
            height = actualHeight;
        }
    }

    private void initLayout() {
        if(sceneOverlay!=null){overlayButtons=List.of();syncOverlayWidgets();return;}
        if(styled!=null){styled.cancel();styledWidgets=List.of();syncStyledWidgets();return;}
        appearance.apply(presentation().appearance(), minecraft.font);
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
                                        uiFont().lineHeight,
                                        uiFont().split(Component.literal(text), available).size()
                                                * uiFont().lineHeight));
        boolean compact = compactWindow();
        if (compact)
            root = UiResponsiveLayout.fitCompactWindow(root, Math.max(1, height - COMPACT_MIN_TOP - COMPACT_BOTTOM_MARGIN));
        int left = Math.max(8, (width - (int) root.bounds().width()) / 2);
        boolean flat = flatWindow();
        int top = illustrated() ? Math.max(36, (height - (int) root.bounds().height()) / 2 + 6) : 30;
        if (UiResponsiveLayout.viewport(root)) {
            top = Math.min(35, height / 2);
            surfaceX = Math.max(3, left - 5);
            surfaceY = Math.max(3, top - 23);
            surfaceWidth = Math.min(width - 3 - surfaceX, (int) root.bounds().width() + 10);
            surfaceHeight = Math.max(1, height - 10 - surfaceY);
        } else if (flat) {
            int content = (int) (compact ? root : snapshot.document().root()).bounds().height();
            // Responsive flow may grow for wrapped labels. Use its actual child extent when taller.
            if (root.kind() == UiDocument.Kind.COLUMN) {
                int flow = root.children().stream().mapToInt(child -> (int) child.bounds().height() + 4).sum() - 4;
                content = Math.max(content, flow);
            }
            top = Math.max(COMPACT_MIN_TOP, compact ? (height - content + 16) / 2 : (height - content - 10) / 2 + 7);
            surfaceX = Math.max(3, left - 5);
            surfaceY = top - 23;
            surfaceWidth = Math.min(width - 3 - surfaceX, (int) root.bounds().width() + 10);
            surfaceHeight = Math.min(height - 6 - surfaceY, content + (compact ? 30 : 44));
        } else {
            surfaceX = left - 10;
            surfaceY = top - 26;
            surfaceWidth = (int) root.bounds().width() + 20;
            surfaceHeight = (int) root.bounds().height() + 38;
        }
        int bottom = flat ? Math.min(height - 5, surfaceY + surfaceHeight - 3) : height - 24;
        Rect contentClip = new Rect(left, top, width - left, bottom);
        int compactOverflow = compact ? (int) root.bounds().height() - (bottom - top) : 0;
        if (compactOverflow > 0 && !contentClip.empty()) {
            limits.put(COMPACT_SCROLL, compactOverflow);
            scrollRects.put(COMPACT_SCROLL, contentClip);
            offsets.compute(COMPACT_SCROLL, (key, old) -> Math.clamp(old == null ? 0 : old, 0, compactOverflow));
        } else offsets.remove(COMPACT_SCROLL);
        place(root, left, top - offsets.getOrDefault(COMPACT_SCROLL, 0), contentClip);
        measuredStates.forEach((key, state) -> {
            if (!(controls.get(key) instanceof RemoteMeasuredList)) state.hide();
        });
        boolean topClose = flat || illustrated();
        boolean insetClose = flat && style.appearance() != null && nativeWindowSurface().isPresent();
        // A translucent control palette lets the native paper surface show through the ink.
        inkControls = insetClose && compact && (style.theme().panel() >>> 24) < 255;
        var close = new BridgeButton(topClose ? surfaceX + surfaceWidth - (insetClose ? 42 : 21) : width - 74,
                topClose ? surfaceY + (insetClose ? 18 : 4) : height - 26, topClose ? 15 : 66, topClose ? 15 : 18,
                topClose ? Component.literal("×") : Component.translatable("gui.done"), 0xff79dfff, b -> onClose());
        close.inkOnly(insetClose);
        if (flat) close.setTooltip(Tooltip.create(Component.translatable("gui.done")));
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
                int buttonHeight = node.kind() == UiDocument.Kind.BUTTON && presentation().appearance() != null
                        ? h : Math.min(h, 24);
                var widget =
                        new BridgeButton(
                                x,
                                y,
                                w,
                                buttonHeight,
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
                                    } else if (current.tooltip().startsWith(UiBlockScene.RECIPE_BUTTON)) {
                                        String selected = blockScene.recipeSelection(current.tooltip());
                                        if (selected != null && blockScenePlace != null) action(blockScenePlace.node, selected);
                                    } else if (ComposerIcon.from(current.tooltip()) == ComposerIcon.SEND) {
                                        var draft = nodes.get(current.tooltip().substring(ComposerIcon.SEND_PREFIX.length()));
                                        if (draft != null) submitEditor(draft);
                                    } else if (!insertDraftText(current)) action(current, "");
                                });
                widget.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
                widget.icon(ComposerIcon.from(node.tooltip()));
                widget.slotSelector(node.tooltip().startsWith(UiItemGrid.SLOT_SELECTOR));
                if (node.tooltip().startsWith(UiItemGrid.SLOT_SELECTOR)) {
                    widget.setTooltip(Tooltip.create(Component.literal(node.tooltip().substring(UiItemGrid.SLOT_SELECTOR.length()))));
                } else widget.setTooltip(node.tooltip().startsWith(UiBlockScene.RECIPE_BUTTON) ? null : controlTooltip(node));
                controls.put(node.key(), widget);
                clips.put(node.key(), clip);
                addRenderableWidget(widget);
            } else if (node.control() instanceof UiVoiceParticipant voice) {
                ClientVoiceMix.load();
                var slider = new VoiceParticipantSlider(x, y, w, h, node.text(),
                        new ClientVoiceMix.Speaker(voice.channel(), voice.player()), presentation().theme());
                slider.ready(enabled.contains(node.key()));
                if (!node.tooltip().isBlank()) slider.setTooltip(Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), slider);
                clips.put(node.key(), clip);
                addRenderableWidget(slider);
            } else if (node.kind() == UiDocument.Kind.SLIDER) {
                boolean localVolume = MediaView.VOICE_VOLUME.equals(node.tooltip());
                var slider =
                        new RemoteSlider(
                                x,
                                y,
                                w,
                                Math.min(h, 24),
                                node.text(),
                                localVolume ? VoiceNoteVolume.range() : (UiDocument.Numeric) node.control(),
                                localVolume ? VoiceNoteVolume::set : value -> action(nodes.get(node.key()), value));
                slider.active = enabled.contains(node.key()) && !pending.containsKey(node.key());
                slider.setTooltip(
                        localVolume || node.tooltip().isBlank()
                                ? null
                                : Tooltip.create(Component.literal(node.tooltip())));
                controls.put(node.key(), slider);
                clips.put(node.key(), clip);
                addRenderableWidget(slider);
            } else if (node.kind() == UiDocument.Kind.RADIO) {
                var radio =
                        new RemoteRadio(
                                uiFont(),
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
                                uiFont(),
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
            } else if (node.control() instanceof AttachmentInput input) {
                var widget = new RemoteAttachmentInput(uiFont(), x, y, w, h, node.text(), input,
                        attachmentStates.computeIfAbsent(node.key(), key -> new RemoteAttachmentInput.State()),
                        id -> action(nodes.get(node.key()), id));
                widget.active = enabled.contains(node.key());
                controls.put(node.key(), widget);
                clips.put(node.key(), clip);
                addRenderableWidget(widget);
            } else if (node.control() instanceof MediaView media) {
                var widget = new RemoteMediaView(uiFont(), x, y, w, h, media,
                        mediaResources.computeIfAbsent(node.key(), key -> new RemoteMediaView.Resource()));
                if (MediaView.PREVIEW_BUTTON.equals(node.tooltip())) {
                    widget.previewAction(() -> action(nodes.get(node.key()), ""));
                    widget.setTooltip(Tooltip.create(Component.literal(node.text())));
                }
                widget.active = enabled.contains(node.key());
                controls.put(node.key(), widget);
                clips.put(node.key(), clip);
                addRenderableWidget(widget);
            } else if (node.control() instanceof UiMap.Scene scene) {
                String key = node.key();
                var map = maps.computeIfAbsent(key, ignored -> new RemoteMap(uiFont(), value -> action(nodes.get(key), value)));
                map.update(scene, node.text(), node.action() != null, localNow());
                map.setPosition(x, y);
                map.setWidth(w);
                map.setHeight(h);
                map.clip(clip::contains);
                map.active = enabled.contains(key) && !pending.containsKey(key);
                controls.put(key, map);
                clips.put(key, clip);
                addRenderableWidget(map);
            } else if (node.control() instanceof MeasuredList list) {
                var widget = new RemoteMeasuredList(uiFont(), x, y, w, h, node.text(), list, node.tooltip(),
                        visible,
                        measuredStates.computeIfAbsent(node.key(), key -> new RemoteMeasuredList.State()),
                        value -> action(nodes.get(node.key()), value));
                widget.active = enabled.contains(node.key());
                controls.put(node.key(), widget);
                clips.put(node.key(), visible);
                addRenderableWidget(widget);
            } else if (node.kind() == UiDocument.Kind.MULTILINE || node.control() instanceof UiDraft) {
                UiDraft local = node.control() instanceof UiDraft draft ? draft : null;
                UiPresentation inputStyle = presentation();
                boolean themed = inputStyle.appearance() != null;
                var field =
                        MultiLineEditBox.builder()
                                .setX(x)
                                .setY(y)
                                .setPlaceholder(local == null ? ClientBridge.text("ui_multiline_hint")
                                        : Component.literal(node.text()))
                                .setTextColor(themed ? inputStyle.theme().text() : 0xffeeeeff)
                                .setCursorColor(themed ? inputStyle.theme().interactive() : 0xff79dfff)
                                .setTextShadow(!themed)
                                .setShowBackground(!themed)
                                .setShowDecorations(!themed)
                                .build(uiFont(), w, h, ClientBridge.text("ui_multiline_label"));
                field.setCharacterLimit(local == null ? 4096 : local.maxCodePoints() * 2);
                field.setValue(drafts.getOrDefault(node.key(), initial(node)));
                field.setValueListener(
                        value -> {
                            if (!applying && !Objects.equals(drafts.get(node.key()), value)) {
                                if (local != null) updateDraft(node, value);
                                else {
                                    drafts.put(node.key(), value);
                                    dirty.put(node.key(), localNow());
                                }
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
                        editBox(x, y, w, Math.min(h, 24), node.text());
                field.setMaxLength(node.kind() == UiDocument.Kind.NUMBER_FIELD ? 64 : 4096);
                field.setValue(drafts.getOrDefault(node.key(), initial(node)));
                if (node.kind() == UiDocument.Kind.NUMBER_FIELD)
                    field.setFilter(
                            value -> value.isEmpty() || value.matches("[-+]?[0-9]*\\.?[0-9]*"));
                if (node.kind() == UiDocument.Kind.SEARCH) {
                    String hint = node.tooltip().isBlank() ? node.text() : node.tooltip();
                    field.setHint(Component.literal(uiFont().plainSubstrByWidth(hint, Math.max(0, w - 8)))
                            .withColor(presentation().appearance() == null ? 0xffaaaaaa : presentation().theme().muted()));
                }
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
                                                    ? (presentation().appearance() == null ? 0xffeeeeee : presentation().theme().text())
                                                    : (presentation().appearance() == null ? 0xffff8585 : presentation().theme().error()));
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
                                uiFont().lineHeight,
                                uiFont().split(
                                                        Component.literal(
                                                                ((UiMetric) node.control())
                                                                        .label(node.text())),
                                                        w)
                                                .size()
                                        * uiFont().lineHeight));
                labels.add(new Placed(node, x, y, w, h, visible));
            } else if (node.kind() == UiDocument.Kind.TEXT
                    || node.kind() == UiDocument.Kind.PROGRESS
                    || node.kind() == UiDocument.Kind.LIVE_VIDEO
                    || node.kind() == UiDocument.Kind.ITEM_GRID
                    || node.kind() == UiDocument.Kind.ICON
                    || node.kind() == UiDocument.Kind.PREVIEW_EDITOR
                    || node.kind() == UiDocument.Kind.MESH
                    || node.kind() == UiDocument.Kind.BLOCK_SCENE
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
                int center = flatWindow() && child.bounds().y() == 0 ? Math.max(1, (h - uiFont().lineHeight) / 2) : 0;
                place(child, x + dx + 4, y + dy + center, cellClip);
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
                        uiFont(), ClientBridge.text("ui_empty"), clip.x + 4, clip.y + 4, 0xffb9b4c9);
            graphics.disableScissor();
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (closing()) return true;
        if (ClientImageViewer.scroll(this, mx, my, vertical)) return true;
        mx /= windowScale;
        my /= windowScale;
        if(ClientSceneExtensions.scroll(template().value(),session(),mx,my,vertical))return true;
        if(styled!=null)return styled.wheel(mx,my,vertical);
        if (vertical != 0 && overBlockScene(mx, my)) {
            blockScene.zoom(vertical);
            return true;
        }
        for (var widget : controls.values())
            if (widget instanceof RemoteDropdown dropdown && dropdown.popupScroll(mx, my, vertical))
                return true;
        for (var entry : controls.entrySet())
            if (entry.getValue() instanceof RemoteRadio radio
                    && clips.get(entry.getKey()).contains(mx, my)
                    && radio.scroll(mx, my, vertical)) return true;
        for (var entry : controls.entrySet())
            if (entry.getValue() instanceof RemoteMeasuredList list && clips.get(entry.getKey()).contains(mx, my)
                    && list.scroll(mx, my, vertical)) return true;
        for (var entry : controls.entrySet())
            if (entry.getValue() instanceof RemoteMap map && clips.get(entry.getKey()).contains(mx, my)
                    && map.scroll(mx, my, vertical)) return true;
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
                int oldOffset = offsets.getOrDefault(key, 0);
                int target = Math.clamp(oldOffset - (int) Math.signum(vertical) * 24, 0, limits.get(key));
                if (target == oldOffset && scrollRects.containsKey(COMPACT_SCROLL)) continue;
                offsets.put(key, target);
                retryRanges.add(key);
                rebuildWidgets();
                return true;
            }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
        if (closing()) return true;
        return ClientImageViewer.active(this) || super.charTyped(event);
    }

    boolean shortcut(KeyEvent event, boolean press) {
        if (closing()) return true;
        var shortcuts = snapshot.document().shortcuts();
        var focus = getFocused();
        if (shortcuts.isEmpty() || ClientImageViewer.active(this) || textWidget(focus)
                || focus instanceof RemoteDropdown dropdown && dropdown.open()
                || focus instanceof RemoteMeasuredList list && list.menuOpen()) return false;
        for (var shortcut : shortcuts) {
            int modifiers = shortcut.modifier() == UiShortcut.Modifier.CONTROL
                    ? GLFW.GLFW_MOD_CONTROL : GLFW.GLFW_MOD_ALT;
            if (shortcut.shift()) modifiers |= GLFW.GLFW_MOD_SHIFT;
            if (event.key() != shortcut.key() || event.modifiers() != modifiers) continue;
            if (!press) return true;
            String key = shortcut.button();
            if (!enabled.contains(key) || pending.containsKey(key)) return false;
            var widget = sceneOverlay != null ? sceneOverlay.shortcutButton(key)
                    : styled != null ? styled.shortcutButton(key) : controls.get(key);
            if (!(widget instanceof Button button) || !button.active || !button.visible) return false;
            var viewport = clips.getOrDefault(key, new Rect(0, 0, width, height));
            if (viewport.intersect(new Rect(button.getX(), button.getY(),
                    button.getX() + button.getWidth(), button.getY() + button.getHeight())).empty()) return false;
            button.playDownSound(minecraft.getSoundManager());
            button.onPress(event);
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (closing()) return true;
        if (ClientImageViewer.key(this, event)) return true;
        if(sceneOverlay!=null){if(sceneOverlay.closeKey(event.key())){onClose();return true;}return super.keyPressed(event);}
        if(styled!=null){if(styled.closeKey(event.key())){onClose();return true;}return super.keyPressed(event);}
        int key = event.key();
        if (getFocused() instanceof RemoteMeasuredList list && list.keyPressed(event)) return true;
        if (getFocused() instanceof RemoteMediaView view && view.keyPressed(event)) return true;
        // A photo-only dialog has no editor. Clicking its only control opens the file picker.
        if (getFocused() == null && controls.size() == 1 && RemoteAttachmentInput.pasteKey(event)
                && minecraft.screen == this && minecraft.getOverlay() == null && ClientBridge.active() && ClientBridge.uiEnabled()) {
            var entry = controls.entrySet().iterator().next();
            var clip = clips.get(entry.getKey());
            if (entry.getValue() instanceof RemoteAttachmentInput input && input.acceptsImagePaste()
                    && clip != null && !clip.empty()) setFocused(input);
        }
        if (getFocused() instanceof RemoteAttachmentInput input && input.keyPressed(event)) return true;
        if (getFocused() instanceof RemoteRadio radio && radio.keyPressed(event)) return true;
        if (getFocused() instanceof RemoteDropdown dropdown && dropdown.keyPressed(event))
            return true;
        String focused =
                controls.entrySet().stream()
                        .filter(e -> e.getValue() == getFocused())
                        .map(Map.Entry::getKey)
                        .findFirst()
                        .orElse(null);
        var editor = nodes.getOrDefault(focused == null ? "" : focused, null);
        if (editor != null && editor.control() instanceof UiDraft draft && enabled.contains(editor.key())
                && (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)
                && (event.modifiers() == org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL
                        || draft.enterSubmits() && event.modifiers() == 0)) {
            submitEditor(editor);
            return true;
        }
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

    @Override public void onFilesDrop(List<java.nio.file.Path> files) {
        if (files.size() != 1 || !ClientBridge.active() || !ClientBridge.uiEnabled()) return;
        var window = minecraft.getWindow();
        double x = minecraft.mouseHandler.getScaledXPos(window) / windowScale;
        double y = minecraft.mouseHandler.getScaledYPos(window) / windowScale;
        for (var entry : controls.entrySet()) {
            if (entry.getValue() instanceof RemoteAttachmentInput input && input.active && input.isMouseOver(x, y)
                    && clips.get(entry.getKey()).contains(x, y)) {
                input.drop(files.getFirst());
                return;
            }
        }
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean twice) {
        if (closing()) return true;
        if (ClientImageViewer.click(this, event, twice)) return true;
        event = layoutEvent(event);
        if(sceneOverlay!=null){if(super.mouseClicked(event,twice))return true;return sceneOverlay.click(event.x(),event.y(),event.button());}
        if(styled!=null){if(super.mouseClicked(event,twice))return true;return styled.click(event.x(),event.y(),event.button());}
        if (getFocused() instanceof RemoteMeasuredList list) list.dismissOutside(event.x(), event.y());
        for (var widget : List.copyOf(controls.values()))
            if (widget instanceof RemoteDropdown dropdown && dropdown.open()) {
                if (dropdown.popupClick(event.x(), event.y(), event.button())) {
                    setFocused(dropdown);
                    return true;
                }
                if (!dropdown.isMouseOver(event.x(), event.y())) dropdown.closePopup();
            }
        if (event.button() == 0) for (var placed : labels) {
            if (!(placed.node.control() instanceof UiLiveVideo video)
                    || !placed.node.tooltip().equals(UiLiveVideo.SHARE_BUTTON)
                    || !placed.clip.contains(event.x(), event.y())) continue;
            if (!canShareVideo(placed, video)) return true;
            if (ClientMultimediaVideo.sharing(video.channel())) ClientMultimediaVideo.stopSharing();
            else {
                openingVideoPicker = true;
                try { minecraft.setScreen(new BridgeVideoSourceScreen(this, ClientMultimedia.video(), video.channel())); }
                finally { openingVideoPicker = false; }
            }
            return true;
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
                var node = nodes.get(key);
                if (widget.mouseClicked(event, twice)) {
                    if (getFocused() != widget && (node == null || !node.tooltip().startsWith("bridge.draft.insert/1:")))
                        setFocused(widget);
                    setDragging(event.button() == 0);
                }
                return true;
            }
        }
        if (event.button() == 0 && overBlockScene(event.x(), event.y())) {
            blockScene.press(event.x(), event.y());
            draggingBlockScene = true;
            setFocused(null);
            return true;
        }
        if (event.button() == 0) setFocused(null);
        return false;
    }

    @Override
    public void mouseMoved(double x, double y) {
        if (closing()) return;
        x /= windowScale;
        y /= windowScale;
        if (panningGraph != null && panGesture != null && panGesture.move(x, y)) rebuildWidgets();
        for (var widget : controls.values())
            if (widget instanceof RemoteDropdown dropdown) dropdown.pointerMoved(x, y);
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseDragged(
            net.minecraft.client.input.MouseButtonEvent event, double dx, double dy) {
        if (closing()) return true;
        if (ClientImageViewer.drag(this, event, dx, dy)) return true;
        event = layoutEvent(event);
        dx /= windowScale;
        dy /= windowScale;
        if(ClientSceneExtensions.drag(template().value(),session(),event.x(),event.y(),event.button(),dx,dy))return true;
        if (draggingBlockScene && event.button() == 0) {
            blockScene.drag(event.x(), event.y(), dx, dy);
            return true;
        }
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
        if (closing()) return true;
        if (ClientImageViewer.active(this)) return true;
        event = layoutEvent(event);
        if (draggingBlockScene && event.button() == 0) {
            draggingBlockScene = false;
            if (minecraft.screen == this && minecraft.getOverlay() == null && ClientBridge.active()
                    && ClientBridge.uiEnabled() && overBlockScene(event.x(), event.y())) {
                String value = blockScene.release(event.x(), event.y(), localNow());
                if (value != null && blockScene.faceMode()) {
                    var node = nodes.get(value);
                    var widget = controls.get(value);
                    if (node != null && node.kind() == UiDocument.Kind.BUTTON && widget instanceof BridgeButton
                            && widget.active && widget.visible && action(node, ""))
                        widget.playDownSound(minecraft.getSoundManager());
                } else if (value != null) action(blockScenePlace.node, value);
            } else blockScene.cancel();
            return true;
        }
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
        if (getFocused() instanceof RemoteSlider slider && !pointerInputAvailable()) slider.cancelPointer();
        return super.mouseReleased(event);
    }

    private boolean overBlockScene(double x, double y) {
        return blockScenePlace != null && enabled.contains(blockScenePlace.node.key())
                && blockScenePlace.clip.contains(x, y) && blockScene.contains(x, y);
    }

    private boolean pointerInputAvailable() {
        return minecraft.screen == this && minecraft.isWindowActive() && minecraft.getOverlay() == null
                && ClientBridge.active() && ClientBridge.uiEnabled();
    }

    @Override public boolean keyReleased(KeyEvent event) {
        return closing() || super.keyReleased(event);
    }

    @Override
    public void tick() {
        if (closing()) {
            if (!ClientBridge.active() || !ClientBridge.uiEnabled() || ClientBridge.epoch() != snapshot.epoch()
                    || minecraft.getOverlay() != null || presentation().reducedMotion()
                    || localNow() - closingStarted >= closingMillis || !glassRefraction.available()) closeRemote();
            return;
        }
        if (styled == null && sceneOverlay == null && appearance.apply(presentation().appearance(), minecraft.font)) {
            rebuildWidgets();
        }
        if(sceneOverlay!=null){sceneOverlay.tick(minecraft.screen==this&&minecraft.isWindowActive()&&minecraft.getOverlay()==null&&ClientBridge.active()&&ClientBridge.uiEnabled());return;}
        if(styled!=null&&(minecraft.screen!=this||!minecraft.isWindowActive()||minecraft.getOverlay()!=null||!ClientBridge.active()||!ClientBridge.uiEnabled()))styled.cancel();
        if (!pointerInputAvailable()) {
            cancelPreviewGestures();
            if (getFocused() instanceof RemoteSlider slider) slider.cancelPointer();
        }
        requestRanges();
        long now = System.nanoTime() / 1_000_000;
        for (var entry : mediaResources.entrySet()) {
            var widget = controls.get(entry.getKey());
            var clip = clips.get(entry.getKey());
            if (widget == null || !widget.active || clip == null || clip.empty()
                    || minecraft.screen != this || !ClientBridge.active() || !ClientBridge.uiEnabled()) entry.getValue().clear();
            else entry.getValue().tick();
        }
        for (var entry : attachmentStates.entrySet()) {
            var widget = controls.get(entry.getKey());
            var clip = clips.get(entry.getKey());
            if (!(widget instanceof RemoteAttachmentInput input) || !widget.active || clip == null || clip.empty()
                    || minecraft.screen != this || !ClientBridge.active() || !ClientBridge.uiEnabled()) entry.getValue().clear();
            else input.tick();
        }
        boolean measuredVisible = minecraft.screen == this && minecraft.getOverlay() == null
                && ClientBridge.active() && ClientBridge.uiEnabled();
        for (var entry : controls.entrySet()) {
            if (entry.getValue() instanceof RemoteMeasuredList list) {
                if (measuredVisible) list.tick(now);
                else list.hide();
            } else if (entry.getValue() instanceof VoiceParticipantSlider slider) slider.ready(enabled.contains(entry.getKey()));
        }
        if (composingDraft != null) {
            if (now - draftTypedAt >= 3000 || minecraft.screen != this || !minecraft.isWindowActive()
                    || minecraft.getOverlay() != null || !ClientBridge.active() || !ClientBridge.uiEnabled()) stopDraftActivity();
            else if (now - draftHeartbeatAt >= 2000) sendDraftActivity("START");
        }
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
        if (sceneOverlay != null || opaqueGlassBackdrop()) {
            minecraft.gui.renderDeferredSubtitles();
            return;
        }
        super.renderBackground(g, mx, my, dt);
    }

    private boolean opaqueGlassBackdrop() {
        var glass = presentation().glass();
        return glass != null && (!glass.blur() || !ClientUiPreferences.enabled(ClientUiPreferences.Option.GLASS));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float dt) {
        if (windowScale == 1) {
            renderContent(g, mx, my, dt);
        } else {
            int actualWidth = width, actualHeight = height;
            width = (int) Math.ceil(width / windowScale);
            height = (int) Math.ceil(height / windowScale);
            g.pose().pushMatrix().scale(windowScale, windowScale);
            try {
                renderContent(g, (int) (mx / windowScale), (int) (my / windowScale), dt);
            } finally {
                g.pose().popMatrix();
                width = actualWidth;
                height = actualHeight;
            }
        }
        ClientImageViewer.render(this, g, mx, my);
    }

    private net.minecraft.client.input.MouseButtonEvent layoutEvent(net.minecraft.client.input.MouseButtonEvent event) {
        return windowScale == 1 ? event : new net.minecraft.client.input.MouseButtonEvent(
                event.x() / windowScale, event.y() / windowScale, event.buttonInfo());
    }

    private void renderContent(GuiGraphics g, int mx, int my, float dt) {
        if (sceneOverlay != null || styled != null) {
            glassRefraction.clear();
            renderWindow(g, mx, my, dt, UiPresentation.DEFAULTS, localNow());
            return;
        }
        var style = presentation();
        long now = localNow();
        int coverAlpha = (int) Math.round((1 - windowOpacity(now, style)) * 255);
        var glass = style.glass();
        boolean usesRefraction = glass != null && glass.refractionPixels() != 0
                && ClientUiPreferences.enabled(ClientUiPreferences.Option.GLASS)
                && ClientUiPreferences.enabled(ClientUiPreferences.Option.REFRACTION);
        if (usesRefraction || coverAlpha > 0) glassRefraction.beginFrame();
        else glassRefraction.clear();
        if (closing()) mx = my = -2;
        renderWindow(g, mx, my, dt, style, now);
        if (coverAlpha > 0) glassRefraction.cover(g, width, height, coverAlpha);
    }

    private double windowOpacity(long now, UiPresentation style) {
        if (style.reducedMotion() || style.windowTransition() == null) return 1;
        if (closing()) return closingFrom * (1 - Math.clamp((double) (now - closingStarted) / closingMillis, 0, 1));
        return Math.clamp((double) (now - opened) / style.windowTransition().millis(), 0, 1);
    }

    /** Optional native pack skin supplied by the owner of this template. */
    private boolean renderNativeWindowSkin(GuiGraphics graphics) {
        var skin = nativeWindowTexture(".png");
        if (skin.isEmpty()) return false;
        var texture = skin.orElseThrow();
        var slice = new UiStyledWindow.Slice(texture.toString(),128,128,0,0,128,128,28,28,28,28,14);
        var bounds = new UiStyledLayout.Rect(surfaceX,surfaceY,surfaceWidth,surfaceHeight);
        for (var patch : UiStyledLayout.slices(slice,bounds)) {
            graphics.blit(texture,patch.x(),patch.y(),patch.x()+patch.width(),patch.y()+patch.height(),
                    patch.u()/128f,(patch.u()+patch.sourceWidth())/128f,
                    patch.v()/128f,(patch.v()+patch.sourceHeight())/128f);
        }
        return true;
    }

    private java.util.Optional<net.minecraft.resources.Identifier> nativeWindowSurface() {
        return nativeWindowTexture("-surface.png");
    }

    private java.util.Optional<net.minecraft.resources.Identifier> nativeWindowTexture(String suffix) {
        var template = net.minecraft.resources.Identifier.parse(snapshot.document().template().value());
        var texture = net.minecraft.resources.Identifier.fromNamespaceAndPath(template.getNamespace(),
                "textures/gui/window/" + template.getPath() + suffix);
        return minecraft.getResourceManager().getResource(texture).map(resource -> texture);
    }

    /** A complete native-pack surface leaves the title and page furniture to the document. */
    private boolean renderNativeWindowSurface(GuiGraphics graphics) {
        var texture = nativeWindowSurface();
        if (texture.isEmpty()) return false;
        graphics.blit(texture.orElseThrow(), surfaceX, surfaceY, surfaceX + surfaceWidth, surfaceY + surfaceHeight, 0, 1, 0, 1);
        return true;
    }

    private void renderWindow(GuiGraphics g, int mx, int my, float dt, UiPresentation style, long now) {
        if(sceneOverlay!=null){sceneOverlay.render(g,width,height,mx,my,dt);return;}
        if (styled != null) {
            syncStyledWidgets();
            boolean wasReady = styled.ready();
            styled.render(g, width, height, mx, my, localNow());
            if (styled.controlsChangedDuringRender(wasReady)) syncStyledWidgets();
            return;
        }
        var theme = style.theme();
        if (flatWindow()) {
            var glass = style.glass();
            boolean blur = glass != null && glass.refractionPixels() != 0 && ClientUiPreferences.enabled(ClientUiPreferences.Option.GLASS)
                    && ClientUiPreferences.enabled(ClientUiPreferences.Option.REFRACTION);
            if (blur) glassRefraction.submit(g, width, height, glass.refractionPixels());
            g.fill(0, 0, width, height, 0x66070e16);
            if (style.appearance() != null) {
                int radius = style.appearance().panelRadius();
                int surface = glass != null && glass.blur() && ClientUiPreferences.enabled(ClientUiPreferences.Option.GLASS)
                        ? glass.tint() : theme.background() | 0xff000000;
                if (glass != null && glass.shadowAlpha() > 0) RemoteUiAppearance.rounded(g, surfaceX, surfaceY + 2,
                        surfaceWidth + 2, surfaceHeight + 2, radius, glass.shadowAlpha() << 24);
                if (!renderNativeWindowSurface(g)) {
                    RemoteUiAppearance.rounded(g, surfaceX, surfaceY, surfaceWidth, surfaceHeight, radius, surface);
                    boolean textured = renderNativeWindowSkin(g);
                    g.fill(surfaceX + 8, surfaceY + 20, surfaceX + surfaceWidth - 8, surfaceY + 21, theme.border());
                    int titleInset = textured ? 19 : 10;
                    String title = appearance.heading.plainSubstrByWidth(windowTitle(), Math.max(1, surfaceWidth - 32 - titleInset));
                    g.drawString(appearance.heading, title, surfaceX + titleInset, surfaceY + 7, theme.text(), false);
                }
            } else {
                g.fill(surfaceX, surfaceY, surfaceX + surfaceWidth, surfaceY + surfaceHeight, theme.background() | 0xff000000);
                g.fill(surfaceX, surfaceY, surfaceX + surfaceWidth, surfaceY + 19, theme.panel());
                g.fill(surfaceX, surfaceY + 19, surfaceX + surfaceWidth, surfaceY + 20, theme.border());
                g.drawString(uiFont(), windowTitle(), surfaceX + 6, surfaceY + 6, theme.text(), false);
            }
        } else if (style.glass() != null) {
            var glass = style.glass();
            boolean enabled = ClientUiPreferences.enabled(ClientUiPreferences.Option.GLASS);
            if (enabled && glass.refractionPixels() != 0 && ClientUiPreferences.enabled(ClientUiPreferences.Option.REFRACTION))
                glassRefraction.submit(g, width, height, glass.refractionPixels());
            int panelColor = enabled && glass.blur() ? glass.tint() : theme.panel() | 0xff000000;
            if (enabled && glass.shadowAlpha() > 0) g.fill(0, 0, width, height, glass.shadowAlpha() << 24);
            g.fill(2, 2, width - 2, height - 2, panelColor);
            int rim = glass.rim();
            g.fill(2, 2, width - 2, 3, rim);
            if (enabled && glass.pointerHighlight() && ClientUiPreferences.enabled(ClientUiPreferences.Option.POINTER_HIGHLIGHT)
                    && !style.reducedMotion() && my < 20 && width >= 4) {
                int start = Math.clamp(mx - 12, 2, width - 2), end = Math.clamp(mx + 12, 2, width - 2);
                if (start < end) g.fill(start, 2, end, 3, theme.text());
            }
            g.drawString(uiFont(), windowTitle(), 10, 10, theme.arcane());
        } else if (illustrated()) {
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
                    uiFont(),
                    uiFont().plainSubstrByWidth(windowTitle(), Math.max(1, surfaceWidth - 48)),
                    surfaceX + surfaceWidth / 2,
                    surfaceY + 9,
                    theme.text());
        } else {
            g.fill(0, 0, width, height, theme.background());
            g.fill(0, 0, width, 2, theme.interactive());
            g.drawString(uiFont(), windowTitle(), 10, 10, theme.arcane());
        }
        if (!feedback.isEmpty())
            g.drawString(
                    uiFont(),
                    uiFont().plainSubstrByWidth(feedback, width - 90),
                    8,
                    height - 20,
                    0xffff95c8);
        renderGraphs(g);
        double turn = !style.reducedMotion() && inkControls ? Math.clamp((now - pageTurnAt) / 560.0, 0, 1) : 1;
        Placed blockCaption = null;
        for (var p : labels) {
            if (p.node.kind() == UiDocument.Kind.TEXT && p.node.tooltip().equals(UiBlockScene.SELECTION_CAPTION)) {
                blockCaption = p;
                continue;
            }
            g.enableScissor(p.clip.x, p.clip.y, p.clip.right, p.clip.bottom);
            var position = transitions.sample(p.node.key(), now);
            g.pose().pushMatrix();
            if (position != null && p.node.kind() != UiDocument.Kind.PREVIEW_EDITOR
                    && p.node.kind() != UiDocument.Kind.BLOCK_SCENE)
                g.pose().translate((float) (position.x() - p.x), (float) (position.y() - p.y));
            if (turn < 1 && (p.node.key().equals("article") || p.node.key().equals("practice"))) {
                float spine = surfaceX + surfaceWidth / 2f;
                float progress = (float) (1 - Math.pow(1 - turn, 3));
                float offset = pageDirection * 7 * (1 - progress);
                g.pose().translate(spine + offset, 0).scale(.82f + .18f * progress, 1).translate(-spine, 0);
            }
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
            } else if (p.node.control() instanceof UiBlockScene scene) {
                blockScene.update(scene, p.node, nodes);
                blockScenePlace = p;
                blockScene.render(g, uiFont(), theme, p.x, p.y, p.width, p.height,
                        new net.minecraft.client.gui.navigation.ScreenRectangle(p.clip.x, p.clip.y,
                                p.clip.right - p.clip.x, p.clip.bottom - p.clip.y), mx, my);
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
                            uiFont(),
                            uiFont().plainSubstrByWidth(p.node.text(), p.width - 8),
                            p.x + 4,
                            p.y + 2,
                            theme.muted());
            } else if (p.node.kind() == UiDocument.Kind.METRIC) {
                var metric = (UiMetric) p.node.control();
                g.drawWordWrap(
                        uiFont(),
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
                                                p.node.key(), uiFont().lineHeight)
                                <= p.clip.bottom)
                    g.drawWordWrap(
                            uiFont(),
                            Component.literal(
                                    metric.transition(numberTransitions.sample(p.node.key(), now))),
                            p.x,
                            p.y + metricLabelHeights.getOrDefault(p.node.key(), uiFont().lineHeight),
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
            } else if (p.node.control() instanceof UiLiveVideo video) {
                if (p.node.tooltip().equals(UiLiveVideo.SHARE_BUTTON)) {
                    boolean available = canShareVideo(p, video);
                    g.fill(p.x, p.y, p.x + p.width, p.y + p.height, theme.elevated());
                    var label = ClientBridge.text(ClientMultimediaVideo.sharing(video.channel())
                            ? "media_capture_stop_short" : "media_capture_choose");
                    g.drawCenteredString(uiFont(), label, p.x + p.width / 2, p.y + 4,
                            available ? theme.text() : theme.muted());
                } else ClientMultimediaVideo.VIEWS.renderEmbedded(g, video, p.node.text(),
                        enabled.contains(p.node.key()), p.x, p.y, p.width, p.height, theme.background(), theme.muted());
            } else if (p.node.control() instanceof UiItemGrid itemGrid) {
                var stacks = itemGrids.getOrDefault(p.node.key(), List.of());
                for (int i = 0; i < stacks.size(); i++) {
                    int x = p.x + i % itemGrid.columns() * 18, y = p.y + i / itemGrid.columns() * 18;
                    var stack = stacks.get(i);
                    g.fill(x, y, x + 17, y + 17, ArcaneSurface.alpha(theme.border(), .55));
                    g.fill(x + 1, y + 1, x + 17, y + 17, theme.panel());
                    if (stack.isEmpty()) continue;
                    g.renderItem(stack, x + 1, y + 1);
                    g.renderItemDecorations(uiFont(), stack, x + 1, y + 1);
                    if (p.clip.contains(mx, my) && mx >= x && mx < x + 18 && my >= y && my < y + 18)
                        g.setTooltipForNextFrame(uiFont(), stack, mx, my);
                }
            } else if (p.node.kind() == UiDocument.Kind.ICON) {
                var stack = icons.get(p.node.key());
                int size = p.node.tooltip().equals("expertbridge:fit-item") ? Math.min(p.width, p.height) : 16;
                if (size == 16) {
                    g.renderItem(stack, p.x, p.y);
                    g.renderItemDecorations(uiFont(), stack, p.x, p.y);
                } else if (size > 0) {
                    float scale = size / 16f;
                    g.pose().pushMatrix().translate(p.x,p.y).scale(scale,scale);
                    g.renderItem(stack,0,0);
                    g.pose().popMatrix();
                }
                if (p.clip.contains(mx, my)
                        && mx >= p.x
                        && mx < p.x + size
                        && my >= p.y
                        && my < p.y + size) g.setTooltipForNextFrame(uiFont(), stack, mx, my);
            } else if (style.appearance() != null) {
                int textColor = now - flashes.getOrDefault(p.node.key(), -10000L) < (style.reducedMotion() ? 60 : 160)
                        ? theme.interactive() : theme.text();
                int lineY = p.y;
                var textFont = uiFont();
                for (var line : textFont.split(Component.literal(p.node.text()), p.width)) {
                    if (lineY + textFont.lineHeight > p.y + p.height) break;
                    g.drawString(textFont, line, p.x, lineY, textColor, false);
                    lineY += textFont.lineHeight;
                }
            } else
                g.drawWordWrap(
                        uiFont(),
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
        if (blockCaption != null && blockScenePlace != null) {
            var p = blockCaption;
            g.enableScissor(p.clip.x,p.clip.y,p.clip.right,p.clip.bottom);
            blockScene.caption(g,uiFont(),theme,p.node.text(),p.x,p.y,p.width,p.height);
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
            if (widget instanceof BridgeButton button) {
                button.flat(flatWindow());
                if (node != null) button.inkOnly(inkControls);
                button.typography(appearance.control, appearance.strong);
                button.icon(node == null ? null : ComposerIcon.from(node.tooltip()));
                if (node != null && node.tooltip().startsWith(UiBlockScene.RECIPE_BUTTON)) {
                    button.active = enabled.contains(node.key()) && blockScenePlace != null
                            && !pending.containsKey(blockScenePlace.node.key()) && blockScene.recipeSelection(node.tooltip()) != null;
                }
                button.presentation(
                        style,
                        blockScenePlace != null && entry.getKey().equals(blockScene.hoveredKey())
                                || node != null && (node.control() instanceof UiDocument.ButtonState state
                                                && state.selected()
                                        || node.control() instanceof UiEffects.Button visual
                                                && visual.selected()
                                        || node.control() instanceof UiDocument.Toggle toggle
                                                && toggle.checked()),
                        pending.containsKey(entry.getKey()));
            }
            if (widget instanceof RemoteTableRow row) row.flat(flatWindow() ? theme : null);
            if (widget instanceof RemoteMeasuredList list) list.style(theme, style.reducedMotion(), style.appearance());
            if (widget instanceof RemoteSlider slider) slider.style(style, appearance.control);
            if (widget instanceof RemoteDropdown dropdown) dropdown.appearance(style);
            if (widget instanceof RemoteAttachmentInput input) input.style(style);
            if (widget instanceof RemoteMediaView media) media.style(theme, presentation().reducedMotion());
            var clip = clips.get(entry.getKey());
            g.enableScissor(clip.x, clip.y, clip.right, clip.bottom);
            if (style.appearance() != null && (widget instanceof EditBox || widget instanceof MultiLineEditBox)) {
                RemoteUiAppearance.field(g, widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight(),
                        widget.isFocused(), style);
            }
            entry.getValue()
                    .render(
                            g,
                            clip.contains(mx, my) ? mx : -10000,
                            clip.contains(mx, my) ? my : -10000,
                            dt);
            g.disableScissor();
        }
        if (!minecraft.options.hideGui && !ClientMultimediaVideo.sharing())
            ClientMultimediaVideo.VIEWS.renderOverlayInMargin(g, surfaceY, surfaceY + surfaceHeight);
        for (var entry : scrollRects.entrySet()) {
            var r = entry.getValue();
            var node = nodes.get(entry.getKey());
            if (node != null && node.control() instanceof UiDocument.VirtualPage page && !r.empty()) {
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
                            uiFont(),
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
                uiFont(),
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
        if (ClientSceneExtensions.preview(template().value(),new ClientSceneExtensions.Preview(session(),p.node.key(),scene,g,p.x,p.y,p.width,p.height,mx,my,now,style)))return;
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
        if (closing()) return;
        if (!remoteClose && snapshot.backDepth() > 0) {
            if (backRequest < 0) {
                backRequest = sequence++;
                ClientBridge.uiSend(new Wire.UiAction(snapshot.epoch(), session(), revision(), backRequest, "@back", ""));
            }
            return;
        }
        if(sceneOverlay!=null)sceneOverlay.removed(false);
        stopDraftActivity();
        ClientBridge.uiClose(session());
        remoteClose = true;
        if (beginClosing()) return;
        if (returnScreen != null && ClientBridge.active()) minecraft.setScreen(returnScreen);
        else super.onClose();
    }

    private boolean canShareVideo(Placed placed, UiLiveVideo video) {
        return enabled.contains(placed.node.key())
                && ClientMultimediaVideo.publishers(ClientMultimedia.video()).contains(video.channel());
    }

    public void closeRemote() {
        remoteClose = true;
        if (minecraft.screen == this) minecraft.setScreen(ClientBridge.active() ? returnScreen : null);
        else if (minecraft.screen instanceof BridgeVideoSourceScreen picker && picker.remoteParent() == this) {
            minecraft.setScreen(null);
            removed();
        }
        else if (minecraft.screen instanceof BridgeVoiceDeviceScreen devices && devices.remoteParent() == this) {
            minecraft.setScreen(returnScreen);
            removed();
        }
    }

    void animateRemoteClose() {
        if (closing()) return;
        remoteClose = true;
        if (!beginClosing()) closeRemote();
    }

    boolean closing() { return closingMillis > 0; }

    private boolean beginClosing() {
        var style = presentation();
        var transition = style.windowTransition();
        if (transition == null || style.reducedMotion() || minecraft.screen != this || sceneOverlay != null || styled != null
                || minecraft.level == null || minecraft.getOverlay() != null || !ClientBridge.active()
                || !glassRefraction.available()) return false;
        closingStarted = localNow();
        closingFrom = windowOpacity(closingStarted, style);
        if (closingFrom == 0) return false;
        closingMillis = transition.millis();
        ClientImageViewer.close(this);
        cancelPreviewGestures();
        return true;
    }

    @Override
    public void removed() {
        ClientSceneExtensions.close(template().value(),session());
        ClientImageViewer.close(this);
        if (openingVideoPicker) return;
        ClientVoiceMix.save();
        if (ClientBridge.active()) for (var label : labels) {
            if (label.node.control() instanceof UiLiveVideo video && enabled.contains(label.node.key())
                    && ClientMultimediaVideo.VIEWS.floatVideo(video)) break;
        }
        glassRefraction.clear();
        clearInlineMedia();
        mediaResources.values().forEach(RemoteMediaView.Resource::clear);
        mediaResources.clear();
        attachmentStates.values().forEach(RemoteAttachmentInput.State::clear);
        attachmentStates.clear();
        if (!remoteClose) stopDraftActivity();
        else composingDraft = null;
        if(sceneOverlay!=null)sceneOverlay.removed(remoteClose);
        if(styled!=null)styled.clear();
        previewEditors.values().forEach(RemotePreviewEditor::clear);
        previewEditors.clear(); draggingPreview = null;
        var focus = focusState();
        UiNavigationMemory.Focus saved = null;
        if (focus != null && nodes.containsKey(focus.key()) && !(nodes.get(focus.key()).control() instanceof UiDraft))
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

    private void clearInlineMedia() {
        measuredStates.values().forEach(RemoteMeasuredList.State::clearMedia);
    }
}
