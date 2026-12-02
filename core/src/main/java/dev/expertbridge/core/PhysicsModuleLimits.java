package dev.expertbridge.core;

import dev.expertbridge.api.PhysicsAbi;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** Bounded structural scan before Chicory parses producer-supplied counts. */
final class PhysicsModuleLimits {
    static final int MEMORY_PAGES = 64;
    static final int CALL_DEPTH = 64;
    private static final int MAX_INSTRUCTIONS = 65_536;
    private static final int MAX_CUSTOM_BYTES = 128 * 1024;
    private static final byte[] HEADER = {0, 0x61, 0x73, 0x6d, 1, 0, 0, 0};

    record Validated(byte[] module, int pages, int instructionCount) {}

    static Validated validate(byte[] module) {
        if (module.length < HEADER.length || module.length > PhysicsAbi.MAX_MODULE_BYTES) throw invalid("artifact size");
        var scanner = new PhysicsModuleLimits();
        var source = new Reader(module, 0, module.length);
        for (byte expected : HEADER) if (source.u8() != expected) throw invalid("header");
        var executable = new ByteArrayOutputStream(module.length);
        executable.writeBytes(HEADER);
        int seen = 0, lastSection = 0;
        while (source.remaining() != 0) {
            int begin = source.cursor;
            int type = source.u8();
            Reader body = source.region(source.count(source.remaining()));
            if (type == 0) {
                if (body.remaining() > MAX_CUSTOM_BYTES) throw invalid("custom section size");
                continue;
            }
            if (type > 11 || type == 8 || type <= lastSection || (seen & (1 << type)) != 0) throw invalid("unsupported section " + type);
            seen |= 1 << type;
            lastSection = type;
            scanner.checkSection(type, body);
            body.end();
            executable.write(module, begin, source.cursor - begin);
        }
        if (scanner.pages == 0 || scanner.functions == 0 || scanner.functions != scanner.bodies) throw invalid("incomplete module");
        return new Validated(executable.toByteArray(), scanner.pages, scanner.instructions);
    }

    private int pages;
    private int functions;
    private int bodies;
    private int instructions;

    private void checkSection(int type, Reader body) {
        switch (type) {
            case 1 -> {
                int count = body.count(1024);
                for (int i = 0; i < count; i++) {
                    if (body.u8() != 0x60) throw invalid("non-function type");
                    types(body, body.count(32));
                    types(body, body.count(1));
                }
            }
            case 2 -> {
                int count = body.count(1);
                for (int i = 0; i < count; i++) {
                    if (!body.name().equals("bridge") || !body.name().equals("query") || body.u8() != 0) throw invalid("unsupported import");
                    body.count(1023);
                }
            }
            case 3 -> {
                functions = body.count(2048);
                for (int i = 0; i < functions; i++) body.count(1023);
            }
            case 4 -> {
                int count = body.count(1);
                if (count == 1) {
                    if (body.u8() != 0x70) throw invalid("table element type");
                    fixedSize(body, 4096);
                }
            }
            case 5 -> {
                if (body.count(1) != 1) throw invalid("expected one linear memory");
                pages = fixedSize(body, MEMORY_PAGES);
            }
            case 6 -> {
                int count = body.count(256);
                for (int i = 0; i < count; i++) {
                    types(body, 1);
                    if (body.u8() > 1) throw invalid("global mutability");
                    constant(body);
                }
            }
            case 7 -> {
                int count = body.count(16);
                for (int i = 0; i < count; i++) {
                    body.name();
                    if (body.u8() > 3) throw invalid("export kind");
                    body.count(2048);
                }
            }
            case 9 -> {
                int count = body.count(64);
                int remaining = 4096;
                for (int i = 0; i < count; i++) {
                    if (body.count(0) != 0) throw invalid("element mode");
                    constant(body);
                    int entries = body.count(remaining);
                    remaining -= entries;
                    for (int item = 0; item < entries; item++) body.count(2048);
                }
            }
            case 10 -> {
                bodies = body.count(2048);
                for (int i = 0; i < bodies; i++) scanFunction(body.region(body.count(65_536)));
            }
            case 11 -> {
                int count = body.count(128);
                for (int i = 0; i < count; i++) {
                    body.count(0);
                    constant(body);
                    body.skip(body.count(body.remaining()));
                }
            }
            default -> throw invalid("unsupported section " + type);
        }
    }

