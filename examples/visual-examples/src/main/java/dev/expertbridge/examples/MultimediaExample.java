package dev.expertbridge.examples;

import dev.expertbridge.api.Multimedia;
import dev.expertbridge.api.Multimedia.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/** Media API examples. Game state is read on the server thread and frames are generated off-thread. */
final class MultimediaExample implements CommandExecutor, AutoCloseable {
    private final VisualExamplesPlugin plugin;
    private final Multimedia media;
    private Owner owner;
    private BukkitTask expiration;
    private Thread worker;

    MultimediaExample(VisualExamplesPlugin plugin, Multimedia media) {
        this.plugin = plugin;
        this.media = media;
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
        if (viewer == null) {
            sender.sendMessage("The target player must be online.");
            return true;
        }
        if (example.equals("room") && (publisher == null || publisher.equals(viewer))) {
            sender.sendMessage("Select distinct online players for a room.");
            return true;
        }
        if (!example.equals("room") && arguments.length != 2) return false;
        if (!java.util.Set.of("room", "tone", "spatial", "clip").contains(example)) return false;
        if (media.capabilities(viewer.getUniqueId()).availableAudio().isEmpty() && !example.equals("clip")
                || example.equals("clip") && !media.capabilities(viewer.getUniqueId()).video()) {
            sender.sendMessage("The target has no compatible media provider.");
            return true;
        }
        close();
        owner = media.owner(plugin.getName());
        if (example.equals("room")) {
            Channel audio = owner.open(new Policy(Format.PCM_16K_MONO, Routing.DIRECT, Category.SPEECH, 0, 1));
            audio.access(viewer.getUniqueId(), Access.BOTH);
            audio.access(publisher.getUniqueId(), Access.BOTH);
            Channel video = owner.open(new Policy(Format.JPEG, Routing.DIRECT, Category.PRESENTATION, 0, 1));
            video.access(viewer.getUniqueId(), new Access(false, true));
            video.access(publisher.getUniqueId(), new Access(true, false));
            expiration = Bukkit.getScheduler().runTaskLater(plugin, this::close, 20L * 30);
            sender.sendMessage("Example room opened for 30 seconds. The publisher can select video room " + video.id());
            return true;
        }
        boolean video = example.equals("clip");
        boolean spatial = example.equals("spatial");
        Channel room = owner.open(new Policy(video ? Format.JPEG : Format.PCM_16K_MONO,
                spatial ? Routing.SPATIAL : Routing.DIRECT, video ? Category.PRESENTATION : Category.EFFECT,
                spatial ? 24 : 0, 1));
        room.access(viewer.getUniqueId(), new Access(false, true));
        Source source = room.source();
        if (spatial) {
            var origin = viewer.getLocation().add(3, 0, 0);
            source.position(new Position(viewer.getWorld().getKey().toString(), origin.getX(), origin.getY(), origin.getZ()));
        }
        expiration = Bukkit.getScheduler().runTaskLater(plugin, this::close, 20L * 8);
        worker = Thread.startVirtualThread(() -> generate(source, video));
        sender.sendMessage("Media example started. Open Audio and video on the target client to view a clip.");
        return true;
    }

    private void generate(Source source, boolean video) {
        try {
            TimeUnit.SECONDS.sleep(1);
            long start = System.nanoTime();
            int count = video ? 25 : 120;
            long period = video ? 200_000_000L : 20_000_000L;
            Format format = video ? Format.JPEG : Format.PCM_16K_MONO;
            for (int frame = 0; frame < count; frame++) {
                long wait = start + period * frame - System.nanoTime();
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
                source.publish(new Frame(format, frame, video ? picture(frame) : tone(frame)));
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
        if (owner != null) owner.close();
        expiration = null;
        worker = null;
        owner = null;
    }
}
