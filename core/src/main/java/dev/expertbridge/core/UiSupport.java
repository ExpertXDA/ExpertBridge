package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;

/** Shared mandatory-component and decoded-item limits, enforced by both peers. */
public final class UiSupport {
    private UiSupport() {}

    public static Set<UiDocument.Kind> components(UiDocument.Surface surface) {
        return switch (surface) {
            case WINDOW ->
                    Set.of(
                            UiDocument.Kind.SCENE_OVERLAY,
                            UiDocument.Kind.SCROLL_LIST,
                            UiDocument.Kind.PREVIEW_EDITOR,
                            UiDocument.Kind.RADIAL,
                            UiDocument.Kind.ACTOR_SCENE,
                            UiDocument.Kind.PLAYER_PORTRAIT,
                            UiDocument.Kind.MESH,
                            UiDocument.Kind.ENTITY_PREVIEW,
                            UiDocument.Kind.CARD,
                            UiDocument.Kind.PANEL,
                            UiDocument.Kind.ROW,
                            UiDocument.Kind.COLUMN,
                            UiDocument.Kind.TEXT,
                            UiDocument.Kind.BUTTON,
                            UiDocument.Kind.TEXT_FIELD,
                            UiDocument.Kind.CHECKBOX,
                            UiDocument.Kind.SCROLL,
                            UiDocument.Kind.LIST,
                            UiDocument.Kind.PROGRESS,
                            UiDocument.Kind.ICON,
                            UiDocument.Kind.NUMBER_FIELD,
                            UiDocument.Kind.SLIDER,
                            UiDocument.Kind.TOGGLE,
                            UiDocument.Kind.SEARCH,
                            UiDocument.Kind.GRAPH,
                            UiDocument.Kind.MAP,
                            UiDocument.Kind.BLOCK_SCENE,
                            UiDocument.Kind.MULTILINE,
                            UiDocument.Kind.LOCAL_DRAFT,
                            UiDocument.Kind.MEASURED_LIST,
                            UiDocument.Kind.MEDIA_VIEW,
                            UiDocument.Kind.LIVE_VIDEO,
                            UiDocument.Kind.VOICE_PARTICIPANT,
                            UiDocument.Kind.ATTACHMENT_INPUT,
                            UiDocument.Kind.ITEM_GRID,
                            UiDocument.Kind.DROPDOWN,
                            UiDocument.Kind.RADIO,
                            UiDocument.Kind.CANVAS,
                            UiDocument.Kind.ADAPTIVE,
                            UiDocument.Kind.METRIC,
                            UiDocument.Kind.ACTION_FEEDBACK);
            case HUD ->
                    Set.of(
                            UiDocument.Kind.PANEL,
                            UiDocument.Kind.ROW,
                            UiDocument.Kind.COLUMN,
                            UiDocument.Kind.TEXT,
                            UiDocument.Kind.PROGRESS,
                            UiDocument.Kind.ICON,
                            UiDocument.Kind.LIVE_VIDEO);
            case PLAYER_INVENTORY ->
                    Set.of(
                            UiDocument.Kind.PANEL,
                            UiDocument.Kind.ROW,
                            UiDocument.Kind.COLUMN,
                            UiDocument.Kind.ITEM_SLOT,
                            UiDocument.Kind.READ_ONLY_SLOT);
            case CHAT_COMPOSER -> Set.of(UiDocument.Kind.CHAT_TOOLBAR, UiDocument.Kind.BUTTON, UiDocument.Kind.DROPDOWN);
        };
    }

    public static Set<UiDocument.Kind> components(UiDocument.Surface surface, int schema) {
        if (surface == UiDocument.Surface.CHAT_COMPOSER && schema < 33) return Set.of();
        var result = new HashSet<UiDocument.Kind>();
        for (var kind : components(surface))
            if (UiDocument.minimumSchema(kind) <= schema) result.add(kind);
        if (surface == UiDocument.Surface.CHAT_COMPOSER && schema < 37) result.remove(UiDocument.Kind.DROPDOWN);
        return Set.copyOf(result);
    }

