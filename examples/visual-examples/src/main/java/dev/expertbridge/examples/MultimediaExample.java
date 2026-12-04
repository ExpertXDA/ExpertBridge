package dev.expertbridge.examples;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.Multimedia;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiLiveVideo;
import dev.expertbridge.api.UiNodes;
import dev.expertbridge.api.Uis;
import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.Multimedia.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/** Media API examples. Game state is read on the server thread and frames are generated off-thread. */
final class MultimediaExample implements CommandExecutor, AutoCloseable {
    private final VisualExamplesPlugin plugin;
    private static final ActionId MEDIA_HUD = new ActionId("expertbridgeexamples:video");
    private static final ActionId VIDEO_MESH = new ActionId("expertbridgeexamples:video_panel_mesh");
    private static final ActionId VIDEO_ASSET = new ActionId("expertbridgeexamples:video_panel");
    private static final String PANEL = "panel";
    private final Multimedia media;
    private final Visuals visuals;
    private final Uis uis;
    private Uis.Owner huds;
    private Owner owner;
    private BukkitTask expiration;
    private Thread worker;
    private UUID panelInstance;
    private List<UUID> panelViewers = List.of();
    private Screen panelVideo;

    MultimediaExample(VisualExamplesPlugin plugin, ExpertBridgeApi bridge) {
        this.plugin = plugin;
        this.media = bridge.multimedia();
        this.uis = bridge.uis();
        this.visuals = bridge.visuals();
        Objects.requireNonNull(plugin.getCommand("bridgemedia")).setExecutor(this);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String alias, String[] arguments) {
        if (arguments.length == 1 && arguments[0].equals("stop")) {
            close();
            sender.sendMessage("Multimedia example stopped.");
            return true;
        }
        if (arguments.length == 1 && arguments[0].equals("mesh-off") && panelVideo != null) {
            panelVideo.close();
            panelVideo = null;
            sender.sendMessage("The mesh uses its original texture.");
            return true;
        }
        if (arguments.length < 2) return false;
        Player viewer = Bukkit.getPlayerExact(arguments[1]);
        Player publisher = arguments.length == 3 ? Bukkit.getPlayerExact(arguments[2]) : null;
        String example = arguments[0];
        boolean blockScreen = example.equals("screen");
        boolean meshScreen = example.equals("mesh");
        if (viewer == null) {
            sender.sendMessage("The target player must be online.");
            return true;
        }
        if (example.equals("room") && (publisher == null || publisher.equals(viewer))) {
            sender.sendMessage("Select distinct online players for a room.");
            return true;
        }
        if (meshScreen && arguments.length == 3 && (publisher == null || publisher.equals(viewer))) {
            sender.sendMessage("The optional observer must be another online player.");
            return true;
        }
        if (!example.equals("room") && arguments.length != 2
                && !(blockScreen && arguments.length == 4) && !(meshScreen && arguments.length == 3)) return false;
        if (!java.util.Set.of("room", "tone", "spatial", "clip", "hud", "screen", "mesh").contains(example)) return false;
        boolean video = blockScreen || meshScreen || example.equals("clip") || example.equals("hud");
        var capabilities = media.capabilities(viewer.getUniqueId());
        if (video ? !capabilities.video() : capabilities.availableAudio().isEmpty()) {
            sender.sendMessage("The target has no compatible media provider.");
            return true;
        }
        BlockScreen placement = null;
        if (blockScreen) {
            try {
                int width = arguments.length == 4 ? Integer.parseInt(arguments[2]) : 1;
                int height = arguments.length == 4 ? Integer.parseInt(arguments[3]) : 1;
                placement = screenPlacement(viewer, width, height);
            } catch (IllegalArgumentException invalid) {
                sender.sendMessage(invalid.getMessage());
                return true;
            }
        }
        close();
        owner = media.owner(plugin.getName());
        if (example.equals("room")) {
            Channel audio = owner.open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
            audio.access(viewer.getUniqueId(), Access.BOTH);
            audio.access(publisher.getUniqueId(), Access.BOTH);
            Channel videoRoom = owner.open(new Policy(Format.JPEG, Routing.DIRECT, Category.PRESENTATION, 0, 1));
            videoRoom.access(viewer.getUniqueId(), new Access(false, true));
            videoRoom.access(publisher.getUniqueId(), new Access(true, false));
            expiration = Bukkit.getScheduler().runTaskLater(plugin, this::close, 20L * 30);
            sender.sendMessage("Example room opened for 30 seconds. The publisher can select video room " + videoRoom.id());
            return true;
        }
        boolean spatial = example.equals("spatial");
        Channel room = owner.open(new Policy(video ? Format.JPEG : Format.PCM_16K_MONO,
                spatial ? Routing.SPATIAL : Routing.DIRECT, video ? Category.PRESENTATION : Category.EFFECT,
                spatial ? 24 : 0, 1));
        room.access(viewer.getUniqueId(), new Access(false, true));
        Source source = room.source();
        if (placement != null) room.screen(placement, source.id());
        if (meshScreen && !showMesh(viewer, publisher, room, source)) {
            close();
            sender.sendMessage("Could not place the authored video mesh.");
            return true;
        }
        if (example.equals("hud") && !showHud(viewer, room, source)) {
            close();
            sender.sendMessage("The target does not support live video in its HUD.");
            return true;
        }
        if (spatial) {
            var origin = viewer.getLocation().add(3, 0, 0);
            source.position(new Position(viewer.getWorld().getKey().toString(), origin.getX(), origin.getY(), origin.getZ()));
        }
        boolean worldVideo = blockScreen || meshScreen;
        expiration = Bukkit.getScheduler().runTaskLater(plugin, this::close, 20L * (worldVideo ? 15 : 8));
        worker = Thread.startVirtualThread(() -> generate(source, video, worldVideo));
        sender.sendMessage(example.equals("clip")
                ? "Media example started. Open Audio and video on the target client to view the clip."
                : "Media example started.");
        return true;
    }

