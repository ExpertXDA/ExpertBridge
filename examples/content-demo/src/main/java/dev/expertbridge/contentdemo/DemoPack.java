package dev.expertbridge.contentdemo;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/** Reproducible, namespaced model pack for the relay exhibit. */
final class DemoPack {
    private static final String PREFIX = "assets/bridgecontent/";
    private record Box(int x, int y, int z, int endX, int endY, int endZ, String texture) {
        String element() {
            var faces = new ArrayList<String>();
            for (String face : List.of("up", "down", "north", "south", "west", "east")) {
                faces.add("\"" + face + "\":{\"texture\":\"#" + texture + "\"}");
            }
            return "{\"from\":[%d,%d,%d],\"to\":[%d,%d,%d],\"faces\":{%s}}"
                    .formatted(x, y, z, endX, endY, endZ, String.join(",", faces));
        }
    }

    private DemoPack() {}

    static byte[] archive() throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(buffer)) {
            json(zip, "pack.mcmeta", """
                    {"pack":{"description":"ExpertBridge relay exhibit","min_format":[75,0],"max_format":[75,0]}}
                    """);
            texture(zip, "item/frame", 16, 16, 0xff344752, 0xff526975);
            texture(zip, "item/idle", 16, 16, 0xffb16640, 0xffe6bf78);
            texture(zip, "item/live", 16, 16, 0xff188998, 0xff92f0ca);
            texture(zip, "entity/equipment/humanoid/relay", 64, 32, 0xff265a67, 0xff349e9a);
            texture(zip, "entity/equipment/humanoid/relay_trim", 64, 32, 0x00000000, 0xffecc274);
            asset(zip, "equipment/relay_suit.json", """
                    {"layers":{"humanoid":[{"texture":"bridgecontent:relay"},{"texture":"bridgecontent:relay_trim"}]}}
                    """);
            item(zip, "relay_suit", "minecraft:item/iron_chestplate");
            for (String state : List.of("idle", "live")) {
                String relay = "relay_" + state;
                model(zip, relay, state, List.of(
                        new Box(0, 0, 0, 16, 3, 16, "frame"), new Box(0, 13, 0, 16, 16, 16, "frame"),
                        new Box(0, 3, 0, 3, 13, 3, "frame"), new Box(13, 3, 0, 16, 13, 3, "frame"),
                        new Box(0, 3, 13, 3, 13, 16, "frame"), new Box(13, 3, 13, 16, 13, 16, "frame"),
                        new Box(4, 4, 4, 12, 12, 12, "accent")));
                item(zip, relay, "bridgecontent:item/" + relay);
                model(zip, "probe_" + state, state, List.of(
                        new Box(7, 0, 7, 9, 12, 9, "frame"), new Box(4, 10, 4, 12, 12, 12, "frame"),
                        new Box(5, 12, 5, 11, 16, 11, "accent")));
            }
            asset(zip, "items/relay_probe.json", """
                    {"model":{"type":"minecraft:range_dispatch","property":"minecraft:custom_model_data","index":0,
                      "fallback":{"type":"minecraft:model","model":"bridgecontent:item/probe_idle"},
                      "entries":[{"threshold":0.65,"model":{"type":"minecraft:model","model":"bridgecontent:item/probe_live"}}]}}
                    """);
            for (String state : List.of("east_west", "north_south", "west_south", "terminal")) {
                var rails = new ArrayList<Box>();
                rails.add(new Box(6, 0, 6, 10, 2, 10, "accent"));
                if (state.equals("east_west") || state.equals("west_south"))
                    rails.add(new Box(0, 0, 7, state.equals("east_west") ? 16 : 8, 2, 9, "frame"));
                if (state.equals("north_south") || state.equals("west_south"))
                    rails.add(new Box(7, 0, state.equals("north_south") ? 0 : 8, 9, 2, 16, "frame"));
                String key = "channel_" + state;
                model(zip, key, "live", rails);
                item(zip, key, "bridgecontent:item/" + key);
            }
        }
        return buffer.toByteArray();
    }

    private static void model(ZipOutputStream zip, String id, String accent, List<Box> boxes) throws IOException {
        asset(zip, "models/item/" + id + ".json", """
                {"textures":{"frame":"bridgecontent:item/frame","accent":"bridgecontent:item/%s",
                             "particle":"bridgecontent:item/frame"},
                 "display":{"firstperson_righthand":{"rotation":[14,-28,12],"scale":[0.85,0.85,0.85]},
                            "thirdperson_righthand":{"rotation":[55,0,10],"scale":[0.72,0.72,0.72]},
                            "gui":{"rotation":[23,35,0],"scale":[0.8,0.8,0.8]}},
                 "elements":[%s]}
                """.formatted(accent, String.join(",", boxes.stream().map(Box::element).toList())));
    }

    private static void item(ZipOutputStream zip, String id, String model) throws IOException {
        asset(zip, "items/" + id + ".json",
                "{\"model\":{\"type\":\"minecraft:model\",\"model\":\"" + model + "\"}}");
    }

    private static void texture(ZipOutputStream zip, String id, int width, int height, int base, int highlight)
            throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) image.setRGB(x, y, (x + y * 3) % 8 == 0 ? highlight : base);
        }
        var data = new ByteArrayOutputStream();
        ImageIO.write(image, "png", data);
        add(zip, PREFIX + "textures/" + id + ".png", data.toByteArray());
    }

    private static void asset(ZipOutputStream zip, String name, String content) throws IOException {
        json(zip, PREFIX + name, content);
    }

    private static void json(ZipOutputStream zip, String name, String content) throws IOException {
        add(zip, name, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void add(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        var entry = new ZipEntry(name);
        entry.setTime(0);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }
}
