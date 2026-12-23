package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Logical UI snapshots. Platform framing/negotiation is separate; never send this directly as a plugin message. */
public final class UiWire {
    public static final int MAX_BYTES = 512 * 1024;

    public record Snapshot(
            UUID session, long epoch, long revision, UiDocument document, UUID screenContext, int backDepth) {
        public Snapshot(UUID session, long epoch, long revision, UiDocument document) {
            this(session, epoch, revision, document, null);
        }
        public Snapshot(UUID session, long epoch, long revision, UiDocument document, UUID screenContext) {
            this(session, epoch, revision, document, screenContext, 0);
        }

        public Snapshot {
            Objects.requireNonNull(session);
            Objects.requireNonNull(document);
            if (epoch < 0 || revision < 1)
                throw new IllegalArgumentException("Invalid UI revision");
            if ((document.surface() == UiDocument.Surface.PLAYER_INVENTORY)
                    != (screenContext != null))
                throw new IllegalArgumentException("Inventory screen context mismatch");
            if (backDepth < 0 || backDepth > 4 || backDepth != 0
                    && (document.schema() < 33 || document.surface() != UiDocument.Surface.WINDOW))
                throw new IllegalArgumentException("Window navigation depth");
        }
    }

    private UiWire() {}

    public static byte[] encode(Snapshot snapshot, int schema) {
        return encode(atSchema(snapshot, schema));
    }

    public static byte[] encode(Snapshot snapshot) {
        var bytes=new ByteArrayOutputStream();write(snapshot,bytes,new DataOutputStream(bytes));return bytes.toByteArray();
    }
    /** Exact synchronous admission using the same writer, without encoding text or allocating snapshot buffers. */
    public static int encodedSize(Snapshot snapshot){var bytes=new CountingBytes();write(snapshot,bytes,new SizeOutput(bytes));return bytes.size();}
    public static Snapshot atSchema(Snapshot snapshot, int schema) {
        if (schema == snapshot.document().schema()) return snapshot;
        return new Snapshot(snapshot.session(), snapshot.epoch(), snapshot.revision(),
                documentAtSchema(snapshot.document(), schema), snapshot.screenContext(), snapshot.backDepth());
    }

    static UiDocument documentAtSchema(UiDocument doc, int schema) {
        if (schema == doc.schema()) return doc;
        return new UiDocument(doc.template(), schema, doc.root(), doc.surface(), doc.hudPlacement(),
                schema >= UiShortcut.SCHEMA ? doc.shortcuts() : List.of());
    }
    private static void write(Snapshot snapshot,ByteArrayOutputStream bytes,DataOutputStream out){try{
            out.writeByte(1);
            out.writeLong(snapshot.session().getMostSignificantBits());
            out.writeLong(snapshot.session().getLeastSignificantBits());
            out.writeLong(snapshot.epoch());
            out.writeLong(snapshot.revision());
            text(out, snapshot.document().template().value());
            out.writeInt(snapshot.document().schema());
            out.writeByte(snapshot.document().surface().ordinal());
            out.writeBoolean(snapshot.screenContext() != null);
            if (snapshot.screenContext() != null) {
                out.writeLong(snapshot.screenContext().getMostSignificantBits());
                out.writeLong(snapshot.screenContext().getLeastSignificantBits());
            }
            if (snapshot.document().schema() >= UiHudPlacement.SCHEMA) {
                var placement = snapshot.document().hudPlacement();
                out.writeBoolean(placement != null);
                if (placement != null) {
                    out.writeByte(placement.anchor().ordinal());
                    out.writeByte(placement.priority());
                    out.writeShort(placement.width());
                    out.writeShort(placement.height());
                    out.writeByte(placement.margin());
                    if (snapshot.document().schema() >= UiHudPlacement.POSITION_SCHEMA) {
                        var position = placement.position();
                        out.writeBoolean(position != null);
                        if (position != null) {
                            out.writeByte(position.x());
                            out.writeByte(position.y());
                        }
                    }
                }
            }
            if (snapshot.document().schema() >= UiShortcut.SCHEMA) {
                var shortcuts = snapshot.document().shortcuts();
                out.writeByte(shortcuts.size());
                for (var shortcut : shortcuts) {
                    text(out, shortcut.button());
                    out.writeByte(shortcut.key());
                    out.writeByte(shortcut.modifier().ordinal());
                    out.writeBoolean(shortcut.shift());
                }
            }
            node(out, snapshot.document().root(), bytes);
            if (snapshot.backDepth() != 0) out.writeByte(snapshot.backDepth());
            out.flush();
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("UI snapshot budget");
        }catch(IOException e){throw new UncheckedIOException(e);}}
    private static final class CountingBytes extends ByteArrayOutputStream {
        CountingBytes(){super(0);}void add(int n){count=Math.addExact(count,n);}
        @Override public synchronized void write(int b){add(1);}
        @Override public synchronized void write(byte[] b,int off,int len){java.util.Objects.checkFromIndexSize(off,len,b.length);add(len);}
    }
    private static final class SizeOutput extends DataOutputStream {final CountingBytes bytes;SizeOutput(CountingBytes b){super(b);bytes=b;}}
    private static int utf8Size(String value){int n=0;for(int i=0;i<value.length();i++){char c=value.charAt(i);if(c<128)n++;else if(c<2048)n+=2;else if(Character.isHighSurrogate(c)&&i+1<value.length()&&Character.isLowSurrogate(value.charAt(i+1))){n+=4;i++;}else if(Character.isSurrogate(c))n++;else n+=3;}return n;}

