package dev.expertbridge.api;

import java.util.*;

/** Small optional authoring builder. build() always produces a validated immutable node. */
public final class UiNodes {
    private UiNodes() {}

    public static Builder node(String key, UiDocument.Kind kind) {
        return new Builder(key, kind);
    }

    public static final class Builder {
        private final String key;
        private final UiDocument.Kind kind;
        private double x, y, width = 120, height = 18;
        private String text = "", tooltip = "";
        private ActionId action;
        private boolean enabled = true;
        private UiDocument.Control control;
        private final List<UiDocument.Node> children = new ArrayList<>();

        private Builder(String key, UiDocument.Kind kind) {
            this.key = Objects.requireNonNull(key);
            this.kind = Objects.requireNonNull(kind);
        }

        public Builder at(double x, double y) {
            this.x = x;
            this.y = y;
            return this;
        }

        public Builder size(double width, double height) {
            this.width = width;
            this.height = height;
            return this;
        }

        public Builder text(String text) {
            this.text = Objects.requireNonNull(text);
            return this;
        }

        public Builder tooltip(String tooltip) {
            this.tooltip = Objects.requireNonNull(tooltip);
            return this;
        }

        public Builder action(ActionId action) {
            this.action = Objects.requireNonNull(action);
            return this;
        }

        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder sceneOverlay(UiSceneOverlay overlay){control=Objects.requireNonNull(overlay);return this;}
        public Builder localFolder(UiLocalFolder folder){control=Objects.requireNonNull(folder);return this;}
        public Builder scrollList(UiScrollList list) { control=Objects.requireNonNull(list); return this; }
        public Builder map(UiMap.Scene scene) { control = Objects.requireNonNull(scene); return this; }
        public Builder blockScene(UiBlockScene scene) { control = Objects.requireNonNull(scene); return this; }

        public Builder draft(UiDraft draft) {
            control = Objects.requireNonNull(draft);
            return this;
        }

        public Builder chatToolbar(ChatSurface surface) {
            control = Objects.requireNonNull(surface);
            return this;
        }

        public Builder measuredList(MeasuredList list) {
            control = Objects.requireNonNull(list);
            return this;
        }

        public Builder media(MediaView media) {
            control = Objects.requireNonNull(media);
            return this;
        }

        public Builder voiceParticipant(UiVoiceParticipant participant) {
            control = Objects.requireNonNull(participant);
            return this;
        }

        public Builder liveVideo(UiLiveVideo video) {
            control = Objects.requireNonNull(video);
            return this;
        }

        public Builder attachment(AttachmentInput input) {
            control = Objects.requireNonNull(input);
            return this;
        }

        public Builder itemGrid(UiItemGrid grid) {
            control = Objects.requireNonNull(grid);
            return this;
        }

        public Builder styledWindow(UiStyledWindow style) { control=Objects.requireNonNull(style); return this; }
        public Builder hudProgram(UiHudProgram program) { control = Objects.requireNonNull(program); return this; }
        public Builder voiceRoster(UiVoiceRoster roster) { control = Objects.requireNonNull(roster); return this; }

        public Builder previewEditor(UiPreviewEditor editor) {
            control = Objects.requireNonNull(editor); return this;
        }

        public Builder radial(UiRadial radial) {
            control = Objects.requireNonNull(radial);
            return this;
        }

        public Builder choices(List<UiDocument.Option> options, String selected) {
            control = new UiDocument.Choice(options, selected);
            return this;
        }

        public Builder graph(List<UiDocument.Link> links, boolean movable) {
            control = new UiDocument.Graph(links, movable);
            return this;
        }

        public Builder selected(boolean selected) {
            control = new UiDocument.Selection(selected);
            return this;
        }

        public Builder buttonState(boolean selected) {
            control = new UiDocument.ButtonState(selected);
            return this;
        }

        public Builder actionVisual(
                boolean selected, String target, String fallback, UiEffects.Reply reply) {
            control = new UiEffects.Button(selected, target, fallback, Optional.ofNullable(reply));
            return this;
        }

        public Builder actionVisual(
                boolean selected,
                String target,
                String fallback,
                String symbol,
                UiEffects.Reply reply) {
            control =
                    new UiEffects.Button(
                            selected, target, fallback, symbol, Optional.ofNullable(reply));
            return this;
        }

        public Builder actionReplies(List<UiEffects.Receipt> replies) {
            control = new UiEffects.Replies(replies);
            width = 0;
            height = 0;
            enabled = false;
            return this;
        }

        public Builder metric(double value, int precision, String unit, int transitionMillis) {
            control = new UiMetric(value, precision, unit, transitionMillis);
            return this;
        }

        public Builder presentation(UiPresentation presentation) {
            control = Objects.requireNonNull(presentation);
            return this;
        }

        public Builder adaptive(
                String primary, String secondary, int twoColumnsAt, int threeColumnsAt) {
            control = new UiDocument.Adaptive(primary, secondary, twoColumnsAt, threeColumnsAt);
            return this;
        }

        public Builder insets(int left, int top, int right, int bottom, int gap) {
            control = new UiInsets(left, top, right, bottom, gap);
            return this;
        }

        public Builder entityPreview(UiEntityPreview preview) {
            control = Objects.requireNonNull(preview);
            return this;
        }

        public Builder entityAim(UiEntityAim aim) {
            control = Objects.requireNonNull(aim);
            return this;
        }

        public Builder card(UiCard card) {
            control = Objects.requireNonNull(card);
            return this;
        }

        public Builder actorScene(UiActorScene scene) {
            control = Objects.requireNonNull(scene);
            return this;
        }

        public Builder playerPortrait(UiPlayerPortrait portrait) {
            control = Objects.requireNonNull(portrait);
            return this;
        }

        public Builder mesh(UiMesh.Scene scene) {
            control = Objects.requireNonNull(scene);
            return this;
        }

        public Builder canvas(UiCanvas.Scene scene) {
            control = Objects.requireNonNull(scene);
            return this;
        }

        public Builder checked(boolean checked) {
            control = new UiDocument.Toggle(checked);
            return this;
        }

        public Builder number(double value, double minimum, double maximum, double step) {
            control = new UiDocument.Numeric(value, minimum, maximum, step);
            return this;
        }

        public Builder page(int total, int start, int pageSize, int rowHeight) {
            control = new UiDocument.VirtualPage(total, start, pageSize, rowHeight);
            return this;
        }

        public Builder page(int total, int start, int pageSize, int rowHeight, long generation) {
            control = new UiDocument.VirtualPage(total, start, pageSize, rowHeight, generation);
            return this;
        }

        public Builder add(UiDocument.Node... nodes) {
            children.addAll(List.of(nodes));
            return this;
        }

        public UiDocument.Node build() {
            var settings =
                    control != null
                            ? control
                            : kind == UiDocument.Kind.CHECKBOX || kind == UiDocument.Kind.TOGGLE
                                    ? new UiDocument.Toggle(false)
                                    : new UiDocument.Plain();
            return new UiDocument.Node(
                    key,
                    kind,
                    new UiDocument.Bounds(x, y, width, height),
                    text,
                    action,
                    enabled,
                    children,
                    settings,
                    tooltip);
        }
    }
}