    public static void validate(UiDocument document) {
        var supported = components(document.surface());
        int graphLinks = 0,
                canvasSegments = 0,
                visualReplies = 0,
                previews = 0,
                portraits = 0,
                meshFaces = 0, blockScenes = 0;
        int media = 0, liveVideos = 0, inlineMedia = 0, attachments = 0, displayedItems = 0, maps = 0;
        long mediaPixels = 0;
        var index = document.index();
        if (document.root().control() instanceof UiStyledWindow styled) {
            styled.presentation().widgets().forEach((key,w)->{var node=index.get(key);if(node==null||!(node.kind()==UiDocument.Kind.TEXT||node.kind()==UiDocument.Kind.BUTTON))throw new IllegalArgumentException("Presentation target");});
            for(var entry:styled.presentation().widgets().entrySet()){var w=entry.getValue();if(!w.flowAfter().isEmpty()){var source=index.get(w.flowAfter());var sourceStyle=styled.presentation().widgets().get(w.flowAfter());if(source==null||source.kind()!=UiDocument.Kind.TEXT||sourceStyle==null||!sourceStyle.flowAfter().isEmpty()||entry.getKey().equals(w.flowAfter()))throw new IllegalArgumentException("Text flow source");}}
            styled.presentation().rangeLabels().forEach((key,target)->{if(!index.containsKey(key)||index.get(key).kind()!=UiDocument.Kind.TEXT||!index.containsKey(target)||index.get(target).kind()!=UiDocument.Kind.SCROLL_LIST)throw new IllegalArgumentException("Range label target");});
            if (document.surface() == UiDocument.Surface.PLAYER_INVENTORY || index.size() > 64)
                throw new IllegalArgumentException("Styled window limits");
            if(document.surface()!=UiDocument.Surface.HUD&&styled.presentation().hudVisibility()!=UiWidgetPresentation.HudVisibility.STANDARD)throw new IllegalArgumentException("HUD visibility requires HUD");
            if(document.surface()==UiDocument.Surface.HUD){if(styled.presentation().backdrop()!=0||styled.presentation().closeBinding()!=null||!styled.previewLinks().isEmpty()||!styled.tooltips().isEmpty()||!styled.presentation().rangeLabels().isEmpty())throw new IllegalArgumentException("Styled HUD must be noninteractive");for(var n:document.root().children())if(n.action()!=null||!Set.of(UiDocument.Kind.TEXT,UiDocument.Kind.PROGRESS).contains(n.kind()))throw new IllegalArgumentException("Styled HUD leaf catalog");}
            UiStyledLayout.evaluate(styled, 854, 480);
            for(var link:styled.previewLinks().entrySet()){
                String[] target=link.getValue().split(":",2);var node=index.get(target[0]);
                if(node==null||!(node.control() instanceof UiPreviewEditor preview)||!preview.parameters().containsKey(target[1]))
                    throw new IllegalArgumentException("Unknown local preview binding");
                if(!link.getKey().startsWith("$")&&!index.containsKey(link.getKey()))
                    throw new IllegalArgumentException("Unknown preview source control");
            }
            for (var node : index.values()) if (node != document.root()
                    && (!node.children().isEmpty() || !Set.of(UiDocument.Kind.BUTTON, UiDocument.Kind.SLIDER,
                        UiDocument.Kind.TEXT, UiDocument.Kind.PROGRESS, UiDocument.Kind.PREVIEW_EDITOR,
                        UiDocument.Kind.SCROLL_LIST, UiDocument.Kind.MAP).contains(node.kind())))
                throw new IllegalArgumentException("Styled window leaf catalog");
        }
        for (var node : index.values()) {
            if (node.kind() == UiDocument.Kind.MAP) {
                if (++maps > 4) throw new IllegalArgumentException("Window map budget");
                if (node.bounds().width() < 112 || node.bounds().height() < 82)
                    throw new IllegalArgumentException("Map requires authored bounds of at least 112 by 82");
            }
            if (node.control() instanceof UiItemGrid grid) {
                if ((displayedItems += grid.slots().size()) > 108) throw new IllegalArgumentException("Item grid document budget");
                for (String item : grid.slots()) itemJson(item);
            }
            if (node.control() instanceof MeasuredList list
                    && (inlineMedia += list.rows().stream().mapToInt(row -> row.mediaViews().size()).sum()) > 40)
                throw new IllegalArgumentException("Inline media document budget");
            if (node.control() instanceof MediaView view
                    && (++media > 4 || (mediaPixels += (long) view.content().width() * view.content().height()) > 8 * 1024 * 1024))
                throw new IllegalArgumentException("Window media budget");
            if (node.control() instanceof UiLiveVideo && ++liveVideos > 4)
                throw new IllegalArgumentException("Live video document budget");
            if (node.control() instanceof AttachmentInput && ++attachments > 2)
                throw new IllegalArgumentException("Window attachment slot budget");
            if(node.control() instanceof UiLocalFolder && !(document.root().control() instanceof UiStyledWindow))throw new IllegalArgumentException("Local folder requires styled root");
            if(node.kind()==UiDocument.Kind.SCROLL_LIST && !(document.root().control() instanceof UiStyledWindow)) throw new IllegalArgumentException("Scroll list requires styled root");
            if (node.control() instanceof UiDocument.Numeric numeric && numeric.step() == 0
                    && document.schema() < 27)
                throw new IllegalArgumentException("Continuous numeric requires UI schema 27");
            if (node.control() instanceof UiStyledWindow && node != document.root())
                throw new IllegalArgumentException("Styled layout belongs to window root");
            if (node.control() instanceof UiPreviewEditor && ++previews > 4)
                throw new IllegalArgumentException("Preview editor budget");
            if(node.control() instanceof UiSceneOverlay overlay){if(node!=document.root()||document.surface()!=UiDocument.Surface.WINDOW)throw new IllegalArgumentException("Overlay requires window root");for(var zone:overlay.zones())if(!zone.action().isEmpty()&&(!index.containsKey(zone.action())||index.get(zone.action()).kind()!=UiDocument.Kind.BUTTON))throw new IllegalArgumentException("Overlay action target");}
            if (node.control() instanceof UiRadial radial
                    && (node != document.root() || document.surface() != UiDocument.Surface.WINDOW
                        || !radial.activation().value().split(":", 2)[0]
                            .equals(document.template().value().split(":", 2)[0])))
                throw new IllegalArgumentException("Radial must be a window root with same-owner activation");
            if (node.control() instanceof UiEffects.Button fx) {
                if (fx.reply().isPresent() && ++visualReplies > 16)
                    throw new IllegalArgumentException("Visual reply document budget");
                for (String key :
                        List.of(
                                fx.target(),
                                fx.fallback(),
                                fx.reply().map(UiEffects.Reply::target).orElse("")))
                    if (!key.isEmpty() && !index.containsKey(key))
                        throw new IllegalArgumentException("Unknown visual anchor");
            }
            if (node.control() instanceof UiEffects.Replies replies) {
                visualReplies += replies.receipts().size();
                if (visualReplies > 16)
                    throw new IllegalArgumentException("Visual reply document budget");
                if (document.root().children().stream()
                        .noneMatch(child -> child.key().equals(node.key())))
                    throw new IllegalArgumentException(
                            "Action feedback belongs directly to the window root");
                for (var receipt : replies.receipts())
                    if (!receipt.reply().target().isEmpty()
                            && !index.containsKey(receipt.reply().target()))
                        throw new IllegalArgumentException("Unknown feedback target");
            }
            if (node.control() instanceof UiPlayerPortrait && ++portraits > 24)
                throw new IllegalArgumentException("Portrait document budget");
            if (node.control() instanceof UiBlockScene && ++blockScenes > 1)
                throw new IllegalArgumentException("One block scene per window");
            if (node.control() instanceof UiActorScene actor) {
                if (++previews > 4) throw new IllegalArgumentException("Actor document budget");
                if ((meshFaces +=
                                actor.model().parts().stream()
                                        .mapToInt(p -> p.faces().size())
                                        .sum())
                        > 2048) throw new IllegalArgumentException("Mesh document budget");
                for (var key : actor.actor().lookTargets())
                    if (!index.containsKey(key))
                        throw new IllegalArgumentException("Actor target missing");
            }
            if (node.control() instanceof UiMesh.Scene mesh
                    && (meshFaces += mesh.parts().stream().mapToInt(p -> p.faces().size()).sum())
                            > 2048) throw new IllegalArgumentException("Mesh document budget");
            if (node.control() instanceof UiEntityAim aim) {
                if (++previews > 4) throw new IllegalArgumentException("Entity scene budget");
                if (!aim.target().isEmpty()
                        && (!index.containsKey(aim.target()) || aim.target().equals(node.key())))
                    throw new IllegalArgumentException("Unknown or self aim target");
                for (String key : aim.actor().lookTargets())
                    if (!index.containsKey(key))
                        throw new IllegalArgumentException("Unknown entity look target");
            }
            if (node.control() instanceof UiEntityPreview preview) {
                if (++previews > 4) throw new IllegalArgumentException("Entity scene budget");
                for (String key : preview.lookTargets())
                    if (!index.containsKey(key))
                        throw new IllegalArgumentException("Unknown entity look target");
            }
            if (node.control() instanceof UiCard card
                    && (canvasSegments +=
                                    card.emblem().marks().stream()
                                            .mapToInt(UiCanvas.Mark::segments)
                                            .sum())
                            > 2048) throw new IllegalArgumentException("Canvas document budget");
            if (node.control() instanceof UiCanvas.Scene scene
                    && (canvasSegments +=
                                    scene.marks().stream().mapToInt(UiCanvas.Mark::segments).sum())
                            > 2048) throw new IllegalArgumentException("Canvas document budget");
            if (node.control() instanceof UiPresentation style) {
                boolean hudAppearance = document.surface() == UiDocument.Surface.HUD
                        && style.appearance() != null && !style.extended() && !style.sounds();
                if (!node.key().equals(document.root().key())
                        || document.surface() != UiDocument.Surface.WINDOW && !hudAppearance)
                    throw new IllegalArgumentException("Presentation belongs to a window or passive HUD root");
            }
            if (node.control() instanceof UiDocument.Graph graph
                    && (graphLinks += graph.links().size()) > 256)
                throw new IllegalArgumentException("UI graph link budget");
            if (!supported.contains(node.kind()))
                throw new IllegalArgumentException(
                        "Unsupported component for " + document.surface() + ": " + node.kind());
            if (node.control() instanceof UiDocument.Selection
                    && document.surface() != UiDocument.Surface.WINDOW)
                throw new IllegalArgumentException("Selectable rows require a window");
            if (node.kind() == UiDocument.Kind.ROW
                    && node.action() != null
                    && !(node.control() instanceof UiDocument.Selection))
                throw new IllegalArgumentException("Layout row cannot capture actions");
            if (document.surface() == UiDocument.Surface.HUD && node.action() != null)
                throw new IllegalArgumentException("HUD cannot capture actions");
            boolean localVolume = node.kind() == UiDocument.Kind.SLIDER
                    && MediaView.VOICE_VOLUME.equals(node.tooltip());
            if (node.enabled() && interactive(node.kind()) && node.action() == null && !localVolume
                    && !(node.control() instanceof UiPreviewEditor editor && editor.bodyView()!=null))
                throw new IllegalArgumentException(
                        "Interactive component requires a registered action");
            if (node.control() instanceof UiDocument.VirtualPage && node.action() == null)
                throw new IllegalArgumentException("Paged list requires a range action");
            if (node.kind() == UiDocument.Kind.LIST
                    && node.action() != null
                    && !(node.control() instanceof UiDocument.VirtualPage))
                throw new IllegalArgumentException("Only a paged list may register a range action");
            if (Set.of(
                            UiDocument.Kind.ICON,
                            UiDocument.Kind.ITEM_SLOT,
                            UiDocument.Kind.READ_ONLY_SLOT)
                    .contains(node.kind())) itemJson(node.text());
        }
    }