    public static Snapshot decode(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("UI snapshot budget");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(bytes));
            if (in.readUnsignedByte() != 1)
                throw new IllegalArgumentException("UI protocol version");
            UUID session = new UUID(in.readLong(), in.readLong());
            long epoch = in.readLong(), revision = in.readLong();
            var template = new ActionId(text(in, 128));
            int schema = in.readInt();
            if (schema < UiDocument.MIN_SCHEMA || schema > UiDocument.SCHEMA)
                throw new IllegalArgumentException("UI schema version");
            int surface = in.readUnsignedByte();
            if (surface >= UiDocument.Surface.values().length)
                throw new IllegalArgumentException("UI surface");
            UUID screenContext = bool(in) ? new UUID(in.readLong(), in.readLong()) : null;
            UiHudPlacement placement = null;
            if (schema >= UiHudPlacement.SCHEMA && bool(in)) {
                int anchor = in.readUnsignedByte();
                var anchors = UiHudPlacement.Anchor.values();
                if (anchor >= anchors.length) throw new IllegalArgumentException("HUD anchor");
                int priority = in.readByte(), width = in.readUnsignedShort(), height = in.readUnsignedShort(), margin = in.readUnsignedByte();
                var position = schema >= UiHudPlacement.POSITION_SCHEMA && bool(in)
                        ? new UiHudPlacement.Position(in.readUnsignedByte(), in.readUnsignedByte()) : null;
                placement = new UiHudPlacement(anchors[anchor], priority, width, height, margin, position);
            }
            var shortcuts = schema >= UiShortcut.SCHEMA ? shortcuts(in) : List.<UiShortcut>of();
            var root = node(in, 1, new int[1]);
            int backDepth = 0;
            if (in.available() == 1) {
                backDepth = in.readUnsignedByte();
                if (backDepth == 0) throw new IllegalArgumentException("Empty window navigation extension");
            }
            if (in.available() != 0) throw new IllegalArgumentException("Trailing UI bytes");
            return new Snapshot(
                    session,
                    epoch,
                    revision,
                    new UiDocument(template, schema, root, UiDocument.Surface.values()[surface], placement, shortcuts),
                    screenContext, backDepth);
        } catch (IOException e) {
            throw new IllegalArgumentException("Truncated UI snapshot", e);
        }
    }

    private static List<UiShortcut> shortcuts(DataInputStream in) throws IOException {
        int count = in.readUnsignedByte();
        if (count > UiShortcut.MAX_PER_WINDOW) throw new IllegalArgumentException("UI shortcut count");
        if (count == 0) return List.of();
        var shortcuts = new ArrayList<UiShortcut>(count);
        var modifiers = UiShortcut.Modifier.values();
        for (int i = 0; i < count; i++) {
            String button = text(in, 96);
            char key = (char) in.readUnsignedByte();
            int modifier = in.readUnsignedByte();
            if (modifier >= modifiers.length) throw new IllegalArgumentException("UI shortcut modifier");
            shortcuts.add(new UiShortcut(button, key, modifiers[modifier], bool(in)));
        }
        return shortcuts;
    }

    private static void node(
            DataOutputStream out, UiDocument.Node node, ByteArrayOutputStream bytes)
            throws IOException {
        if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("UI snapshot budget");
        text(out, node.key());
        out.writeByte(node.kind().ordinal());
        var b = node.bounds();
        out.writeDouble(b.x());
        out.writeDouble(b.y());
        out.writeDouble(b.width());
        out.writeDouble(b.height());
        text(out, node.text());
        out.writeBoolean(node.action() != null);
        if (node.action() != null) text(out, node.action().value());
        out.writeBoolean(node.enabled());
        text(out, node.tooltip());
        if (node.control() instanceof UiDocument.Toggle toggle) {
            out.writeByte(1);
            out.writeBoolean(toggle.checked());
        } else if (node.control() instanceof UiDocument.Numeric number) {
            out.writeByte(2);
            out.writeDouble(number.value());
            out.writeDouble(number.minimum());
            out.writeDouble(number.maximum());
            out.writeDouble(number.step());
        } else if (node.control() instanceof UiDocument.VirtualPage page) {
            out.writeByte(3);
            out.writeInt(page.total());
            out.writeInt(page.start());
            out.writeInt(page.pageSize());
            out.writeInt(page.rowHeight());
            out.writeLong(page.generation());
            out.writeBoolean(page.failed());
        } else if (node.control() instanceof UiDocument.Selection selection) {
            out.writeByte(4);
            out.writeBoolean(selection.selected());
        } else if (node.control() instanceof UiMap.Scene map) {
            out.writeByte(44);
            UiMapWire.write(out, map);
        } else if (node.control() instanceof UiBlockScene scene) {
            out.writeByte(50);
            text(out, scene.id());
            out.writeByte(scene.view().ordinal());
            out.writeByte(scene.footprint().minX());
            out.writeByte(scene.footprint().maxX());
            out.writeByte(scene.footprint().minZ());
            out.writeByte(scene.footprint().maxZ());
            out.writeByte(scene.cells().size());
            for (var cell : scene.cells()) {
                out.writeByte(cell.x());
                out.writeByte(cell.y());
                out.writeByte(cell.z());
                out.writeFloat(cell.scale());
                text(out, cell.model());
                text(out, cell.label());
                out.writeBoolean(cell.article());
            }
        } else if (node.control() instanceof UiDocument.Graph graph) {
            out.writeByte(5);
            out.writeBoolean(graph.movable());
            out.writeShort(graph.links().size());
            for (var link : graph.links()) {
                text(out, link.from());
                text(out, link.to());
            }
        } else if (node.control() instanceof UiDocument.Choice choice) {
            out.writeByte(6);
            text(out, choice.selected());
            out.writeShort(choice.options().size());
            for (var option : choice.options()) {
                text(out, option.value());
                text(out, option.label());
                out.writeBoolean(option.enabled());
            }
        } else if (node.control() instanceof UiVoiceRoster roster) {
            out.writeByte(49);
            out.writeLong(roster.session().getMostSignificantBits());
            out.writeLong(roster.session().getLeastSignificantBits());
            out.writeLong(roster.elapsedSeconds());
            out.writeByte(roster.microphone().ordinal());
            out.writeByte(roster.listening().ordinal());
            out.writeByte(roster.members().size());
            for (var member : roster.members()) {
                out.writeLong(member.id().getMostSignificantBits());
                out.writeLong(member.id().getLeastSignificantBits());
                text(out, member.name());
                out.writeBoolean(member.transmitting());
                out.writeBoolean(member.speaking());
            }
            presentation(out, roster.style());
            out.writeBoolean(roster.style().appearance() != null);
            if (roster.style().appearance() != null) appearance(out, roster.style().appearance());
        } else if (node.control() instanceof UiPresentation p) {
            boolean scaled = p.scalePercent() != 100;
            out.writeByte(scaled ? 47 : p.appearance() != null ? 45 : p.extended() ? 39 : 7);
            presentation(out, p);
            if (scaled || p.extended() || p.appearance() != null) windowEffects(out, p);
            if (scaled) out.writeBoolean(p.appearance() != null);
            if (p.appearance() != null) appearance(out, p.appearance());
            if (scaled) out.writeByte(p.scalePercent());
        } else if (node.control() instanceof UiCanvas.Scene scene) {
            out.writeByte(8);
            scene(out, scene);
        } else if (node.control() instanceof UiDocument.ButtonState state) {
            out.writeByte(9);
            out.writeBoolean(state.selected());
        } else if (node.control() instanceof UiDocument.Adaptive a) {
            out.writeByte(10);
            text(out, a.primary());
            text(out, a.secondary());
            out.writeShort(a.twoColumnsAt());
            out.writeShort(a.threeColumnsAt());
        } else if (node.control() instanceof UiEffects.Button fx) {
            out.writeByte(11);
            out.writeBoolean(fx.selected());
            text(out, fx.target());
            text(out, fx.fallback());
            text(out, fx.symbol());
            out.writeBoolean(fx.reply().isPresent());
            if (fx.reply().isPresent()) {
                var r = fx.reply().get();
                out.writeLong(r.sequence());
                out.writeByte(r.outcome().ordinal());
                text(out, r.target());
                text(out, r.message());
            }
        } else if (node.control() instanceof UiMetric m) {
            out.writeByte(12);
            out.writeDouble(m.value());
            out.writeByte(m.precision());
            text(out, m.unit());
            out.writeShort(m.transitionMillis());
        } else if (node.control() instanceof UiEffects.Replies replies) {
            out.writeByte(13);
            out.writeByte(replies.receipts().size());
            for (var receipt : replies.receipts()) {
                text(out, receipt.source());
                visualReply(out, receipt.reply());
            }
        } else if (node.control() instanceof UiCard card) {
            out.writeByte(14);
            text(out, card.subtitle());
            text(out, card.badge());
            out.writeInt(card.tint());
            out.writeBoolean(card.selected());
            scene(out, card.emblem());
        } else if (node.control() instanceof UiEntityPreview preview) {
            out.writeByte(15);
            entityPreview(out, preview);
        } else if (node.control() instanceof UiInsets pad) {
            out.writeByte(16);
            out.writeByte(pad.left());
            out.writeByte(pad.top());
            out.writeByte(pad.right());
            out.writeByte(pad.bottom());
            out.writeByte(pad.gap());
        } else if (node.control() instanceof UiActorScene actor) {
            out.writeByte(18);
            entityPreview(out, actor.actor());
            mesh(out, actor.model());
            out.writeByte(actor.pose().ordinal());
        } else if (node.control() instanceof UiVoiceParticipant voice) {
            out.writeByte(42);
            out.writeLong(voice.channel().getMostSignificantBits());
            out.writeLong(voice.channel().getLeastSignificantBits());
            out.writeLong(voice.player().getMostSignificantBits());
            out.writeLong(voice.player().getLeastSignificantBits());
        } else if (node.control() instanceof UiPlayerPortrait portrait) {
            out.writeByte(19);
            out.writeLong(portrait.player().getMostSignificantBits());
            out.writeLong(portrait.player().getLeastSignificantBits());
            text(out, portrait.name());
            text(out, portrait.textures());
            text(out, portrait.signature());
        } else if (node.control() instanceof UiItemGrid grid) {
            out.writeByte(38);
            out.writeByte(grid.columns());
            out.writeByte(grid.slots().size());
            for (String item : grid.slots()) text(out, item);
        } else if (node.control() instanceof AttachmentInput input) {
            out.writeByte(37);
            text(out, input.origin().toString());
            text(out, input.path());
            text(out, input.bearer());
            out.writeLong(input.expiresAtMillis());
            out.writeInt(input.maximumBytes());
            int formats = 0;
            for (var format : input.formats()) formats |= 1 << format.ordinal();
            out.writeByte(formats);
        } else if (node.control() instanceof UiLiveVideo video) {
            out.writeByte(video.overlayOnClose() ? 41 : 40);
            out.writeLong(video.channel().getMostSignificantBits());
            out.writeLong(video.channel().getLeastSignificantBits());
            out.writeBoolean(video.source() != null);
            if (video.source() != null) {
                out.writeLong(video.source().getMostSignificantBits());
                out.writeLong(video.source().getLeastSignificantBits());
            }
        } else if (node.control() instanceof MediaView view) {
            out.writeByte(36);
            media(out, view);
        } else if (node.control() instanceof MeasuredList list) {
            boolean collections = UiDocument.measuredMediaCollection(node);
            var layout = list.textLayout();
            out.writeByte(layout != null ? 48 : collections ? 46 : 35);
            measured(out, list, collections || layout != null);
            if (layout != null) {
                text(out, layout.highlight());
                out.writeByte(layout.lineHeight());
                text(out, layout.font());
            }
        } else if (node.control() instanceof ChatSurface toolbar) {
            out.writeByte(toolbar.entryItems().isEmpty() ? 34 : 43);
            out.writeByte(toolbar.anchor().ordinal());
            text(out, toolbar.windowButton());
            out.writeByte(toolbar.entryMedia().size());
            for (var entry : new TreeMap<>(toolbar.entryMedia()).entrySet()) {
                text(out, entry.getKey());
                media(out, entry.getValue());
            }
            if (!toolbar.entryItems().isEmpty()) {
                out.writeByte(toolbar.entryItems().size());
                for (var entry : new TreeMap<>(toolbar.entryItems()).entrySet()) {
                    text(out, entry.getKey());
                    text(out, entry.getValue());
                }
            }
        } else if (node.control() instanceof UiDraft draft) {
            out.writeByte(33);
            text(out, draft.scope());
            out.writeShort(draft.maxUtf8Bytes());
            out.writeShort(draft.maxCodePoints());
            out.writeBoolean(draft.enterSubmits());
            text(out, draft.replyTo());
            out.writeByte(draft.stagedAttachments().size());
            for (var attachment : draft.stagedAttachments()) text(out, attachment);
        } else if (node.control() instanceof UiHudProgram hud) {
            out.writeByte(32);UiHudWire.write(out,hud);
        } else if (node.control() instanceof UiSceneOverlay overlay) {
            out.writeByte(29);UiSceneOverlayWire.write(out,overlay);
        } else if (node.control() instanceof UiLocalFolder folder) {
            out.writeByte(28);text(out,folder.relativePath());
        } else if (node.control() instanceof UiScrollList list) {
            out.writeByte(list.buttonRows()==null?24:31); scrollList(out,list);if(list.buttonRows()!=null){slice(out,list.buttonRows().background());out.writeByte(list.buttonRows().height());out.writeBoolean(list.buttonRows().wholeWindowWheel());}
        } else if (node.control() instanceof UiStyledWindow styled) {
            boolean extended=styled.presentation().extended();
            out.writeByte(extended?30:styled.presentation().equals(UiWidgetPresentation.DEFAULT)?23:25); styled(out,styled);
            if(!styled.presentation().equals(UiWidgetPresentation.DEFAULT)) presentation(out,styled.presentation(),extended);
        } else if (node.control() instanceof UiPreviewEditor editor) {
            out.writeByte(editor.bodyView()==null?22:26);
            previewEditor(out, editor);
            if(editor.bodyView()!=null){var v=editor.bodyView();out.writeFloat(v.scale());out.writeDouble(v.anchorX());out.writeDouble(v.anchorY());out.writeFloat(v.pointerOffsetX());out.writeFloat(v.pointerOffsetY());out.writeByte(v.arms());}
        } else if (node.control() instanceof UiRadial radial) {
            out.writeByte(radial.chrome()==null?21:27);
            text(out, radial.activation().value());
            out.writeShort(radial.diameter());
            out.writeDouble(radial.innerRadius());
            out.writeDouble(radial.outerRadius());
            out.writeInt(radial.timeoutMillis());
            text(out, radial.art().texture());
            text(out, radial.art().font());
            out.writeShort(radial.art().appearMillis());
            if(radial.chrome()!=null){text(out,radial.chrome().hint());out.writeByte(radial.chrome().buttons().size());for(var key:radial.chrome().buttons())text(out,key);slice(out,radial.chrome().panel());}
        } else if (node.control() instanceof UiEntityAim aim) {
            out.writeByte(20);
            entityPreview(out, aim.actor());
            text(out, aim.target());
            out.writeByte(aim.arm().ordinal());
            out.writeShort(aim.transitionMillis());
        } else if (node.control() instanceof UiMesh.Scene mesh) {
            out.writeByte(17);
            mesh(out, mesh);
        } else out.writeByte(0);
        out.writeShort(node.children().size());
        for (var child : node.children()) node(out, child, bytes);
    }

    private static UiDocument.Node node(DataInputStream in, int depth, int[] count)
            throws IOException {
        if (depth > UiDocument.MAX_DEPTH || ++count[0] > UiDocument.MAX_NODES)
            throw new IllegalArgumentException("UI tree limits");
        String key = text(in, 96);
        int kind = in.readUnsignedByte();
        if (kind >= UiDocument.Kind.values().length)
            throw new IllegalArgumentException("UI component type");
        var bounds =
                new UiDocument.Bounds(
                        in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble());
        String label = text(in, 4096);
        ActionId action = bool(in) ? new ActionId(text(in, 128)) : null;
        boolean enabled = bool(in);
        String tooltip = text(in, 1024);
        int tag = in.readUnsignedByte();
        UiDocument.Control control =
                switch (tag) {
                    case 0 -> new UiDocument.Plain();
                    case 1 -> new UiDocument.Toggle(bool(in));
                    case 2 ->
                            new UiDocument.Numeric(
                                    in.readDouble(),
                                    in.readDouble(),
                                    in.readDouble(),
                                    in.readDouble());
                    case 3 ->
                            new UiDocument.VirtualPage(
                                    in.readInt(),
                                    in.readInt(),
                                    in.readInt(),
                                    in.readInt(),
                                    in.readLong(),
                                    bool(in));
                    case 4 -> new UiDocument.Selection(bool(in));
                    case 5 -> graph(in);
                    case 6 -> choice(in);
                    case 7 -> presentation(in);
                    case 8 -> scene(in);
                    case 9 -> new UiDocument.ButtonState(bool(in));
                    case 10 ->
                            new UiDocument.Adaptive(
                                    text(in, 96),
                                    text(in, 96),
                                    in.readUnsignedShort(),
                                    in.readUnsignedShort());
                    case 11 -> effects(in);
                    case 12 ->
                            new UiMetric(
                                    in.readDouble(),
                                    in.readUnsignedByte(),
                                    text(in, 32),
                                    in.readUnsignedShort());
                    case 13 -> visualReplies(in);
                    case 14 ->
                            new UiCard(
                                    text(in, 96), text(in, 48), in.readInt(), bool(in), scene(in));
                    case 15 -> entityPreview(in);
                    case 16 ->
                            new UiInsets(
                                    in.readUnsignedByte(),
                                    in.readUnsignedByte(),
                                    in.readUnsignedByte(),
                                    in.readUnsignedByte(),
                                    in.readUnsignedByte());
                    case 17 -> mesh(in);
                    case 18 -> actorScene(in);
                    case 19 ->
                            new UiPlayerPortrait(
                                    new UUID(in.readLong(), in.readLong()),
                                    text(in, 16),
                                    text(in, 16384),
                                    text(in, 2048));
                    case 23 -> styled(in);
                    case 24 -> scrollList(in);
                    case 31 -> buttonRows(in);
                    case 25 -> presented(in,false);
                    case 30 -> presented(in,true);
                    case 26 -> bodyPreview(in);
                    case 22 -> previewEditor(in);
                    case 20 -> entityAim(in);
                    case 21 -> radial(in,false);
                    case 27 -> radial(in,true);
                    case 28 -> new UiLocalFolder(text(in,192));
                    case 29 -> UiSceneOverlayWire.read(in);
                    case 32 -> UiHudWire.read(in);
                    case 33 -> draft(in);
                    case 34, 43 -> chatSurface(in, tag == 43);
                    case 35 -> measured(in, false);
                    case 36 -> media(in);
                    case 37 -> attachment(in);
                    case 38 -> itemGrid(in);
                    case 39 -> windowEffects(in, false);
                    case 40, 41 -> new UiLiveVideo(new UUID(in.readLong(), in.readLong()),
                            bool(in) ? new UUID(in.readLong(), in.readLong()) : null, tag == 41);
                    case 42 -> new UiVoiceParticipant(new UUID(in.readLong(), in.readLong()),
                            new UUID(in.readLong(), in.readLong()));
                    case 44 -> UiMapWire.read(in);
                    case 45 -> windowEffects(in, true).withAppearance(appearance(in));
                    case 46 -> measured(in, true);
                    case 47 -> scaledWindow(in);
                    case 48 -> measuredText(in);
                    case 49 -> voiceRoster(in);
                    case 50 -> blockScene(in);
                    default -> throw new IllegalArgumentException("Unknown UI control properties");
                };
        int n = in.readUnsignedShort();
        if (n > UiDocument.MAX_NODES - count[0])
            throw new IllegalArgumentException("UI node count");
        var children = new ArrayList<UiDocument.Node>(n);
        for (int i = 0; i < n; i++) children.add(node(in, depth + 1, count));
        return new UiDocument.Node(
                key,
                UiDocument.Kind.values()[kind],
                bounds,
                label,
                action,
                enabled,
                children,
                control,
                tooltip);
    }

    private static UiEntityAim entityAim(DataInputStream in) throws IOException {
        var actor = entityPreview(in);
        String target = text(in, 96);
        int arm = in.readUnsignedByte();
        if (arm >= UiEntityAim.Arm.values().length) throw new IllegalArgumentException("Aim arm");
        return new UiEntityAim(
                actor, target, UiEntityAim.Arm.values()[arm], in.readUnsignedShort());
    }

    private static UiActorScene actorScene(DataInputStream in) throws IOException {
        var actor = entityPreview(in);
        var model = mesh(in);
        int pose = in.readUnsignedByte();
        if (pose >= UiActorScene.Pose.values().length)
            throw new IllegalArgumentException("Actor pose");
        return new UiActorScene(actor, model, UiActorScene.Pose.values()[pose]);
    }

    private static void vertex(DataOutputStream out, UiMesh.Vertex v) throws IOException {
        out.writeFloat(v.x());
        out.writeFloat(v.y());
        out.writeFloat(v.z());
    }

    private static UiMesh.Vertex vertex(DataInputStream in) throws IOException {
        return new UiMesh.Vertex(in.readFloat(), in.readFloat(), in.readFloat());
    }

    private static UiBlockScene blockScene(DataInputStream in) throws IOException {
        String id = text(in, 64);
        int view = in.readUnsignedByte();
        var footprint = new UiBlockScene.Footprint(in.readByte(),in.readByte(),in.readByte(),in.readByte());
        int size = in.readUnsignedByte();
        if (view >= UiBlockScene.View.values().length || size > UiBlockScene.MAX_CELLS)
            throw new IllegalArgumentException("Block scene budget");
        var cells = new ArrayList<UiBlockScene.Cell>(size);
        for (int i = 0; i < size; i++) {
            cells.add(new UiBlockScene.Cell(in.readByte(), in.readByte(), in.readByte(), in.readFloat(),
                    text(in, 128), text(in, 96), bool(in)));
        }
        return new UiBlockScene(id, UiBlockScene.View.values()[view], footprint, cells);
    }

    private static void mesh(DataOutputStream out, UiMesh.Scene s) throws IOException {
        out.writeFloat(s.yaw());
        out.writeFloat(s.pitch());
        out.writeFloat(s.zoom());
        out.writeByte(s.parts().size());
        for (var p : s.parts()) {
            text(out, p.key());
            vertex(out, p.angles());
            vertex(out, p.velocity());
            out.writeFloat(p.bob());
            out.writeFloat(p.phase());
            out.writeShort(p.vertices().size());
            for (var v : p.vertices()) vertex(out, v);
            out.writeShort(p.faces().size());
            for (var f : p.faces()) {
                out.writeByte(f.a());
                out.writeByte(f.b());
                out.writeByte(f.c());
                out.writeInt(f.color());
            }
        }
    }

    private static UiMesh.Scene mesh(DataInputStream in) throws IOException {
        float yaw = in.readFloat(), pitch = in.readFloat(), zoom = in.readFloat();
        int n = in.readUnsignedByte();
        if (n < 1 || n > 8) throw new IllegalArgumentException("Mesh part budget");
        var parts = new ArrayList<UiMesh.Part>();
        int faces = 0;
        for (int i = 0; i < n; i++) {
            String key = text(in, 64);
            var angles = vertex(in);
            var velocity = vertex(in);
            float bob = in.readFloat(), phase = in.readFloat();
            int count = in.readUnsignedShort();
            if (count < 3 || count > 256) throw new IllegalArgumentException("Mesh vertex budget");
            var vertices = new ArrayList<UiMesh.Vertex>();
            for (int j = 0; j < count; j++) vertices.add(vertex(in));
            count = in.readUnsignedShort();
            faces += count;
            if (count < 1 || count > 256 || faces > 1024)
                throw new IllegalArgumentException("Mesh face budget");
            var fs = new ArrayList<UiMesh.Face>();
            for (int j = 0; j < count; j++)
                fs.add(
                        new UiMesh.Face(
                                in.readUnsignedByte(),
                                in.readUnsignedByte(),
                                in.readUnsignedByte(),
                                in.readInt()));
            parts.add(new UiMesh.Part(key, vertices, fs, angles, velocity, bob, phase));
        }
        return new UiMesh.Scene(parts, yaw, pitch, zoom);
    }

    private static void entityPreview(DataOutputStream out, UiEntityPreview p) throws IOException {
        out.writeBoolean(p.entity().isPresent());
        if (p.entity().isPresent()) {
            out.writeLong(p.entity().get().getMostSignificantBits());
            out.writeLong(p.entity().get().getLeastSignificantBits());
        }
        out.writeByte(p.state().ordinal());
        out.writeLong(p.revision());
        out.writeInt(p.tint());
        out.writeByte(p.framesPerSecond());
        out.writeBoolean(p.equipment());
        out.writeByte(p.lookTargets().size());
        for (var key : p.lookTargets()) text(out, key);
        int mask = 0;
        for (var prop : p.props()) mask |= 1 << prop.ordinal();
        out.writeByte(mask);
    }

    private static UiEntityPreview entityPreview(DataInputStream in) throws IOException {
        Optional<UUID> entity =
                bool(in) ? Optional.of(new UUID(in.readLong(), in.readLong())) : Optional.empty();
        int state = in.readUnsignedByte();
        if (state >= UiEntityPreview.State.values().length)
            throw new IllegalArgumentException("Unknown scene state");
        long revision = in.readLong();
        int tint = in.readInt(), fps = in.readUnsignedByte();
        boolean equipment = bool(in);
        int count = in.readUnsignedByte();
        if (count > 32) throw new IllegalArgumentException("Preview target budget");
        var targets = new ArrayList<String>();
        for (int i = 0; i < count; i++) targets.add(text(in, 96));
        int mask = in.readUnsignedByte();
        if ((mask >>> UiEntityPreview.Prop.values().length) != 0)
            throw new IllegalArgumentException("Unknown scene prop");
        var props = EnumSet.noneOf(UiEntityPreview.Prop.class);
        for (var prop : UiEntityPreview.Prop.values())
            if ((mask & (1 << prop.ordinal())) != 0) props.add(prop);
        return new UiEntityPreview(
                entity,
                UiEntityPreview.State.values()[state],
                revision,
                targets,
                tint,
                fps,
                equipment,
                props);
    }

    private static void windowEffects(DataOutputStream out, UiPresentation p) throws IOException {
        var glass = p.glass();
        out.writeBoolean(glass != null);
        if (glass != null) {
            out.writeInt(glass.tint()); out.writeInt(glass.rim()); out.writeByte(glass.shadowAlpha());
            out.writeBoolean(glass.blur()); out.writeBoolean(glass.pointerHighlight());
            out.writeByte(glass.refractionPixels());
        }
        var transition = p.windowTransition();
        out.writeBoolean(transition != null);
        if (transition != null) out.writeShort(transition.millis());
    }

    private static UiPresentation windowEffects(DataInputStream in, boolean appearance) throws IOException {
        var base = presentation(in);
        GlassMaterial glass = bool(in) ? new GlassMaterial(in.readInt(), in.readInt(), in.readUnsignedByte(), bool(in), bool(in), in.readUnsignedByte()) : null;
        UiTransition transition = bool(in) ? new UiTransition(UiTransition.Effect.FADE, in.readUnsignedShort()) : null;
        if (glass == null && transition == null && !appearance) throw new IllegalArgumentException("Empty window effects");
        return new UiPresentation(base.theme(), base.reducedMotion(), base.sounds(), base.volume(), base.transitionMillis(), glass, transition);
    }

    private static void appearance(DataOutputStream out, UiPresentation.Appearance appearance) throws IOException {
        for (String id : appearance.fonts()) text(out, id);
        out.writeByte(appearance.panelRadius());
        out.writeByte(appearance.controlRadius());
        out.writeByte(appearance.bubbleRadius());
        out.writeInt(appearance.hoverColor());
    }

    private static UiVoiceRoster voiceRoster(DataInputStream in) throws IOException {
        var session = new UUID(in.readLong(), in.readLong());
        long elapsed = in.readLong();
        var states = UiVoiceRoster.State.values();
        int microphone = in.readUnsignedByte(), listening = in.readUnsignedByte(), count = in.readUnsignedByte();
        if (microphone >= states.length || listening >= states.length || count > 64)
            throw new IllegalArgumentException("Voice HUD state");
        var members = new ArrayList<UiVoiceRoster.Member>(count);
        for (int i = 0; i < count; i++) members.add(new UiVoiceRoster.Member(new UUID(in.readLong(), in.readLong()),
                text(in, 32), bool(in), bool(in)));
        var style = presentation(in);
        if (bool(in)) style = style.withAppearance(appearance(in));
        return new UiVoiceRoster(session, elapsed, states[microphone], states[listening], members, style);
    }

    private static UiPresentation scaledWindow(DataInputStream in) throws IOException {
        var window = windowEffects(in, true);
        if (bool(in)) window = window.withAppearance(appearance(in));
        return window.withScale(in.readUnsignedByte());
    }

    private static UiPresentation.Appearance appearance(DataInputStream in) throws IOException {
        return new UiPresentation.Appearance(text(in, 128), text(in, 128), text(in, 128), text(in, 128),
                in.readUnsignedByte(), in.readUnsignedByte(), in.readUnsignedByte(), in.readInt());
    }

    private static void presentation(DataOutputStream out, UiPresentation p) throws IOException {
        var t = p.theme();
        for (int color :
                new int[] {
                    t.background(),
                    t.panel(),
                    t.elevated(),
                    t.border(),
                    t.text(),
                    t.muted(),
                    t.interactive(),
                    t.selected(),
                    t.arcane(),
                    t.error(),
                    t.success()
                }) out.writeInt(color);
        out.writeBoolean(p.reducedMotion());
        out.writeBoolean(p.sounds());
        out.writeDouble(p.volume());
        out.writeShort(p.transitionMillis());
    }

    private static UiPresentation presentation(DataInputStream in) throws IOException {
        return new UiPresentation(
                new UiPresentation.Theme(
                        in.readInt(),
                        in.readInt(),
                        in.readInt(),
                        in.readInt(),
                        in.readInt(),
                        in.readInt(),
                        in.readInt(),
                        in.readInt(),
                        in.readInt(),
                        in.readInt(),
                        in.readInt()),
                bool(in),
                bool(in),
                in.readDouble(),
                in.readUnsignedShort());
    }

    private static void visualReply(DataOutputStream out, UiEffects.Reply reply)
            throws IOException {
        out.writeLong(reply.sequence());
        out.writeByte(reply.outcome().ordinal());
        text(out, reply.target());
        text(out, reply.message());
    }

    private static UiEffects.Reply visualReply(DataInputStream in) throws IOException {
        long sequence = in.readLong();
        int outcome = in.readUnsignedByte();
        if (outcome >= UiEffects.Outcome.values().length)
            throw new IllegalArgumentException("Unknown visual outcome");
        return new UiEffects.Reply(
                sequence, UiEffects.Outcome.values()[outcome], text(in, 96), text(in, 160));
    }

    private static UiEffects.Replies visualReplies(DataInputStream in) throws IOException {
        int count = in.readUnsignedByte();
        if (count > 16) throw new IllegalArgumentException("Visual receipt budget");
        var result = new ArrayList<UiEffects.Receipt>();
        for (int i = 0; i < count; i++)
            result.add(new UiEffects.Receipt(text(in, 96), visualReply(in)));
        return new UiEffects.Replies(result);
    }

    private static UiEffects.Button effects(DataInputStream in) throws IOException {
        boolean selected = bool(in);
        String target = text(in, 96), fallback = text(in, 96), symbol = text(in, 96);
        UiEffects.Reply reply = null;
        if (bool(in)) {
            long sequence = in.readLong();
            int outcome = in.readUnsignedByte();
            if (outcome >= UiEffects.Outcome.values().length)
                throw new IllegalArgumentException("Unknown visual outcome");
            reply =
                    new UiEffects.Reply(
                            sequence,
                            UiEffects.Outcome.values()[outcome],
                            text(in, 96),
                            text(in, 160));
        }
        return new UiEffects.Button(selected, target, fallback, symbol, Optional.ofNullable(reply));
    }

    private static void scene(DataOutputStream out, UiCanvas.Scene scene) throws IOException {
        out.writeByte(scene.marks().size());
        for (var mark : scene.marks()) {
            text(out, mark.key());
            out.writeByte(mark.shape().ordinal());
            out.writeDouble(mark.radius());
            out.writeDouble(mark.stroke());
            out.writeInt(mark.color());
            out.writeByte(mark.points().size());
            for (var point : mark.points()) {
                out.writeDouble(point.x());
                out.writeDouble(point.y());
            }
            out.writeBoolean(mark.motion().loop());
            out.writeByte(mark.motion().frames().size());
            for (var frame : mark.motion().frames()) {
                out.writeShort(frame.millis());
                out.writeDouble(frame.x());
                out.writeDouble(frame.y());
                out.writeDouble(frame.scale());
                out.writeDouble(frame.opacity());
            }
        }
    }

    private static UiCanvas.Scene scene(DataInputStream in) throws IOException {
        int count = in.readUnsignedByte();
        if (count > 64) throw new IllegalArgumentException("Canvas mark budget");
        var marks = new ArrayList<UiCanvas.Mark>();
        for (int i = 0; i < count; i++) {
            String key = text(in, 96);
            int shape = in.readUnsignedByte();
            if (shape >= UiCanvas.Shape.values().length)
                throw new IllegalArgumentException("Canvas shape");
            double radius = in.readDouble(), stroke = in.readDouble();
            int color = in.readInt(), points = in.readUnsignedByte();
            if (points < 1 || points > 64)
                throw new IllegalArgumentException("Canvas points budget");
            var path = new ArrayList<UiCanvas.Point>();
            for (int j = 0; j < points; j++)
                path.add(new UiCanvas.Point(in.readDouble(), in.readDouble()));
            boolean loop = bool(in);
            int frames = in.readUnsignedByte();
            if (frames < 1 || frames > 8) throw new IllegalArgumentException("Canvas frame budget");
            var motion = new ArrayList<UiCanvas.Frame>();
            for (int j = 0; j < frames; j++)
                motion.add(
                        new UiCanvas.Frame(
                                in.readUnsignedShort(),
                                in.readDouble(),
                                in.readDouble(),
                                in.readDouble(),
                                in.readDouble()));
            marks.add(
                    new UiCanvas.Mark(
                            key,
                            UiCanvas.Shape.values()[shape],
                            path,
                            radius,
                            stroke,
                            color,
                            new UiCanvas.Motion(motion, loop)));
        }
        return new UiCanvas.Scene(marks);
    }

    private static UiDocument.Choice choice(DataInputStream in) throws IOException {
        String selected = text(in, 96);
        int count = in.readUnsignedShort();
        if (count > 128) throw new IllegalArgumentException("Choice option limit");
        var options = new ArrayList<UiDocument.Option>();
        for (int i = 0; i < count; i++)
            options.add(new UiDocument.Option(text(in, 96), text(in, 256), bool(in)));
        return new UiDocument.Choice(options, selected);
    }

    private static UiDocument.Graph graph(DataInputStream in) throws IOException {
        boolean movable = bool(in);
        int count = in.readUnsignedShort();
        if (count > 128) throw new IllegalArgumentException("Graph link limit");
        var links = new ArrayList<UiDocument.Link>();
        for (int i = 0; i < count; i++) links.add(new UiDocument.Link(text(in, 96), text(in, 96)));
        return new UiDocument.Graph(links, movable);
    }

    static boolean bool(DataInputStream in) throws IOException {
        int n = in.readUnsignedByte();
        if (n > 1) throw new IllegalArgumentException("Invalid UI boolean");
        return n == 1;
    }

    static void text(DataOutputStream out, String text) throws IOException {
        if(out instanceof SizeOutput size){int length=utf8Size(text);out.writeShort(length);size.bytes.add(length);return;}
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        out.writeShort(b.length);
        out.write(b);
    }

    private static ChatSurface chatSurface(DataInputStream in, boolean withItems) throws IOException {
        var anchor = bool(in) ? ChatSurface.Anchor.RIGHT : ChatSurface.Anchor.LEFT;
        String windowButton = text(in, 96);
        int count = in.readUnsignedByte();
        if (count > 16) throw new IllegalArgumentException("Chat inline media budget");
        var entries = new LinkedHashMap<String, MediaView>();
        for (int i = 0; i < count; i++) {
            if (entries.put(text(in, 96), media(in)) != null) throw new IllegalArgumentException("Duplicate chat media key");
        }
        var items = new LinkedHashMap<String, String>();
        if (withItems) {
            int size = in.readUnsignedByte();
            if (size > 16) throw new IllegalArgumentException("Chat inline item budget");
            for (int i = 0; i < size; i++)
                if (items.put(text(in, 96), text(in, 4096)) != null)
                    throw new IllegalArgumentException("Duplicate chat item key");
        }
        return new ChatSurface(anchor, windowButton, entries, items);
    }

    private static UiItemGrid itemGrid(DataInputStream in) throws IOException {
        int columns = in.readUnsignedByte(), size = in.readUnsignedByte();
        if (size > 54) throw new IllegalArgumentException("Item snapshot slot limit");
        var slots = new ArrayList<String>(size);
        for (int i = 0; i < size; i++) slots.add(text(in, 4096));
        return new UiItemGrid(columns, slots);
    }

    private static AttachmentInput attachment(DataInputStream in) throws IOException {
        var origin = java.net.URI.create(text(in, 255));
        String path = text(in, 384), bearer = text(in, 512);
        long expiry = in.readLong();
        int limit = in.readInt(), mask = in.readUnsignedByte();
        var formats = EnumSet.noneOf(MediaView.Format.class);
        for (var format : MediaView.Format.values()) if ((mask & (1 << format.ordinal())) != 0) formats.add(format);
        if (mask >>> MediaView.Format.values().length != 0) throw new IllegalArgumentException("Attachment format mask");
        return new AttachmentInput(origin, path, bearer, expiry, formats, limit);
    }

    private static MediaView media(DataInputStream in) throws IOException {
        var origin = java.net.URI.create(text(in, 255));
        String fallback = text(in, 192);
        boolean animate = bool(in);
        String id = text(in, 96);
        int format = in.readUnsignedByte();
        if (format >= MediaView.Format.values().length) throw new IllegalArgumentException("Media format");
        return new MediaView(origin, new MediaView.Ref(id, MediaView.Format.values()[format], text(in, 64),
                in.readUnsignedShort(), in.readUnsignedShort(), in.readInt(), in.readLong(), text(in, 384), text(in, 512)),
                fallback, animate);
    }

    private static void media(DataOutputStream out, MediaView view) throws IOException {
        text(out, view.origin().toString());
        text(out, view.fallback());
        out.writeBoolean(view.animate());
        var ref = view.content();
        text(out, ref.id());
        out.writeByte(ref.format().ordinal());
        text(out, ref.sha256());
        out.writeShort(ref.width());
        out.writeShort(ref.height());
        out.writeInt(ref.bytes());
        out.writeLong(ref.expiresAtMillis());
        text(out, ref.path());
        text(out, ref.bearer());
    }

    private static void measured(DataOutputStream out, MeasuredList list, boolean collections) throws IOException {
        out.writeLong(list.generation());
        text(out, list.before());
        text(out, list.after());
        out.writeByte(list.pageLimit());
        out.writeByte(list.estimatedHeight());
        out.writeBoolean(list.initiallyFollowTail());
        out.writeByte(list.rows().size());
        for (var row : list.rows()) {
            text(out, row.key());
            out.writeLong(row.version());
            text(out, row.text());
            out.writeByte(row.menu().items().size());
            for (var item : row.menu().items()) {
                text(out, item.key());
                text(out, item.label());
                out.writeBoolean(item.enabled());
                out.writeBoolean(!item.localCopy());
                if (!item.localCopy()) text(out, item.action().value());
            }
            out.writeBoolean(row.media() != null);
            if (row.media() != null) media(out, row.media());
            if (collections) {
                out.writeByte(row.extraMedia().size());
                for (var view : row.extraMedia()) media(out, view);
            }
        }
    }

    private static MeasuredList measuredText(DataInputStream in) throws IOException {
        var list = measured(in, true);
        return new MeasuredList(list.generation(), list.before(), list.after(), list.pageLimit(), list.estimatedHeight(),
                list.initiallyFollowTail(), list.rows(), new MeasuredList.TextLayout(text(in, 100), in.readUnsignedByte(), text(in, 128)));
    }

    private static MeasuredList measured(DataInputStream in, boolean collections) throws IOException {
        long generation = in.readLong();
        String before = text(in, 96), after = text(in, 96);
        int limit = in.readUnsignedByte(), estimate = in.readUnsignedByte();
        boolean tail = bool(in);
        int count = in.readUnsignedByte();
        if (count > 80) throw new IllegalArgumentException("Measured row limit");
        var rows = new ArrayList<MeasuredList.Row>(count);
        for (int i = 0; i < count; i++) {
            String key = text(in, 96);
            long version = in.readLong();
            String label = text(in, 1024);
            int size = in.readUnsignedByte();
            if (size > 8) throw new IllegalArgumentException("Row action limit");
            var items = new ArrayList<ActionMenu.Item>(size);
            for (int j = 0; j < size; j++) {
                String item = text(in, 96), name = text(in, 96);
                boolean enabled = bool(in);
                items.add(new ActionMenu.Item(item, name, enabled, bool(in) ? new ActionId(text(in, 128)) : null));
            }
            MediaView primary = bool(in) ? media(in) : null;
            int extras = collections ? in.readUnsignedByte() : 0;
            if (extras >= MeasuredList.MAX_ROW_MEDIA) throw new IllegalArgumentException("Measured row media limit");
            var views = new ArrayList<MediaView>(extras);
            for (int j = 0; j < extras; j++) views.add(media(in));
            rows.add(new MeasuredList.Row(key, version, label, new ActionMenu(items), primary, views));
        }
        return new MeasuredList(generation, before, after, limit, estimate, tail, rows);
    }

    private static UiDraft draft(DataInputStream in) throws IOException {
        String scope = text(in, 96);
        int bytes = in.readUnsignedShort();
        int codePoints = in.readUnsignedShort();
        boolean enter = bool(in);
        String reply = text(in, 96);
        int size = in.readUnsignedByte();
        if (size > 8) throw new IllegalArgumentException("Draft attachment limit");
        List<String> attachments = new ArrayList<>(size);
        for (int i = 0; i < size; i++) attachments.add(text(in, 96));
        return new UiDraft(scope, bytes, codePoints, enter, reply, attachments);
    }

    static String text(DataInputStream in, int limit) throws IOException {
        int n = in.readUnsignedShort();
        if (n > limit * 4) throw new IllegalArgumentException("UI text limit");
        byte[] b = in.readNBytes(n);
        if (b.length != n) throw new EOFException();
        String text = new String(b, StandardCharsets.UTF_8);
        if (text.length() > limit || !Arrays.equals(b, text.getBytes(StandardCharsets.UTF_8)))
            throw new IllegalArgumentException("UI text encoding");
        return text;
    }
    private static void previewRect(DataOutputStream out, UiPreviewEditor.Rect r) throws IOException {
        out.writeDouble(r.x());out.writeDouble(r.y());out.writeDouble(r.width());out.writeDouble(r.height());
    }
    private static UiPreviewEditor.Rect previewRect(DataInputStream in) throws IOException {
        return new UiPreviewEditor.Rect(in.readDouble(),in.readDouble(),in.readDouble(),in.readDouble());
    }
    private static UiRadial radial(DataInputStream in,boolean chrome)throws IOException{var r=new UiRadial(new ActionId(text(in,128)),in.readUnsignedShort(),in.readDouble(),in.readDouble(),in.readInt(),new UiRadial.Art(text(in,192),text(in,192),in.readUnsignedShort()));if(!chrome)return r;String hint=text(in,512);int count=in.readUnsignedByte();if(count>2)throw new IllegalArgumentException("Radial auxiliary count");var keys=new ArrayList<String>();for(int i=0;i<count;i++)keys.add(text(in,96));return new UiRadial(r.activation(),r.diameter(),r.innerRadius(),r.outerRadius(),r.timeoutMillis(),r.art(),new UiRadial.Chrome(hint,keys,slice(in)));}
    private static UiPreviewEditor bodyPreview(DataInputStream in)throws IOException{var p=previewEditor(in);return new UiPreviewEditor(p.actor(),p.profileHash(),p.parameters(),p.handles(),p.viewport(),p.canvas(),p.rotateButton(),p.facingYaw(),p.viewRevision(),new UiPreviewEditor.BodyView(in.readFloat(),in.readDouble(),in.readDouble(),in.readFloat(),in.readFloat(),in.readUnsignedByte()));}
    private static void previewEditor(DataOutputStream out, UiPreviewEditor p) throws IOException {
        out.writeBoolean(p.actor().isPresent());
        if(p.actor().isPresent()){out.writeLong(p.actor().get().getMostSignificantBits());out.writeLong(p.actor().get().getLeastSignificantBits());}
        text(out,p.profileHash());out.writeByte(p.parameters().size());
        for(var e:new TreeMap<>(p.parameters()).entrySet()){text(out,e.getKey());out.writeDouble(e.getValue());}
        out.writeByte(p.handles().size());
        for(var h:p.handles()){text(out,h.parameter());previewRect(out,h.area());out.writeByte(h.axis().ordinal());
            out.writeDouble(h.minimum());out.writeDouble(h.maximum());out.writeDouble(h.step());out.writeByte(h.button());}
        previewRect(out,p.viewport());out.writeBoolean(p.canvas()!=null);
        if(p.canvas()!=null){var c=p.canvas();previewRect(out,c.area());out.writeDouble(c.u());out.writeDouble(c.v());
            out.writeDouble(c.width());out.writeDouble(c.height());out.writeByte(c.divisions());}
        out.writeByte(p.rotateButton());out.writeFloat(p.facingYaw());out.writeLong(p.viewRevision());
    }
    private static UiPreviewEditor previewEditor(DataInputStream in) throws IOException {
        Optional<UUID> actor=in.readBoolean()?Optional.of(new UUID(in.readLong(),in.readLong())):Optional.empty();
        String hash=text(in,64);int n=in.readUnsignedByte();if(n>32)throw new IllegalArgumentException("Preview parameter budget");
        var params=new LinkedHashMap<String,Double>();for(int i=0;i<n;i++){String key=text(in,64);double value=in.readDouble();
            if(params.put(key,value)!=null)throw new IllegalArgumentException("Duplicate preview parameter");}
        n=in.readUnsignedByte();if(n>8)throw new IllegalArgumentException("Preview handle budget");
        var handles=new ArrayList<UiPreviewEditor.Handle>();for(int i=0;i<n;i++){
            String key=text(in,64);var area=previewRect(in);int axis=in.readUnsignedByte();
            if(axis>=UiPreviewEditor.Axis.values().length)throw new IllegalArgumentException("Preview axis");
            handles.add(new UiPreviewEditor.Handle(key,area,UiPreviewEditor.Axis.values()[axis],in.readDouble(),in.readDouble(),in.readDouble(),in.readUnsignedByte()));}
        var viewport=previewRect(in);UiPreviewEditor.Canvas canvas=null;
        if(in.readBoolean())canvas=new UiPreviewEditor.Canvas(previewRect(in),in.readDouble(),in.readDouble(),in.readDouble(),in.readDouble(),in.readUnsignedByte());
        return new UiPreviewEditor(actor,hash,params,handles,viewport,canvas,in.readUnsignedByte(),in.readFloat(),in.readLong());
    }

    private static void presentation(DataOutputStream o,UiWidgetPresentation p,boolean extended)throws IOException{
        o.writeInt(p.backdrop());o.writeByte(p.widgets().size());for(var e:p.widgets().entrySet()){text(o,e.getKey());var w=e.getValue();o.writeByte(w.background().ordinal());o.writeByte(w.alignment().ordinal());o.writeBoolean(w.fit());o.writeBoolean(w.wrap());o.writeByte(w.lineHeight());o.writeInt(w.color());o.writeInt(w.underline());if(extended){o.writeByte(w.ellipsisPadding()+1);text(o,w.flowAfter());o.writeShort(w.flowGap());o.writeShort(w.flowBottomInset());o.writeBoolean(w.centerVertically());}}o.writeByte(p.rangeLabels().size());for(var e:p.rangeLabels().entrySet()){text(o,e.getKey());text(o,e.getValue());}if(extended){o.writeByte(p.keyBindings().size());for(var e:p.keyBindings().entrySet()){text(o,e.getKey());text(o,e.getValue().value());}o.writeBoolean(p.closeBinding()!=null);if(p.closeBinding()!=null)text(o,p.closeBinding().value());o.writeByte(p.hudVisibility().ordinal());}
    }
    private static UiStyledWindow presented(DataInputStream i,boolean extended)throws IOException{
        var s=styled(i);int backdrop=i.readInt(),n=i.readUnsignedByte();if(n>64)throw new IllegalArgumentException("Widget budget");var widgets=new LinkedHashMap<String,UiWidgetPresentation.Widget>();for(int k=0;k<n;k++){String key=text(i,96);int bg=i.readUnsignedByte(),align=i.readUnsignedByte();if(bg>=3||align>=2)throw new IllegalArgumentException("Widget enum");var w=new UiWidgetPresentation.Widget(UiWidgetPresentation.Background.values()[bg],UiWidgetPresentation.Alignment.values()[align],i.readBoolean(),i.readBoolean(),i.readUnsignedByte(),i.readInt(),i.readInt(),extended?i.readUnsignedByte()-1:-1,extended?text(i,96):"",extended?i.readShort():0,extended?i.readUnsignedShort():0,extended&&i.readBoolean());if(widgets.put(key,w)!=null)throw new IllegalArgumentException("Widget duplicate");}n=i.readUnsignedByte();if(n>16)throw new IllegalArgumentException("Range labels");var labels=new LinkedHashMap<String,String>();for(int k=0;k<n;k++)if(labels.put(text(i,96),text(i,96))!=null)throw new IllegalArgumentException("Range duplicate");var bindings=new LinkedHashMap<String,ActionId>();ActionId close=null;var visibility=UiWidgetPresentation.HudVisibility.STANDARD;if(extended){int count=i.readUnsignedByte();if(count>16)throw new IllegalArgumentException("Key label budget");for(int k=0;k<count;k++)if(bindings.put(text(i,96),new ActionId(text(i,192)))!=null)throw new IllegalArgumentException("Duplicate key label");if(i.readBoolean())close=new ActionId(text(i,192));int mode=i.readUnsignedByte();if(mode>=UiWidgetPresentation.HudVisibility.values().length)throw new IllegalArgumentException("HUD visibility");visibility=UiWidgetPresentation.HudVisibility.values()[mode];}return new UiStyledWindow(s.variables(),s.boxes(),s.panel(),s.button(),s.digits(),s.previewLinks(),s.font(),s.palette(),s.tooltips(),new UiWidgetPresentation(backdrop,widgets,labels,bindings,close,visibility));
    }
    private static void scrollList(DataOutputStream o,UiScrollList s)throws IOException{
        o.writeShort(s.items().size());for(var item:s.items()){text(o,item.id());text(o,item.label());text(o,item.tooltip());o.writeBoolean(item.enabled());o.writeBoolean(item.selected());}
        o.writeInt(s.minimumRowHeight());o.writeInt(s.maximumRows());o.writeInt(s.scroll());o.writeLong(s.generation());o.writeLong(s.resetToken());o.writeBoolean(s.separators());var c=s.colors();for(int value:new int[]{c.text(),c.hover(),c.disabled(),c.selected(),c.hoverFill(),c.hoverBar(),c.separator(),c.track(),c.thumb()})o.writeInt(value);
    }
    private static UiScrollList buttonRows(DataInputStream i)throws IOException{var s=scrollList(i);return new UiScrollList(s.items(),s.minimumRowHeight(),s.maximumRows(),s.scroll(),s.generation(),s.resetToken(),s.separators(),s.colors(),new UiScrollList.ButtonRows(slice(i),i.readUnsignedByte(),i.readBoolean()));}
    private static UiScrollList scrollList(DataInputStream i)throws IOException{
        int count=i.readUnsignedShort();if(count>256)throw new IllegalArgumentException("List count");var items=new ArrayList<UiScrollList.Item>();for(int n=0;n<count;n++)items.add(new UiScrollList.Item(text(i,96),text(i,512),text(i,1024),i.readBoolean(),i.readBoolean()));
        int row=i.readInt(),rows=i.readInt(),scroll=i.readInt();long generation=i.readLong(),reset=i.readLong();boolean separators=i.readBoolean();return new UiScrollList(items,row,rows,scroll,generation,reset,separators,new UiScrollList.Colors(i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt()));
    }
    private static void slice(DataOutputStream o,UiStyledWindow.Slice s)throws IOException{
        text(o,s.texture());for(int v:new int[]{s.textureWidth(),s.textureHeight(),s.x(),s.y(),s.width(),s.height(),s.left(),s.right(),s.top(),s.bottom(),s.targetEdge()})o.writeInt(v);
    }
    private static UiStyledWindow.Slice slice(DataInputStream i)throws IOException{
        return new UiStyledWindow.Slice(text(i,192),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt());
    }
    static void styled(DataOutputStream o,UiStyledWindow s)throws IOException{
        o.writeByte(s.variables().size());for(var v:s.variables()){text(o,v.key());text(o,v.expression());}
        o.writeByte(s.boxes().size());for(var b:s.boxes()){text(o,b.key());text(o,b.x());text(o,b.y());text(o,b.width());text(o,b.height());}
        slice(o,s.panel());slice(o,s.button());o.writeByte(s.digits().size());for(var e:new TreeMap<>(s.digits()).entrySet()){text(o,e.getKey());o.writeByte(e.getValue());}
        o.writeByte(s.previewLinks().size());for(var e:new TreeMap<>(s.previewLinks()).entrySet()){text(o,e.getKey());text(o,e.getValue());}
        text(o,s.font());var p=s.palette();for(int v:new int[]{p.text(),p.hover(),p.disabled(),p.title(),p.hint(),p.track(),p.fill(),p.thumb(),p.canvasActive(),p.canvasInactive(),p.canvasLines()})o.writeInt(v);
        o.writeByte(s.tooltips().size());for(var e:new TreeMap<>(s.tooltips()).entrySet()){text(o,e.getKey());text(o,e.getValue());}
    }
    static UiStyledWindow styled(DataInputStream i)throws IOException{
        int n=i.readUnsignedByte();if(n>64)throw new IllegalArgumentException("Layout variables");var vars=new ArrayList<UiStyledWindow.Variable>();
        for(int k=0;k<n;k++)vars.add(new UiStyledWindow.Variable(text(i,128),text(i,256)));
        n=i.readUnsignedByte();if(n>96)throw new IllegalArgumentException("Layout boxes");var boxes=new ArrayList<UiStyledWindow.Box>();
        for(int k=0;k<n;k++)boxes.add(new UiStyledWindow.Box(text(i,128),text(i,256),text(i,256),text(i,256),text(i,256)));
        var panel=slice(i);var button=slice(i);n=i.readUnsignedByte();if(n>32)throw new IllegalArgumentException("Layout precision");var digits=new HashMap<String,Integer>();
        for(int k=0;k<n;k++){String key=text(i,128);if(digits.put(key,i.readUnsignedByte())!=null)throw new IllegalArgumentException("Layout duplicate");}
        n=i.readUnsignedByte();if(n>32)throw new IllegalArgumentException("Layout links");var links=new HashMap<String,String>();
        for(int k=0;k<n;k++){String key=text(i,128);if(links.put(key,text(i,161))!=null)throw new IllegalArgumentException("Layout duplicate");}
        String font=text(i,192);var palette=new UiStyledWindow.Palette(i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt(),i.readInt());
        n=i.readUnsignedByte();if(n>32)throw new IllegalArgumentException("Style tooltips");var tips=new HashMap<String,String>();for(int k=0;k<n;k++){String key=text(i,128);if(tips.put(key,text(i,1024))!=null)throw new IllegalArgumentException("Duplicate tooltip");}
        return new UiStyledWindow(vars,boxes,panel,button,digits,links,font,palette,tips);
    }

}
