package dev.expertbridge.examples;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.Multimedia;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiLiveVideo;
import dev.expertbridge.api.UiNodes;
import dev.expertbridge.api.Uis;
import dev.expertbridge.api.Multimedia.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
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
    private final Multimedia media;
    private final Uis uis;
    private Uis.Owner huds;
    private Owner owner;
    private BukkitTask expiration;
    private Thread worker;

    MultimediaExample(VisualExamplesPlugin plugin, ExpertBridgeApi bridge) {
        this.plugin = plugin;
        this.media = bridge.multimedia();
        this.uis = bridge.uis();
        Objects.requireNonNull(plugin.getCommand("bridgemedia")).setExecutor(this);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String alias, String[] arguments) {
        if (arguments.length == 1 && arguments[0].equals("stop")) {
            close();
            sender.sendMessage("Multimedia example stopped.");
            return true;
        }
        if (arguments.length < 2) return false;
        Player viewer = Bukkit.getPlayerExact(arguments[1]);
        Player publisher = arguments.length == 3 ? Bukkit.getPlayerExact(arguments[2]) : null;
        String example = arguments[0];
        boolean blockScreen = example.equals("screen");
        if (viewer == null) {
            sender.sendMessage("The target player must be online.");
            return true;
        }
        if (example.equals("room") && (publisher == null || publisher.equals(viewer))) {
            sender.sendMessage("Select distinct online players for a room.");
            return true;
        }
        if (!example.equals("room") && arguments.length != 2 && !(blockScreen && arguments.length == 4)) return false;
        if (!java.util.Set.of("room", "tone", "spatial", "clip", "hud", "screen").contains(example)) return false;
        boolean video = blockScreen || example.equals("clip") || example.equals("hud");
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
        if (example.equals("hud") && !showHud(viewer, room, source)) {
            close();
            sender.sendMessage("The target does not support live video in its HUD.");
            return true;
        }
        if (spatial) {
            var origin = viewer.getLocation().add(3, 0, 0);
            source.position(new Position(viewer.getWorld().getKey().toString(), origin.getX(), origin.getY(), origin.getZ()));
        }
        expiration = Bukkit.getScheduler().runTaskLater(plugin, this::close, 20L * (blockScreen ? 15 : 8));
        worker = Thread.startVirtualThread(() -> generate(source, video, blockScreen));
        sender.sendMessage(example.equals("clip")
                ? "Media example started. Open Audio and video on the target client to view the clip."
                : "Media example started.");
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
        huds = null;
        expiration = null;
        worker = null;
        owner = null;
    }
}