    public static boolean interactive(UiDocument.Kind kind) {
        return Set.of(
                        UiDocument.Kind.SCENE_OVERLAY,
                        UiDocument.Kind.SCROLL_LIST,
                            UiDocument.Kind.PREVIEW_EDITOR,
                        UiDocument.Kind.CARD,
                        UiDocument.Kind.BUTTON,
                        UiDocument.Kind.CHECKBOX,
                        UiDocument.Kind.TEXT_FIELD,
                        UiDocument.Kind.ITEM_SLOT,
                        UiDocument.Kind.NUMBER_FIELD,
                        UiDocument.Kind.SLIDER,
                        UiDocument.Kind.TOGGLE,
                        UiDocument.Kind.SEARCH,
                        UiDocument.Kind.MULTILINE,
                        UiDocument.Kind.LOCAL_DRAFT,
                        UiDocument.Kind.MEASURED_LIST,
                        UiDocument.Kind.ATTACHMENT_INPUT,
                        UiDocument.Kind.DROPDOWN,
                        UiDocument.Kind.RADIO)
                .contains(kind);
    }

    public static boolean actionValue(UiDocument.Node node, String value) {
        if (value == null || value.length() > 4096) return false;
        return switch (node.kind()) {
            case MAP -> node.action() != null && ((UiMap.Scene) node.control()).accepts(value);
            case BLOCK_SCENE -> node.action() != null && ((UiBlockScene) node.control()).accepts(value);
            case SCENE_OVERLAY -> ((UiSceneOverlay)node.control()).accepts(value);
            case SCROLL_LIST -> ((UiScrollList) node.control()).accepts(value);
            case PREVIEW_EDITOR -> ((UiPreviewEditor) node.control()).accepts(value);
            case DROPDOWN, RADIO ->
                    ((UiDocument.Choice) node.control())
                            .options().stream()
                                    .anyMatch(
                                            option ->
                                                    option.enabled()
                                                            && option.value().equals(value));
            case GRAPH -> {
                if (!(node.control() instanceof UiDocument.Graph graph) || !graph.movable())
                    yield false;
                try {
                    var move = UiGraphs.Move.parse(value);
                    yield node.children().stream()
                            .anyMatch(child -> child.enabled() && child.key().equals(move.key()));
                } catch (IllegalArgumentException invalid) {
                    yield false;
                }
            }
            case ROW -> node.control() instanceof UiDocument.Selection && value.isEmpty();
            case BUTTON, CARD -> value.isEmpty();
            case CHECKBOX, TOGGLE -> Set.of("true", "false").contains(value);
            case ITEM_SLOT -> Set.of("L", "R").contains(value);
            case NUMBER_FIELD, SLIDER -> {
                if (value.length() > 64) yield false;
                try {
                    yield ((UiDocument.Numeric) node.control()).accepts(Double.parseDouble(value));
                } catch (NumberFormatException e) {
                    yield false;
                }
            }
            case LIST -> {
                if (!(node.control() instanceof UiDocument.VirtualPage page)) yield false;
                try {
                    var range = Uis.PageRequest.parse(value);
                    yield range.generation() == page.generation()
                            && range.start() <= Math.max(0, page.total() - page.pageSize());
                } catch (IllegalArgumentException e) {
                    yield false;
                }
            }
            case TEXT_FIELD, SEARCH, MULTILINE -> true;
            case LOCAL_DRAFT -> value.equals("START") || value.equals("STOP")
                    || value.startsWith("S:") && ((UiDraft) node.control()).accepts(value.substring(2));
            case CHAT_TOOLBAR -> value.equals("OPEN") || value.equals("CLOSE")
                    || ChatSurface.INLINE.equals(node.tooltip()) && value.startsWith("MEDIA:")
                    && ((ChatSurface) node.control()).entryMedia().containsKey(value.substring("MEDIA:".length()));
            case MEDIA_VIEW -> MediaView.PREVIEW_BUTTON.equals(node.tooltip()) && value.isEmpty();
            case ATTACHMENT_INPUT -> AttachmentInput.validId(value);
            case MEASURED_LIST -> {
                try { yield ((MeasuredList) node.control()).accepts(MeasuredList.Request.parse(value)); }
                catch (IllegalArgumentException invalid) { yield false; }
            }
            default -> false;
        };
    }

    public static void itemJson(String text) {
        if (text.length() > 4096) throw new IllegalArgumentException("UI item description limit");
        int depth = 0;
        boolean quoted = false, escape = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (escape) {
                    escape = false;
                    continue;
                }
                if (c == '\\') escape = true;
                else if (c == '"') quoted = false;
                continue;
            }
            if (c == '"') {
                quoted = true;
                continue;
            }
            if (c == '{' || c == '[') {
                if (++depth > 24) throw new IllegalArgumentException("UI item nesting limit");
            } else if (c == '}' || c == ']') {
                if (--depth < 0) throw new IllegalArgumentException("Unbalanced UI item");
            }
        }
        if (depth != 0 || quoted) throw new IllegalArgumentException("Incomplete UI item");
    }
}