    private void scanFunction(Reader function) {
        int groups = function.count(256), remainingLocals = 256;
        for (int i = 0; i < groups; i++) {
            remainingLocals -= function.count(remainingLocals);
            types(function, 1);
        }
        int depth = 1;
        while (depth > 0) {
            if (++instructions > MAX_INSTRUCTIONS) throw invalid("instruction metadata budget");
            int opcode = function.u8();
            switch (opcode) {
                case 0x00, 0x01, 0x05, 0x0f, 0x1a, 0x1b -> { }
                case 0x02, 0x03, 0x04 -> {
                    if (++depth > CALL_DEPTH) throw invalid("control depth");
                    int result = function.u8();
                    if (result != 0x40 && !numeric(result)) throw invalid("block type");
                }
                case 0x0b -> depth--;
                case 0x0c, 0x0d -> function.count(CALL_DEPTH);
                case 0x0e -> {
                    int labels = function.count(1024);
                    for (int i = 0; i <= labels; i++) function.count(CALL_DEPTH);
                }
                case 0x10 -> function.count(2048);
                case 0x11 -> {
                    function.count(1023);
                    function.count(0);
                }
                case 0x1c -> types(function, function.count(1));
                case 0x20, 0x21, 0x22 -> function.count(288);
                case 0x23, 0x24 -> function.count(255);
                case 0x3f -> function.count(0);
                case 0x41 -> function.leb(5);
                case 0x42 -> function.leb(10);
                case 0x43 -> function.skip(4);
                case 0x44 -> function.skip(8);
                case 0xfc -> {
                    int subcode = function.count(11);
                    if (subcode == 8 || subcode == 9) throw invalid("passive bulk segment");
                    if (subcode >= 10) function.count(0);
                    if (subcode == 10) function.count(0);
                }
                default -> {
                    if (opcode >= 0x28 && opcode <= 0x3e) {
                        function.count(3);
                        function.leb(5);
                    } else if (opcode < 0x45 || opcode > 0xc4) throw invalid("unsupported instruction " + opcode);
                }
            }
        }
        function.end();
    }

    private static void constant(Reader source) {
        switch (source.u8()) {
            case 0x41 -> source.leb(5);
            case 0x42 -> source.leb(10);
            case 0x43 -> source.skip(4);
            case 0x44 -> source.skip(8);
            default -> throw invalid("constant expression");
        }
        if (source.u8() != 0x0b) throw invalid("constant expression end");
    }

    private static int fixedSize(Reader source, int limit) {
        if (source.u8() != 1) throw invalid("memory/table must be fixed-size and unshared");
        int initial = source.count(limit);
        if (source.count(limit) != initial) throw invalid("growth is unavailable");
        return initial;
    }

    private static void types(Reader source, int count) {
        for (int i = 0; i < count; i++) if (!numeric(source.u8())) throw invalid("non-scalar value");
    }

    private static boolean numeric(int value) { return value >= 0x7c && value <= 0x7f; }
    private static IllegalArgumentException invalid(String reason) { return new IllegalArgumentException("Wasm ABI 1: " + reason); }

    private static final class Reader {
        final byte[] data;
        final int end;
        int cursor;

        Reader(byte[] data, int cursor, int end) {
            this.data = data;
            this.cursor = cursor;
            this.end = end;
        }

        int remaining() { return end - cursor; }

        int u8() {
            if (cursor >= end) throw invalid("truncated section");
            return data[cursor++] & 255;
        }

        int count(int maximum) {
            long value = leb(5);
            if (value > maximum) throw invalid("index/count limit " + maximum);
            return (int) value;
        }

        long leb(int maxBytes) {
            long value = 0;
            for (int i = 0; i < maxBytes; i++) {
                int next = u8();
                value |= (long) (next & 127) << (7 * i);
                if (next < 128) return value;
            }
            throw invalid("oversized integer");
        }

        String name() {
            int size = count(128);
            int begin = cursor;
            skip(size);
            return new String(data, begin, size, StandardCharsets.UTF_8);
        }

        Reader region(int size) {
            int begin = cursor;
            skip(size);
            return new Reader(data, begin, cursor);
        }

        void skip(int size) {
            if (size > remaining()) throw invalid("truncated data");
            cursor += size;
        }

        void end() {
            if (cursor != end) throw invalid("trailing bytes");
        }
    }
}
