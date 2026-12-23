package dev.expertbridge.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Direct Paper-to-client creative catalog frames. Only catalog indexes travel in grant requests. */
public final class CreativeWire {
    public static final String CHANNEL = "expertbridge:creative_catalog_v2";
    private static final String ENTRY_ICON = "expertbridge:creative_entry/";
    public static final int MAX_BYTES = 28_000, MAX_TABS = 8, MAX_ENTRIES = 1024, PAGE_SIZE = 8, MAX_ITEM = 3000;
    private static final int MAX_ISSUED = 8000;
    public static final UUID EMPTY = new UUID(0, 0);

    public sealed interface Frame permits Request, Grant, Start, Page, Done, Current, Issued {
        UUID ticket();
    }
    public record Request(UUID ticket) implements Frame {}
    public record Grant(UUID ticket, int entry, int sequence) implements Frame {}
    public record Issued(UUID ticket, int sequence, String item) implements Frame {}
    public record Start(UUID ticket, int tabs) implements Frame {}
    public record Row(int entry, String item) {}
    public record Page(UUID ticket, int tab, String title, String icon, List<Row> rows) implements Frame {
        public Page { rows = List.copyOf(rows); }
    }
    public record Done(UUID ticket) implements Frame {}
    public record Current(UUID ticket) implements Frame {}

    private CreativeWire() {}

    public static String entryIcon(int entry) {
        return ENTRY_ICON + limit(entry, MAX_ENTRIES - 1);
    }

    /** An entry reference reuses a preview already in the snapshot instead of sending another stack. */
    public static int iconEntry(String icon) {
        return icon.startsWith(ENTRY_ICON) ? limit(Integer.parseInt(icon.substring(ENTRY_ICON.length())), MAX_ENTRIES - 1) : -1;
    }

    public static byte[] encode(Frame frame) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeByte(switch (frame) {
                case Request ignored -> 1;
                case Grant ignored -> 2;
                case Start ignored -> 3;
                case Page ignored -> 4;
                case Done ignored -> 5;
                case Current ignored -> 6;
                case Issued ignored -> 7;
            });
            out.writeLong(frame.ticket().getMostSignificantBits());
            out.writeLong(frame.ticket().getLeastSignificantBits());
            switch (frame) {
                case Grant grant -> {
                    out.writeShort(grant.entry());
                    out.writeInt(grant.sequence());
                }
                case Start start -> out.writeByte(start.tabs());
                case Page page -> {
                    out.writeByte(page.tab());
                    out.writeUTF(page.title());
                    out.writeUTF(page.icon());
                    out.writeByte(page.rows().size());
                    for (var row : page.rows()) {
                        out.writeShort(row.entry());
                        out.writeUTF(row.item());
                    }
                }
                case Issued issued -> {
                    out.writeInt(issued.sequence());
                    out.writeUTF(issued.item());
                }
                default -> {}
            }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("Creative frame too big");
            return bytes.toByteArray();
        } catch (IOException error) {
            throw new IllegalArgumentException("Invalid creative frame", error);
        }
    }

    public static Frame decode(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Creative frame too big");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int kind = in.readUnsignedByte();
            UUID ticket = new UUID(in.readLong(), in.readLong());
            var result = switch (kind) {
                case 1 -> new Request(ticket);
                case 2 -> new Grant(ticket, limit(in.readUnsignedShort(), MAX_ENTRIES - 1), sequence(in));
                case 3 -> new Start(ticket, limit(in.readUnsignedByte(), MAX_TABS));
                case 4 -> {
                    int tab = limit(in.readUnsignedByte(), MAX_TABS - 1);
                    String title = text(in, 80);
                    String icon = text(in, 160);
                    int size = limit(in.readUnsignedByte(), PAGE_SIZE);
                    var rows = new ArrayList<Row>(size);
                    for (int i = 0; i < size; i++) rows.add(new Row(limit(in.readUnsignedShort(), MAX_ENTRIES - 1), text(in, MAX_ITEM)));
                    yield new Page(ticket, tab, title, icon, rows);
                }
                case 5 -> new Done(ticket);
                case 6 -> new Current(ticket);
                case 7 -> new Issued(ticket, sequence(in), text(in, MAX_ISSUED));
                default -> throw new IllegalArgumentException("Unknown creative frame");
            };
            if (in.available() != 0) throw new IllegalArgumentException("Extra creative frame data");
            return result;
        } catch (IOException error) {
            throw new IllegalArgumentException("Invalid creative frame", error);
        }
    }

    private static int limit(int value, int max) {
        if (value < 0 || value > max) throw new IllegalArgumentException("Creative field out of bounds");
        return value;
    }

    private static int sequence(DataInputStream in) throws IOException {
        int value = in.readInt();
        if (value <= 0) throw new IllegalArgumentException("Invalid creative request sequence");
        return value;
    }

    private static String text(DataInputStream in, int max) throws IOException {
        String text = in.readUTF();
        limit(text.length(), max);
        return text;
    }
}
