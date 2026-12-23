package dev.expertbridge.api;

import java.util.*;

/** Immutable, validated UI data. Contains no executable commands or platform objects. */
public record UiDocument(ActionId template, int schema, Node root, Surface surface, UiHudPlacement hudPlacement,
                         List<UiShortcut> shortcuts) {
    public static final int SCHEMA = UiBlockScene.SCHEMA, MAX_NODES = 1024, MAX_DEPTH = 24;
    public static final int MIN_SCHEMA = 9;
    public static final String VIEWPORT_WINDOW = "bridge.window/flat/viewport/1";
    public static final String COMPACT_WINDOW = "bridge.window/flat/compact/1";
    public static final String GROW = "bridge.layout/grow/1";

    public static boolean validOpaqueKey(String value) {
        return value != null && value.matches("[a-zA-Z0-9_.-]{1,96}");
    }

    static void requireOpaqueKey(String value) {
        if (!validOpaqueKey(value)) throw new IllegalArgumentException("Invalid UI key");
    }

    public enum Surface {
        WINDOW,
        PLAYER_INVENTORY,
        HUD,
        CHAT_COMPOSER
    }

    public UiDocument(ActionId template, int schema, Node root) {
        this(template, schema, root, Surface.WINDOW);
    }

    public UiDocument(ActionId template, int schema, Node root, Surface surface) {
        this(template, schema, root, surface, null);
    }

    public UiDocument(ActionId template, int schema, Node root, Surface surface, UiHudPlacement hudPlacement) {
        this(template, schema, root, surface, hudPlacement, List.of());
    }

    /** Adds optional shortcuts. Older clients can still activate the same buttons normally. */
    public UiDocument withShortcuts(List<UiShortcut> shortcuts) {
        return new UiDocument(template, Math.max(schema, UiShortcut.SCHEMA), root, surface, hudPlacement, shortcuts);
    }

    public enum Kind {
        PANEL,
        ROW,
        COLUMN,
        TEXT,
        BUTTON,
        TEXT_FIELD,
        SCROLL,
        LIST,
        CHECKBOX,
        PROGRESS,
        ICON,
        ITEM_SLOT,
        READ_ONLY_SLOT,
        NUMBER_FIELD,
        SLIDER,
        TOGGLE,
        SEARCH,
        GRAPH,
        MULTILINE,
        DROPDOWN,
        RADIO,
        CANVAS,
        ADAPTIVE,
        METRIC,
        ACTION_FEEDBACK,
        CARD,
        ENTITY_PREVIEW,
        MESH,
        ACTOR_SCENE,
        PLAYER_PORTRAIT,
        RADIAL,
        PREVIEW_EDITOR,
        SCROLL_LIST,
        SCENE_OVERLAY,
        LOCAL_DRAFT,
        CHAT_TOOLBAR,
        MEASURED_LIST,
        MEDIA_VIEW,
        ATTACHMENT_INPUT,
        ITEM_GRID,
        LIVE_VIDEO,
        VOICE_PARTICIPANT,
        MAP,
        BLOCK_SCENE
    }

    public sealed interface Control
            permits Plain,
                    Toggle,
                    Numeric,
                    VirtualPage,
                    Selection,
                    Graph,
                    Choice,
                    ButtonState,
                    UiPresentation,
                    UiCanvas.Scene,
                    Adaptive,
                    UiEffects.Button,
                    UiEffects.Replies,
                    UiMetric,
                    UiCard,
                    UiEntityPreview,
                    UiInsets,
                    UiMesh.Scene,
                    UiActorScene,
                    UiPlayerPortrait,
                    UiEntityAim,
                    UiRadial,
                    UiPreviewEditor,
                    UiStyledWindow, UiScrollList, UiLocalFolder, UiSceneOverlay, UiHudProgram, UiDraft, ChatSurface, MeasuredList, UiBlockScene,
                    MediaView, AttachmentInput, UiItemGrid, UiLiveVideo, UiVoiceParticipant, UiVoiceRoster, UiMap.Scene {}

    /** One, two or three semantic panes selected by logical viewport width. */
    public record Adaptive(String primary, String secondary, int twoColumnsAt, int threeColumnsAt)
            implements Control {
        public Adaptive {
            if (primary == null
                    || secondary == null
                    || !primary.matches("[a-zA-Z0-9_.-]{1,96}")
                    || !secondary.matches("[a-zA-Z0-9_.-]{1,96}")
                    || primary.equals(secondary)
                    || twoColumnsAt < 256
                    || threeColumnsAt <= twoColumnsAt
                    || threeColumnsAt > 4096)
                throw new IllegalArgumentException("Invalid adaptive pane policy");
        }
    }

    public record ButtonState(boolean selected) implements Control {}

    /** A selectable table row; child cells remain read-only presentation. */
    public record Selection(boolean selected) implements Control {}

    public record Link(String from, String to) {
        public Link {
            if (from == null
                    || to == null
                    || !from.matches("[a-zA-Z0-9_.-]{1,96}")
                    || !to.matches("[a-zA-Z0-9_.-]{1,96}")
                    || from.equals(to)) throw new IllegalArgumentException("Invalid graph link");
        }
    }

    public record Graph(List<Link> links, boolean movable) implements Control {
        public Graph {
            links = List.copyOf(links);
            if (links.size() > 128 || new HashSet<>(links).size() != links.size())
                throw new IllegalArgumentException("Graph link budget/duplicate");
        }
    }

    public record Option(String value, String label, boolean enabled) {
        public Option {
            if (value == null
                    || !value.matches("[a-zA-Z0-9_.-]{1,96}")
                    || label == null
                    || label.length() > 256)
                throw new IllegalArgumentException("Invalid choice option");
        }
    }

    public record Choice(List<Option> options, String selected) implements Control {
        public Choice {
            options = List.copyOf(options);
            Objects.requireNonNull(selected);
            if (options.size() > 128
                    || options.stream().map(Option::value).distinct().count() != options.size()
                    || !selected.isEmpty()
                            && options.stream()
                                    .noneMatch(option -> option.value().equals(selected)))
                throw new IllegalArgumentException("Invalid choice set/selection");
        }
    }

    public record Plain() implements Control {}

    public record Toggle(boolean checked) implements Control {}

    /** A bounded loaded page of a larger server-owned data set; row children remain ordinary SDK nodes. */
    public record VirtualPage(
            int total, int start, int pageSize, int rowHeight, long generation, boolean failed)
            implements Control {
        public VirtualPage(int total, int start, int pageSize, int rowHeight) {
            this(total, start, pageSize, rowHeight, 0, false);
        }

        public VirtualPage(int total, int start, int pageSize, int rowHeight, long generation) {
            this(total, start, pageSize, rowHeight, generation, false);
        }

        public VirtualPage {
            if (total < 0
                    || total > 1_000_000
                    || start < 0
                    || start > Math.max(0, total - pageSize)
                    || pageSize < 1
                    || pageSize > 128
                    || rowHeight < 10
                    || rowHeight > 64
                    || generation < 0)
                throw new IllegalArgumentException("Invalid virtual list page");
        }

        public int count() {
            return Math.min(pageSize, total - start);
        }
    }

    public record Numeric(double value, double minimum, double maximum, double step)
            implements Control {
        public Numeric {
            if (!Double.isFinite(value)
                    || !Double.isFinite(minimum)
                    || !Double.isFinite(maximum)
                    || !Double.isFinite(step)
                    || Math.abs(minimum) > 1e9
                    || Math.abs(maximum) > 1e9
                    || minimum >= maximum
                    || step < 0
                    || step > maximum - minimum
                    || step > 0 && (maximum - minimum) / step > 1e6
                    || !valid(value, minimum, maximum, step))
                throw new IllegalArgumentException("Invalid numeric UI control");
        }

        private static boolean valid(double value, double minimum, double maximum, double step) {
            if (step == 0) return Double.isFinite(value) && value >= minimum && value <= maximum;
            double steps = (value - minimum) / step;
            return Double.isFinite(value)
                    && value >= minimum
                    && value <= maximum
                    && Math.abs(steps - Math.rint(steps)) < 1e-6;
        }

        public boolean accepts(double candidate) {
            return valid(candidate, minimum, maximum, step);
        }

        public double snap(double candidate) {
            if (step == 0) return Math.clamp(candidate, minimum, maximum);
            return Math.clamp(
                    minimum + Math.rint((candidate - minimum) / step) * step,
                    minimum,
                    minimum + Math.floor((maximum - minimum) / step + 1e-7) * step);
        }
    }

    public record Bounds(double x, double y, double width, double height) {
        public Bounds {
            if (!Double.isFinite(x)
                    || !Double.isFinite(y)
                    || !Double.isFinite(width)
                    || !Double.isFinite(height)
                    || width < 0
                    || height < 0
                    || Math.abs(x) > 32768
                    || Math.abs(y) > 32768
                    || width > 32768
                    || height > 32768) throw new IllegalArgumentException("Invalid UI bounds");
        }
    }

    public record Node(
            String key,
            Kind kind,
            Bounds bounds,
            String text,
            ActionId action,
            boolean enabled,
            List<Node> children,
            Control control,
            String tooltip) {
        public Node(
                String key,
                Kind kind,
                Bounds bounds,
                String text,
                ActionId action,
                boolean enabled,
                List<Node> children) {
            this(
                    key,
                    kind,
                    bounds,
                    text,
                    action,
                    enabled,
                    children,
                    kind == Kind.CHECKBOX || kind == Kind.TOGGLE ? new Toggle(false) : new Plain(),
                    "");
        }

        public Node {
            Objects.requireNonNull(key);
            Objects.requireNonNull(kind);
            Objects.requireNonNull(bounds);
            Objects.requireNonNull(text);
            children = List.copyOf(children);
            Objects.requireNonNull(control);
            Objects.requireNonNull(tooltip);
            if (tooltip.length() > 1024) throw new IllegalArgumentException("Tooltip limit");
            boolean appropriate =
                    switch (kind) {
                        case SCENE_OVERLAY -> control instanceof UiSceneOverlay;
                        case LOCAL_DRAFT -> control instanceof UiDraft;
                        case CHAT_TOOLBAR -> control instanceof ChatSurface;
                        case MEASURED_LIST -> control instanceof MeasuredList;
                        case MEDIA_VIEW -> control instanceof MediaView;
                        case LIVE_VIDEO -> control instanceof UiLiveVideo;
                        case VOICE_PARTICIPANT -> control instanceof UiVoiceParticipant;
                        case MAP -> control instanceof UiMap.Scene;
                        case BLOCK_SCENE -> control instanceof UiBlockScene;
                        case ATTACHMENT_INPUT -> control instanceof AttachmentInput;
                        case ITEM_GRID -> control instanceof UiItemGrid;
                        case SCROLL_LIST -> control instanceof UiScrollList;
                        case PREVIEW_EDITOR -> control instanceof UiPreviewEditor;
                        case RADIAL -> control instanceof UiRadial;
                        case ACTOR_SCENE -> control instanceof UiActorScene;
                        case PLAYER_PORTRAIT -> control instanceof UiPlayerPortrait;
                        case MESH -> control instanceof UiMesh.Scene;
                        case ENTITY_PREVIEW ->
                                control instanceof UiEntityPreview
                                        || control instanceof UiEntityAim;
                        case CARD -> control instanceof UiCard;
                        case ACTION_FEEDBACK -> control instanceof UiEffects.Replies;
                        case METRIC -> control instanceof UiMetric;
                        case ADAPTIVE -> control instanceof Adaptive;
                        case CANVAS -> control instanceof UiCanvas.Scene;
                        case DROPDOWN, RADIO -> control instanceof Choice;
                        case GRAPH -> control instanceof Graph;
                        case CHECKBOX, TOGGLE -> control instanceof Toggle;
                        case NUMBER_FIELD, SLIDER -> control instanceof Numeric;
                        default ->
                                control instanceof Plain
                                        || kind == Kind.LIST && control instanceof VirtualPage
                                        || kind == Kind.ROW && control instanceof Selection
                                        || kind == Kind.BUTTON
                                                && (control instanceof ButtonState
                                                        || control instanceof UiLocalFolder
                                                        || control instanceof UiEffects.Button)
                                        || (kind == Kind.COLUMN || kind == Kind.PANEL)
                                                && (control instanceof UiPresentation
                                                        || control instanceof UiStyledWindow
                                                        || control instanceof UiHudProgram
                                                        || kind == Kind.PANEL && control instanceof UiVoiceRoster
                                                        || control instanceof UiInsets);
                    };
            if (!appropriate) throw new IllegalArgumentException("UI control type mismatch");
            if (kind == Kind.LOCAL_DRAFT && (!children.isEmpty() || action == null))
                throw new IllegalArgumentException("A local draft requires a submit action and is a leaf");
            if (kind == Kind.MEASURED_LIST && (!children.isEmpty() || action == null || bounds.width() < 36 || bounds.height() < 20))
                throw new IllegalArgumentException("A measured list requires a data action and is a leaf");
            boolean previewButton = kind == Kind.MEDIA_VIEW && MediaView.PREVIEW_BUTTON.equals(tooltip);
            if ((kind == Kind.MEDIA_VIEW || kind == Kind.LIVE_VIDEO)
                    && (!children.isEmpty() || (action != null) != previewButton || bounds.width() < 24 || bounds.height() < 18))
                throw new IllegalArgumentException("Invalid media rectangle or preview action");
            if (kind == Kind.VOICE_PARTICIPANT && (!children.isEmpty() || action != null
                    || bounds.width() < 60 || bounds.height() < 14 || text.isBlank()))
                throw new IllegalArgumentException("Invalid local voice participant control");
            if (kind == Kind.ATTACHMENT_INPUT && (!children.isEmpty() || action == null || bounds.width() < 84 || bounds.height() < 44))
                throw new IllegalArgumentException("Attachment input requires an action and a preview rectangle");
            if (control instanceof UiItemGrid grid && (bounds.width() < grid.columns() * 18 || bounds.height() < grid.rows() * 18))
                throw new IllegalArgumentException("Item grid does not fit its bounds");
            if (kind == Kind.CHAT_TOOLBAR && (children.size() > 5 || action == null || children.stream().anyMatch(
                    child -> child.kind() != Kind.BUTTON && child.kind() != Kind.DROPDOWN
                            || child.action() == null || !child.children().isEmpty() || child.text().isBlank())))
                throw new IllegalArgumentException("A chat toolbar requires a lifecycle action and up to five buttons");
            if (kind == Kind.CHAT_TOOLBAR && children.stream().filter(child -> child.kind() == Kind.DROPDOWN).count() > 1)
                throw new IllegalArgumentException("A chat toolbar supports one dropdown");
            if (control instanceof ChatSurface toolbar && !toolbar.windowButton().isEmpty()
                    && children.stream().noneMatch(child -> child.key().equals(toolbar.windowButton())))
                throw new IllegalArgumentException("Unknown chat window button");
            if (kind == Kind.ACTION_FEEDBACK
                    && (!text.isEmpty()
                            || bounds.width() != 0
                            || bounds.height() != 0
                            || action != null))
                throw new IllegalArgumentException("Action feedback is nonvisual data");
            if (control instanceof Adaptive a
                    && (children.size() < 2
                            || children.size() > 3
                            || children.stream().anyMatch(n -> n.kind() != Kind.SCROLL)
                            || children.stream().noneMatch(n -> n.key().equals(a.primary()))
                            || children.stream().noneMatch(n -> n.key().equals(a.secondary()))))
                throw new IllegalArgumentException(
                        "Adaptive layout requires two or three named scroll panes");
            if (kind == Kind.RADIAL && (((UiRadial)control).sectors(children.size()) < 2 || ((UiRadial)control).sectors(children.size()) > 12
                    || children.stream().anyMatch(n -> n.kind() != Kind.BUTTON
                        || !(n.control() instanceof Plain) || n.text().length() > 160)))
                throw new IllegalArgumentException("Radial requires 2..12 plain button sectors");
            if(control instanceof UiRadial radial&&radial.chrome()!=null){int first=radial.sectors(children.size());for(int i=0;i<radial.chrome().buttons().size();i++)if(!children.get(first+i).key().equals(radial.chrome().buttons().get(i)))throw new IllegalArgumentException("Radial auxiliary order");}
            if (kind == Kind.RADIO
                    && (bounds.width() < 64 || bounds.height() < (text.isBlank() ? 20 : 34)))
                throw new IllegalArgumentException("Radio viewport needs one readable row");
            if (control instanceof Graph graph) {
                var keys = new HashSet<String>();
                for (var child : children) {
                    if (!keys.add(child.key())
                            || child.kind() != Kind.BUTTON
                            || child.action() == null
                            || Math.abs(child.bounds().x()) > 4096
                            || Math.abs(child.bounds().y()) > 4096
                            || child.bounds().width() < 16
                            || child.bounds().height() < 14
                            || child.bounds().width() > 512
                            || child.bounds().height() > 24)
                        throw new IllegalArgumentException(
                                "Graph nodes must be bounded native action buttons");
                }
                if (children.size() > 64
                        || graph.links().stream()
                                .anyMatch(
                                        link ->
                                                !keys.contains(link.from())
                                                        || !keys.contains(link.to()))
                        || graph.movable() != (action != null))
                    throw new IllegalArgumentException("Graph links/drag action mismatch");
            }
            if (control instanceof Selection
                    && (action == null
                            || children.isEmpty()
                            || children.stream()
                                    .anyMatch(
                                            n -> n.kind() != Kind.TEXT || !n.children().isEmpty())))
                throw new IllegalArgumentException(
                        "Selectable rows require an action and plain text cells");
            if (control instanceof VirtualPage page
                    && (children.size() != page.count()
                            || children.stream()
                                    .anyMatch(
                                            n ->
                                                    n.bounds().y() != 0
                                                            || n.bounds().height()
                                                                    != page.rowHeight())))
                throw new IllegalArgumentException(
                        "Virtual list rows must match the declared page and row height");
            if (!key.matches("[a-zA-Z0-9_.-]{1,96}"))
                throw new IllegalArgumentException("Invalid UI key");
            if (kind == Kind.PROGRESS) {
                double fraction;
                try {
                    fraction = Double.parseDouble(text);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Invalid progress fraction", e);
                }
                if (!Double.isFinite(fraction) || fraction < 0 || fraction > 1)
                    throw new IllegalArgumentException("Progress outside 0..1");
            }
            if (text.length() > 4096 || children.size() > MAX_NODES)
                throw new IllegalArgumentException("UI node limit");
            if (action != null
                    && !previewButton
                    && !(kind == Kind.ROW && control instanceof Selection)
                    && !Set.of(
                                    Kind.CARD,
                                    Kind.BUTTON,
                                    Kind.TEXT_FIELD,
                                    Kind.CHECKBOX,
                                    Kind.ITEM_SLOT,
                                    Kind.NUMBER_FIELD,
                                    Kind.SLIDER,
                                    Kind.TOGGLE,
                                    Kind.SEARCH,
                                    Kind.LIST,
                                    Kind.GRAPH,
                                    Kind.MAP, Kind.BLOCK_SCENE,
                                    Kind.MULTILINE,
                                    Kind.LOCAL_DRAFT,
                                    Kind.CHAT_TOOLBAR,
                                    Kind.MEASURED_LIST,
                                    Kind.ATTACHMENT_INPUT,
                                    Kind.DROPDOWN,
                                    Kind.RADIO,
                                    Kind.PREVIEW_EDITOR, Kind.SCROLL_LIST, Kind.SCENE_OVERLAY)
                            .contains(kind))
                throw new IllegalArgumentException("Noninteractive node has action");
            if (kind == Kind.CANVAS
                    && (children.size() > 65
                            || children.stream()
                                    .anyMatch(
                                            n ->
                                                    n.kind() != Kind.BUTTON
                                                                    && n.kind() != Kind.CANVAS
                                                            || n.kind() == Kind.CANVAS
                                                                    && !n.children().isEmpty()
                                                            || n.bounds().width() > 4096
                                                            || n.bounds().height() > 4096
                                                            || n.kind() == Kind.BUTTON
                                                                    && (n.bounds().width() < 14
                                                                            || n.bounds().height()
                                                                                    < 14))))
                throw new IllegalArgumentException(
                        "Canvas children must be bounded point buttons or one-level decorative layers");
            if (!children.isEmpty()
                    && switch (kind) {
                        case PANEL, ROW, COLUMN, SCROLL, LIST, GRAPH, ADAPTIVE, CANVAS, RADIAL, SCENE_OVERLAY,
                                CHAT_TOOLBAR -> false;
                        default -> true;
                    }) throw new IllegalArgumentException("Leaf component has children");
        }

        public static Node leaf(String key, Kind kind, Bounds bounds, String text) {
            return new Node(key, kind, bounds, text, null, true, List.of());
        }
    }

    public UiDocument {
        Objects.requireNonNull(template);
        Objects.requireNonNull(root);
        Objects.requireNonNull(surface);
        shortcuts = List.copyOf(shortcuts);
        if (schema < MIN_SCHEMA || schema > SCHEMA)
            throw new IllegalArgumentException("Unsupported UI schema");
        if (hudPlacement != null && (surface != Surface.HUD || schema < UiHudPlacement.SCHEMA))
            throw new IllegalArgumentException("HUD placement requires UI schema 41 and the HUD surface");
        if (hudPlacement != null && hudPlacement.position() != null && schema < UiHudPlacement.POSITION_SCHEMA)
            throw new IllegalArgumentException("Custom HUD positions require UI schema 46");
        if (root.control() instanceof UiVoiceRoster && hudPlacement == null)
            throw new IllegalArgumentException("Voice HUD requires placement");
        if ((surface == Surface.CHAT_COMPOSER) != (root.kind() == Kind.CHAT_TOOLBAR))
            throw new IllegalArgumentException("A chat toolbar requires the chat composer surface");
        if(surface==Surface.HUD&&root.control() instanceof UiStyledWindow&&schema<30)throw new IllegalArgumentException("Styled HUD requires UI30");
        if(root.control() instanceof UiHudProgram&&(surface!=Surface.HUD||!root.children().isEmpty()))throw new IllegalArgumentException("HUD program surface/root");
        validate(root, template.value().split(":", 2)[0], new HashSet<>(), 1, schema, surface);
        if (!shortcuts.isEmpty()) validateShortcuts(root, surface, schema, shortcuts);
    }

    private static void validateShortcuts(Node root, Surface surface, int schema, List<UiShortcut> shortcuts) {
        if (surface != Surface.WINDOW || root.kind() == Kind.RADIAL
                || schema < UiShortcut.SCHEMA || shortcuts.size() > UiShortcut.MAX_PER_WINDOW)
            throw new IllegalArgumentException("UI shortcut surface, schema or count");
        var index = new HashMap<String, Node>();
        index(root, index);
        record Chord(char key, UiShortcut.Modifier modifier, boolean shift) {}
        var chords = new HashSet<Chord>();
        for (var shortcut : shortcuts) {
            var button = index.get(shortcut.button());
            if (!shortcutButton(button))
                throw new IllegalArgumentException("UI shortcut requires a button with an action");
            var chord = new Chord(shortcut.key(), shortcut.modifier(), shortcut.shift());
            if (!chords.add(chord)) throw new IllegalArgumentException("Duplicate UI shortcut chord");
        }
    }

    static boolean shortcutButton(Node node) {
        return node != null && node.kind() == Kind.BUTTON && node.action() != null;
    }

    private static void validate(Node node, String owner, Set<String> keys, int depth, int schema, Surface surface) {
        if (depth > MAX_DEPTH || !keys.add(node.key()) || keys.size() > MAX_NODES)
            throw new IllegalArgumentException("UI depth, count or duplicate key");
        if (node.action() != null && !node.action().value().split(":", 2)[0].equals(owner))
            throw new IllegalArgumentException("Foreign action namespace");
        if (node.kind() == Kind.LOCAL_DRAFT && schema < 33)
            throw new IllegalArgumentException("Local drafts require UI schema 33");
        if (schema < ChatSurface.INLINE_SCHEMA && inlineChat(node))
            throw new IllegalArgumentException("Inline chat requires UI schema 39");
        if (node.kind() == Kind.MAP && (schema < UiMap.SCHEMA || surface != Surface.WINDOW))
            throw new IllegalArgumentException("Map requires a UI schema 40 window");
        if (node.kind() == Kind.BLOCK_SCENE && (schema < UiBlockScene.SCHEMA || surface != Surface.WINDOW
                || node.bounds().width() < 32 || node.bounds().height() < 32
                || node.bounds().width() > 512 || node.bounds().height() > 512
                || node.action() == null && ((UiBlockScene) node.control()).cells().stream().anyMatch(UiBlockScene.Cell::article)))
            throw new IllegalArgumentException("Invalid block scene window");
        if (schema < MediaView.PINNED_HTTPS_SCHEMA && pinnedMedia(node))
            throw new IllegalArgumentException("Pinned HTTPS media requires UI schema 38");
        if (schema < MeasuredList.MEDIA_COLLECTION_SCHEMA && measuredMediaCollection(node))
            throw new IllegalArgumentException("Measured row media collections require schema 45");
        if (schema < MediaView.FILE_SCHEMA && fileMedia(node))
            throw new IllegalArgumentException("File attachments require UI schema 44");
        if (schema < 37 && schema37(node))
            throw new IllegalArgumentException("This layout requires UI schema 37");
        if (node.kind() == Kind.CHAT_TOOLBAR && (depth != 1 || schema < 33))
            throw new IllegalArgumentException("Chat toolbar requires schema 33 and root placement");
        if (schema < MeasuredList.TEXT_LAYOUT_SCHEMA && node.control() instanceof MeasuredList list && list.textLayout() != null)
            throw new IllegalArgumentException("Measured text layout requires UI schema 47");
        if (node.control() instanceof MeasuredList list && list.textLayout() != null && !list.textLayout().font().isEmpty()
                && !list.textLayout().font().startsWith(owner + ":"))
            throw new IllegalArgumentException("Measured text fonts must belong to their owner");
        if (node.control() instanceof UiVoiceRoster roster) {
            if (schema < UiVoiceRoster.SCHEMA || surface != Surface.HUD || depth != 1
                    || node.action() != null || !node.children().isEmpty())
                throw new IllegalArgumentException("Voice roster must be a passive HUD root");
            if (roster.style().appearance() != null && roster.style().appearance().fonts().stream()
                    .anyMatch(font -> !font.isEmpty() && !font.startsWith(owner + ":")))
                throw new IllegalArgumentException("Voice HUD fonts must belong to its owner");
        }
        if (node.control() instanceof MeasuredList list && (schema < 33 || list.rows().stream()
                .flatMap(row -> row.menu().items().stream()).anyMatch(item -> !item.localCopy()
                        && !item.action().value().startsWith(owner + ":"))))
            throw new IllegalArgumentException("Measured list schema or action ownership");
        if ((node.kind() == Kind.MEDIA_VIEW || node.kind() == Kind.ATTACHMENT_INPUT || node.kind() == Kind.ITEM_GRID) && schema < 33)
            throw new IllegalArgumentException("Media view requires UI schema 33");
        if (node.kind() == Kind.VOICE_PARTICIPANT && schema < 36)
            throw new IllegalArgumentException("Voice participant controls require UI schema 36");
        if (node.kind() == Kind.LIVE_VIDEO && schema < 34)
            throw new IllegalArgumentException("Live video requires UI schema 34");
        if (node.control() instanceof UiLiveVideo video && video.overlayOnClose() && schema < 35)
            throw new IllegalArgumentException("Floating video requires UI schema 35");
        if (node.control() instanceof UiPresentation presentation && presentation.extended() && schema < 33)
            throw new IllegalArgumentException("Window effects require UI schema 33");
        if (node.control() instanceof UiPresentation presentation && presentation.scalePercent() != 100
                && (schema < UiPresentation.SCALE_SCHEMA || depth != 1 || surface != Surface.WINDOW))
            throw new IllegalArgumentException("Interface scaling requires a UI schema 46 window root");
        if (node.control() instanceof UiPresentation presentation && presentation.appearance() != null) {
            if (schema < UiPresentation.APPEARANCE_SCHEMA || depth != 1)
                throw new IllegalArgumentException("Appearance requires a UI schema 43 surface root");
            if (presentation.appearance().fonts().stream().anyMatch(font -> !font.isEmpty() && !font.startsWith(owner + ":")))
                throw new IllegalArgumentException("UI fonts must belong to the surface owner");
        }
        if(node.control() instanceof UiHudProgram p){if(schema<32||depth!=1||p.contact()!=null&&!p.contact().owner().value().split(":",2)[0].equals(owner)||p.keyBindings().values().stream().anyMatch(a->!a.value().split(":",2)[0].equals(owner)))throw new IllegalArgumentException("HUD program schema/ownership/root");}
        if(node.control() instanceof UiStyledWindow w){var p=w.presentation();if(p.closeBinding()!=null&&!p.closeBinding().value().split(":",2)[0].equals(owner)||p.keyBindings().values().stream().anyMatch(a->!a.value().split(":",2)[0].equals(owner)))throw new IllegalArgumentException("Foreign presentation key action");}
        if(schema<30&&node.control() instanceof UiStyledWindow&&node.children().stream().anyMatch(n->n.kind()==Kind.PROGRESS))throw new IllegalArgumentException("Styled progress requires UI30");
        if(schema<30&&node.control() instanceof UiStyledWindow window&&window.presentation().extended())throw new IllegalArgumentException("Ellipsis requires UI30");
        if(schema<31&&node.control() instanceof UiScrollList list&&list.buttonRows()!=null)throw new IllegalArgumentException("Button rows require UI31");
        if(schema<29&&node.kind()==Kind.SCENE_OVERLAY)throw new IllegalArgumentException("Scene overlay requires UI29");
        if(node.control() instanceof UiLocalFolder folder&&(schema<28||!folder.relativePath().startsWith("mods/"+owner+"/")))throw new IllegalArgumentException("Local folder ownership/schema");
        if(schema<28&&node.control() instanceof UiRadial radial&&radial.chrome()!=null)throw new IllegalArgumentException("Radial chrome requires schema28");
        if(schema<28&&node.control() instanceof UiPreviewEditor editor&&editor.bodyView()!=null)throw new IllegalArgumentException("Body preview requires schema28");
        if (schema < 28 && node.control() instanceof UiStyledWindow styled && !styled.presentation().equals(UiWidgetPresentation.DEFAULT)) throw new IllegalArgumentException("Widget presentation requires schema 28");
        if (schema < 28 && node.kind() == Kind.SCROLL_LIST) throw new IllegalArgumentException("Scroll list requires schema 28");
        if (schema < 27 && node.control() instanceof Numeric number && number.step() == 0)
            throw new IllegalArgumentException("Continuous numeric requires schema 27");
        if (schema < 27 && node.control() instanceof UiStyledWindow)
            throw new IllegalArgumentException("Styled layout requires schema 27");
        if (schema < 26 && node.kind() == Kind.PREVIEW_EDITOR)
            throw new IllegalArgumentException("Preview editor requires schema 26");
        if (schema < 25 && node.kind() == Kind.RADIAL)
            throw new IllegalArgumentException("Radial requires UI schema 25");
        if (schema < 24 && node.control() instanceof UiEntityAim)
            throw new IllegalArgumentException("Directed actor requires UI schema 24");
        if (schema < 23 && node.kind() == Kind.CANVAS && !node.children().isEmpty())
            throw new IllegalArgumentException("Canvas hit areas require UI schema 23");
        if (schema < 20 && node.control() instanceof UiInsets)
            throw new IllegalArgumentException("Insets require UI schema 20");
        if (schema < 22 && (node.kind() == Kind.ACTOR_SCENE || node.kind() == Kind.PLAYER_PORTRAIT))
            throw new IllegalArgumentException("Actor scenes and portraits require UI schema 22");
        if (schema < 21 && node.kind() == Kind.MESH)
            throw new IllegalArgumentException("Meshes require UI schema 21");
        if (schema < 20 && node.kind() == Kind.ENTITY_PREVIEW)
            throw new IllegalArgumentException("Entity previews require UI schema 20");
        if (schema < 19 && node.kind() == Kind.CARD)
            throw new IllegalArgumentException("Illustrated cards require UI schema 19");
        if (schema < 18
                && (node.kind() == Kind.METRIC
                        || node.kind() == Kind.ACTION_FEEDBACK
                        || node.control() instanceof UiEffects.Button))
            throw new IllegalArgumentException("Metrics/action visuals require UI schema 18");
        if (schema < 17 && node.kind() == Kind.ADAPTIVE)
            throw new IllegalArgumentException("Adaptive layout requires UI schema 17");
        if (schema < 16
                && (node.kind() == Kind.CANVAS
                        || node.control() instanceof UiPresentation
                        || node.control() instanceof ButtonState))
            throw new IllegalArgumentException("Canvas/presentation require UI schema 16");
        if (schema < 15 && node.kind() == Kind.RADIO)
            throw new IllegalArgumentException("Radio groups require UI schema 15");
        if (schema < 14 && node.kind() == Kind.DROPDOWN)
            throw new IllegalArgumentException("Dropdowns require UI schema 14");
        if (schema < 13 && node.kind() == Kind.MULTILINE)
            throw new IllegalArgumentException("Multiline fields require UI schema 13");
        if (schema < 12 && node.control() instanceof Graph)
            throw new IllegalArgumentException("Graphs require UI schema 12");
        if (schema < 11 && node.control() instanceof Selection)
            throw new IllegalArgumentException("Selectable rows require UI schema 11");
        if (schema < 10 && node.control() instanceof VirtualPage)
            throw new IllegalArgumentException("Paged lists require UI schema 10");
        for (Node child : node.children()) validate(child, owner, keys, depth + 1, schema, surface);
    }

    public int minimumSchema() {
        int placementSchema = hudPlacement == null ? MIN_SCHEMA
                : hudPlacement.position() == null ? UiHudPlacement.SCHEMA : UiHudPlacement.POSITION_SCHEMA;
        if (surface == Surface.HUD && root.control() instanceof UiStyledWindow) placementSchema = Math.max(placementSchema, 30);
        return Math.max(placementSchema, minimumSchema(root));
    }

    UiDocument replaceControl(String key, Control control) {
        return new UiDocument(template, schema, replaceControl(root, key, control), surface, hudPlacement, shortcuts);
    }

    private static Node replaceControl(Node node, String key, Control control) {
        if (node.key().equals(key)) return new Node(node.key(), node.kind(), node.bounds(), node.text(), node.action(),
                node.enabled(), node.children(), control, node.tooltip());
        if (node.children().isEmpty()) return node;
        var children = node.children().stream().map(child -> replaceControl(child, key, control)).toList();
        return children.equals(node.children()) ? node : new Node(node.key(), node.kind(), node.bounds(), node.text(),
                node.action(), node.enabled(), children, node.control(), node.tooltip());
    }

    public static int minimumSchema(Kind kind) {
        return switch (kind) {
            case LOCAL_DRAFT, CHAT_TOOLBAR, MEASURED_LIST, MEDIA_VIEW, ATTACHMENT_INPUT, ITEM_GRID -> 33;
            case LIVE_VIDEO -> 34;
            case VOICE_PARTICIPANT -> 36;
            case MAP -> UiMap.SCHEMA;
            case BLOCK_SCENE -> UiBlockScene.SCHEMA;
            case ACTOR_SCENE, PLAYER_PORTRAIT -> 22;
            case MESH -> 21;
            case ENTITY_PREVIEW -> 20;
            case CARD -> 19;
            case METRIC, ACTION_FEEDBACK -> 18;
            case ADAPTIVE -> 17;
            case SCENE_OVERLAY -> 29;
            case SCROLL_LIST -> 28;
            case PREVIEW_EDITOR -> 26;
            case RADIAL -> 25;
            case GRAPH -> 12;
            case MULTILINE -> 13;
            case DROPDOWN -> 14;
            case RADIO -> 15;
            case CANVAS -> 16;
            default -> MIN_SCHEMA;
        };
    }

    private static boolean schema37(Node node) {
        return node.kind() == Kind.COLUMN && node.tooltip().equals(VIEWPORT_WINDOW)
                || node.kind() == Kind.LIVE_VIDEO && node.tooltip().equals(UiLiveVideo.SHARE_BUTTON)
                || node.control() instanceof AttachmentInput input && input.formats().contains(MediaView.Format.WAV)
                || node.control() instanceof MediaView media && media.content().format() == MediaView.Format.WAV
                || node.control() instanceof ChatSurface toolbar && (node.tooltip().equals(ChatSurface.SPLIT_TOOLBAR)
                        || node.children().stream().anyMatch(child -> child.kind() == Kind.DROPDOWN)
                        || toolbar.entryMedia().values().stream().anyMatch(media -> media.content().format() == MediaView.Format.WAV))
                || node.control() instanceof MeasuredList list && list.rows().stream().anyMatch(
                        row -> row.mediaViews().stream().anyMatch(view -> view.content().format() == MediaView.Format.WAV));
    }

    private static boolean inlineChat(Node node) {
        return node.control() instanceof ChatSurface toolbar
                && (node.tooltip().equals(ChatSurface.INLINE) || !toolbar.entryItems().isEmpty())
                || node.kind() == Kind.MEDIA_VIEW && node.tooltip().equals(MediaView.PREVIEW_BUTTON)
                || node.kind() == Kind.SLIDER && node.tooltip().equals(MediaView.VOICE_VOLUME);
    }

    private static boolean pinnedMedia(Node node) {
        return node.control() instanceof AttachmentInput input && input.origin().getRawFragment() != null
                || node.control() instanceof MediaView media && media.origin().getRawFragment() != null
                || node.control() instanceof ChatSurface toolbar
                        && toolbar.entryMedia().values().stream().anyMatch(media -> media.origin().getRawFragment() != null)
                || node.control() instanceof MeasuredList list && list.rows().stream().anyMatch(
                        row -> row.mediaViews().stream().anyMatch(view -> view.origin().getRawFragment() != null));
    }

    private static boolean fileMedia(Node node) {
        return node.control() instanceof AttachmentInput input && input.formats().contains(MediaView.Format.FILE)
                || node.control() instanceof MediaView media && media.content().format() == MediaView.Format.FILE
                || node.control() instanceof ChatSurface toolbar
                        && toolbar.entryMedia().values().stream().anyMatch(media -> media.content().format() == MediaView.Format.FILE)
                || node.control() instanceof MeasuredList list && list.rows().stream().anyMatch(
                        row -> row.mediaViews().stream().anyMatch(view -> view.content().format() == MediaView.Format.FILE));
    }

    public static boolean measuredMediaCollection(Node node) {
        return node.control() instanceof MeasuredList list && list.rows().stream().anyMatch(row -> !row.extraMedia().isEmpty());
    }

    private static int minimumSchema(Node node) {
        int required =
                Math.max(
                        minimumSchema(node.kind()),
                        node.control() instanceof UiPresentation p && p.scalePercent() != 100 ? UiPresentation.SCALE_SCHEMA :
                        node.control() instanceof UiPresentation p && p.appearance() != null ? UiPresentation.APPEARANCE_SCHEMA :
                        node.control() instanceof UiPresentation p && p.extended() ? 33 :
                        node.control() instanceof UiHudProgram ? 32 :
                        node.control() instanceof UiStyledWindow && node.children().stream().anyMatch(n->n.kind()==Kind.PROGRESS) ? 30 :
                        node.control() instanceof UiStyledWindow window && window.presentation().extended() ? 30 :
                        node.control() instanceof UiScrollList list&&list.buttonRows()!=null ? 31 :
                        node.control() instanceof UiLocalFolder ? 28 :
                        node.control() instanceof UiRadial radial&&radial.chrome()!=null ? 28 :
                        node.control() instanceof UiPreviewEditor editor && editor.bodyView()!=null ? 28 :
                        node.control() instanceof UiStyledWindow styled && !styled.presentation().equals(UiWidgetPresentation.DEFAULT) ? 28 : node.control() instanceof UiStyledWindow
                                || node.control() instanceof Numeric number && number.step() == 0
                                ? 27
                                : node.control() instanceof UiEntityAim
                                ? 24
                                : node.kind() == Kind.CANVAS && !node.children().isEmpty()
                                        ? 23
                                        : node.control() instanceof UiInsets
                                                ? 20
                                                : node.control() instanceof UiEffects.Button
                                                        ? 18
                                                        : node.control() instanceof UiPresentation
                                                                        || node.control()
                                                                                instanceof
                                                                                ButtonState
                                                                ? 16
                                                                : node.control()
                                                                                instanceof Selection
                                                                        ? 11
                                                                        : node.control()
                                                                                        instanceof
                                                                                        VirtualPage
                                                                                ? 10
                                                                                : MIN_SCHEMA);
        if (inlineChat(node)) required = Math.max(required, ChatSurface.INLINE_SCHEMA);
        if (pinnedMedia(node)) required = Math.max(required, MediaView.PINNED_HTTPS_SCHEMA);
        if (fileMedia(node)) required = Math.max(required, MediaView.FILE_SCHEMA);
        if (measuredMediaCollection(node)) required = Math.max(required, MeasuredList.MEDIA_COLLECTION_SCHEMA);
        if (node.control() instanceof MeasuredList list && list.textLayout() != null)
            required = Math.max(required, MeasuredList.TEXT_LAYOUT_SCHEMA);
        if (node.control() instanceof UiVoiceRoster) required = Math.max(required, UiVoiceRoster.SCHEMA);
        if (schema37(node)) required = Math.max(required, 37);
        if (node.control() instanceof UiLiveVideo video && video.overlayOnClose()) required = Math.max(required, 35);
        for (var child : node.children()) required = Math.max(required, minimumSchema(child));
        return required;
    }


    public Set<String> enabledKeys() {
        var keys = new HashSet<String>();
        enabledKeys(root, true, keys);
        return Set.copyOf(keys);
    }

    private static void enabledKeys(Node node, boolean parent, Set<String> keys) {
        boolean value = parent && node.enabled();
        if (value) keys.add(node.key());
        for (var child : node.children()) enabledKeys(child, value, keys);
    }

    public boolean enabled(String key) {
        return enabled(root, key, true);
    }

    private static boolean enabled(Node node, String key, boolean parent) {
        boolean value = parent && node.enabled();
        if (node.key().equals(key)) return value;
        for (var child : node.children()) if (enabled(child, key, value)) return true;
        return false;
    }

    public Map<String, Node> index() {
        var result = new LinkedHashMap<String, Node>();
        index(root, result);
        return Collections.unmodifiableMap(result);
    }

    private static void index(Node node, Map<String, Node> result) {
        result.put(node.key(), node);
        node.children().forEach(child -> index(child, result));
    }
}