    private boolean showMesh(Player viewer, Player observer, Channel room, Source source) {
        UUID instanceId = UUID.randomUUID();
        try {
            var fallback = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
            for (int x = 0; x < 2; x++)
                for (int y = 0; y < 2; y++) fallback.setRGB(x, y, 0xffffc030);
            var bytes = new ByteArrayOutputStream();
            if (!ImageIO.write(fallback, "PNG", bytes)) return false;
            var surface = new VisualMesh.Part(PANEL, List.of(
                    new VisualMesh.Vertex(-1.3f, -.7f, 0, 0, 1),
                    new VisualMesh.Vertex(1.3f, -.7f, 0, 1, 1),
                    new VisualMesh.Vertex(1.1f, .7f, 0, 1, 0),
                    new VisualMesh.Vertex(-1.1f, .7f, 0, 0, 0)),
                    List.of(new VisualMesh.Triangle(0, 1, 2), new VisualMesh.Triangle(0, 2, 3)));
            if (!visuals.registerMesh(new VisualMesh.Asset(VIDEO_MESH, List.of(surface),
                    new VisualMesh.Png(2, 2, bytes.toByteArray())))) return false;
        } catch (IOException invalid) {
            return false;
        }
        panelInstance = instanceId;
        panelViewers = observer == null ? List.of(viewer.getUniqueId()) : List.of(viewer.getUniqueId(), observer.getUniqueId());
        var model = new Visuals.Model(VIDEO_MESH.value(), 1, Visuals.Vec.ZERO, PANEL);
        visuals.register(new Visuals.Asset(VIDEO_ASSET, List.of(new Visuals.Part(PANEL, "", Visuals.Bone.INHERIT,
                Visuals.Kind.MODEL, Visuals.Transform.IDENTITY, List.of(model), 1, Visuals.View.ALWAYS, 0, 0))));
        var eye = viewer.getEyeLocation();
        var position = eye.clone().add(eye.getDirection().multiply(4));
        double halfYaw = Math.toRadians(180 - eye.getYaw()) / 2;
        var rotate = new Visuals.Rotation(0, (float) Math.sin(halfYaw), 0, (float) Math.cos(halfYaw));
        var origin = new Visuals.Vec(position.getX(), position.getY(), position.getZ());
        var anchor = Visuals.Attachment.world(viewer.getWorld().getKey().toString(), origin);
        var transform = new Visuals.Transform(Visuals.Vec.ZERO, rotate, Visuals.Vec.ONE);
        var panel = new Visuals.Instance(instanceId, 1, VIDEO_ASSET, anchor, transform, List.of());
        for (var player : panelViewers) {
            if (!visuals.put(player, panel)) return false;
            visuals.material(player, new Visuals.Material(instanceId, PANEL, Visuals.Lighting.EMISSIVE, 1));
        }
        panelVideo = room.meshScreen(new MeshScreen(instanceId, PANEL), source.id());
        return true;
    }

    private static BlockScreen screenPlacement(Player player, int width, int height) {
        var hit = player.rayTraceBlocks(8);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null)
            throw new IllegalArgumentException("Look at the lower-left block face within 8 blocks.");
        var block = hit.getHitBlock();
        var face = ScreenFace.valueOf(hit.getHitBlockFace().name());
        var right = BlockFace.valueOf(face.right().name());
        var up = BlockFace.valueOf(face.up().name());
        double depth = outerDepth(block, face);
        var placement = new BlockScreen(block.getWorld().getKey().toString(), block.getX(), block.getY(), block.getZ(),
                face, width, height, depth);
        for (int h = 0; h < height; h++) {
            for (int w = 0; w < width; w++) {
                int x = block.getX() + right.getModX() * w + up.getModX() * h;
                int y = block.getY() + right.getModY() * w + up.getModY() * h;
                int z = block.getZ() + right.getModZ() * w + up.getModZ() * h;
                if (!block.getWorld().isChunkLoaded(x >> 4, z >> 4))
                    throw new IllegalArgumentException("The whole screen must be in loaded chunks.");
                var cell = block.getWorld().getBlockAt(x, y, z);
                var box = cell.getBoundingBox();
                if (Math.abs(outerDepth(cell, face) - depth) > 1.0 / 1024
                        || extent(box, face.right()) < 1 - 1.0 / 1024 || extent(box, face.up()) < 1 - 1.0 / 1024)
                    throw new IllegalArgumentException("The backing faces must form a continuous rectangle on one plane.");
            }
        }
        return placement;
    }

    private static double outerDepth(Block block, ScreenFace face) {
        var box = block.getBoundingBox();
        return switch (face) {
            case NORTH -> block.getZ() + 1 - box.getMinZ();
            case SOUTH -> box.getMaxZ() - block.getZ();
            case WEST -> block.getX() + 1 - box.getMinX();
            case EAST -> box.getMaxX() - block.getX();
            case DOWN -> block.getY() + 1 - box.getMinY();
            case UP -> box.getMaxY() - block.getY();
        };
    }

    private static double extent(org.bukkit.util.BoundingBox box, ScreenFace direction) {
        return switch (direction) {
            case NORTH, SOUTH -> box.getWidthZ();
            case EAST, WEST -> box.getWidthX();
            case UP, DOWN -> box.getHeight();
        };
    }

    private boolean showHud(Player player, Channel channel, Source source) {
        var node = UiNodes.node("video", UiDocument.Kind.LIVE_VIDEO).at(8, 8).size(122, 69)
                .text("Waiting for video").liveVideo(new UiLiveVideo(channel.id(), source.id())).build();
        var document = new UiDocument(MEDIA_HUD, 34, node, UiDocument.Surface.HUD);
        var id = player.getUniqueId();
        if (uis.capabilities(id).filter(peer -> peer.supports(document)).isEmpty()) return false;
        huds = uis.register("expertbridgeexamples");
        return huds.hud(id, document);
    }

    private void generate(Source source, boolean video, boolean blockScreen) {
        try {
            TimeUnit.SECONDS.sleep(1);
            long start = System.nanoTime();
            int count = video ? (blockScreen ? 60 : 25) : 120;
            long period = video ? 200_000_000L : 20_000_000L;
            Format format = video ? Format.JPEG : Format.PCM_16K_MONO;
            for (int frame = 0; frame < count; frame++) {
                long wait = start + period * frame - System.nanoTime();
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
                source.publish(new Frame(format, frame, video ? picture(frame % 25) : tone(frame)));
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalStateException failure) {
            if (!Thread.currentThread().isInterrupted())
                plugin.getLogger().info("The media example ended before all frames were sent.");
        }
    }

    private static byte[] picture(int index) throws IOException {
        var image = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.BLACK);
            graphics.fillRect(0, 0, 320, 180);
            graphics.setColor(index < 13 ? Color.MAGENTA : Color.CYAN);
            graphics.fillRect(index < 13 ? 20 : 208, 52, 92, 75);
        } finally {
            graphics.dispose();
        }
        var bytes = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "JPEG", bytes)) throw new IOException("JPEG encoder unavailable");
        return bytes.toByteArray();
    }

    private static byte[] tone(int frame) {
        var bytes = new byte[640];
        for (int sample = 0; sample < 320; sample++) {
            int value = (int) (6000 * Math.sin(2 * Math.PI * 660 * (frame * 320 + sample) / 16000));
            bytes[sample * 2] = (byte) value;
            bytes[sample * 2 + 1] = (byte) (value >> 8);
        }
        return bytes;
    }

    @Override public void close() {
        if (expiration != null) expiration.cancel();
        if (worker != null) worker.interrupt();
        if (huds != null) huds.close();
        if (owner != null) owner.close();
        if (panelInstance != null) {
            for (var viewer : panelViewers) visuals.remove(viewer, panelInstance);
            visuals.unregister(VIDEO_ASSET);
            visuals.unregisterMesh(VIDEO_MESH);
        }
        panelVideo = null;
        panelInstance = null;
        panelViewers = List.of();
        huds = null;
        expiration = null;
        worker = null;
        owner = null;
    }
}
