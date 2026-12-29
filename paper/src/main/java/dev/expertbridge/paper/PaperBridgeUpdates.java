package dev.expertbridge.paper;

import dev.expertbridge.core.ModVersion;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.Executors;

final class PaperBridgeUpdates implements AutoCloseable {
    static final String PERMISSION = "expertbridge.admin.update";
    private static final long CHECK_PERIOD = 20L * 60 * 60 * 6;
    private static final long COMMAND_COOLDOWN = Duration.ofSeconds(30).toNanos();
    private static final String STAGED_NAME = "ExpertBridge.jar";

    private final BridgePlugin plugin;
    private final PaperClientMessages clientMessages;
    private final GitHubBridgeReleases releases = new GitHubBridgeReleases(System.getenv("EXPERTBRIDGE_GITHUB_TOKEN"));
    private final String installed;
    private final String apiVersion;
    private final Path updateFolder;
    private final boolean enabled;
    private final boolean automatic;
    private final boolean notifyOperators;
    private final boolean announceInstalled;
    private final java.util.concurrent.ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ExpertBridge-updates");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean closed;
    private GitHubBridgeReleases.Release available;
    private URI installedPage;
    private String stagedVersion;
    private String announcedVersion;
    private boolean running;
    private long lastCheck;

    PaperBridgeUpdates(BridgePlugin plugin, PaperClientMessages clientMessages) {
        this.plugin = plugin;
        this.clientMessages = clientMessages;
        installed = plugin.getDescription().getVersion();
        apiVersion = plugin.getDescription().getAPIVersion();
        updateFolder = plugin.getServer().getUpdateFolder().isBlank() ? null
                : plugin.getServer().getUpdateFolderFile().toPath().toAbsolutePath().normalize();
        var config = plugin.getConfig();
        enabled = config.getBoolean("updates.enabled", true);
        automatic = config.getBoolean("updates.auto-install", false);
        notifyOperators = config.getBoolean("updates.notify-operators", true);
        announceInstalled = config.getBoolean("updates.announce-installed", true);
    }

    void start() {
        Path state = plugin.getDataFolder().toPath().resolve("last-server-version");
        try {
            if (recordVersion(state, installed) && announceInstalled) {
                installedPage = GitHubBridgeReleases.installedReleasePage(installed).orElse(null);
                if (installedPage != null) plugin.getLogger().info("ExpertBridge updated to " + installed
                        + ". Matching client release: " + installedPage);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not record the ExpertBridge version for upgrade announcements");
        }
        if (enabled) plugin.getServer().getScheduler().runTaskTimer(plugin, () -> request(null, automatic), 1, CHECK_PERIOD);
    }

    void join(Player player) {
        clientMessages.announceVoiceVersion(player);
        if (installedPage != null) clientMessages.announceInstalled(player);
        if (notifyOperators && player.isOp() && available != null) report(player, available);
    }

    boolean command(CommandSender sender, String[] args) {
        if (!sender.hasPermission(PERMISSION)) {
            sender.sendMessage("No permission: " + PERMISSION);
            return true;
        }
        final boolean install = args.length == 2 && args[1].equalsIgnoreCase("install");
        if (args.length > 2 || args.length == 2 && !install && !args[1].equalsIgnoreCase("check")) {
            sender.sendMessage("Usage: /expertbridge update [check|install]");
            return true;
        }
        if (!enabled) sender.sendMessage("ExpertBridge update checks are disabled in config.yml.");
        else request(sender, install);
        return true;
    }

    private void request(CommandSender sender, boolean install) {
        if (closed) return;
        long start = System.nanoTime();
        if (running) {
            if (sender != null) sender.sendMessage("ExpertBridge is already checking for an update.");
            return;
        }
        if (sender != null && !install && lastCheck != 0 && start - lastCheck < COMMAND_COOLDOWN) {
            if (available != null) report(sender, available);
            else sender.sendMessage("ExpertBridge checked recently. Try again in 30 seconds.");
            return;
        }
        if (sender != null && install && updateFolder == null) {
            sender.sendMessage("The server plugin update folder is disabled. Use /expertbridge update check for the release link.");
            return;
        }
        running = true;
        lastCheck = start;
        String previouslyStaged = stagedVersion;
        if (sender != null) sender.sendMessage("Checking GitHub for a stable ExpertBridge release…");
        worker.execute(() -> {
            GitHubBridgeReleases.Release found = null;
            boolean staged = false;
            String error = null;
            try {
                found = releases.latest(installed).orElse(null);
                if (found != null && install && updateFolder != null && found.asset() != null
                        && !found.version().equals(previouslyStaged)) {
                    stage(found);
                    staged = true;
                }
            } catch (IOException | RuntimeException e) {
                error = e instanceof IOException && e.getMessage() != null
                        && e.getMessage().startsWith("GitHub release check returned HTTP ")
                        ? e.getMessage() : "Could not check or stage the update";
            }
            var result = found;
            var failure = error;
            boolean installedForRestart = staged;
            if (!closed) {
                try {
                    plugin.getServer().getScheduler().runTask(plugin, () -> complete(sender, result, failure, installedForRestart));
                } catch (IllegalPluginAccessException ignored) {
                    // The plugin was disabled while the worker was finishing.
                }
            }
        });
    }

    private void complete(CommandSender sender, GitHubBridgeReleases.Release found, String failure, boolean staged) {
        if (closed) return;
        running = false;
        if (failure == null || found != null) available = found;
        if (staged) {
            stagedVersion = found.version();
            plugin.getLogger().info("ExpertBridge " + stagedVersion + " staged for the next restart. Client release: " + found.page());
        }
        if (failure != null) {
            plugin.getLogger().warning(failure + ". Check GitHub access and the server plugin update directory.");
            if (sender != null) sender.sendMessage(failure + ".");
        }
        if (found != null && !found.version().equals(announcedVersion)) {
            announcedVersion = found.version();
            if (!staged) plugin.getLogger().info("ExpertBridge " + found.version()
                    + " is available. /expertbridge update install or download manually: " + found.page());
            if (notifyOperators)
                for (Player player : plugin.getServer().getOnlinePlayers())
                    if (player.isOp() && player != sender) report(player, found);
        }
        if (sender != null && (!(sender instanceof Player p) || p.isOnline()) && sender.hasPermission(PERMISSION)) {
            if (found != null) report(sender, found);
            else if (failure == null) sender.sendMessage("No newer stable ExpertBridge release was found.");
        }
    }

    private void report(CommandSender sender, GitHubBridgeReleases.Release found) {
        boolean staged = found.version().equals(stagedVersion);
        boolean russian = sender instanceof Player player && ru(player);
        String title = russian ? "ExpertBridge " + found.version() + (staged ? " готов к установке при рестарте" : " доступен")
                : "ExpertBridge " + found.version() + (staged ? " staged for the next restart" : " is available");
        link(sender, title, found.page());
        found.notes().lines().map(String::strip).filter(line -> !line.isEmpty()).limit(4)
                .forEach(line -> sender.sendMessage(line.length() <= 150 ? line : line.substring(0, 149) + "…"));
        if (!staged && found.asset() != null && updateFolder != null && sender.hasPermission(PERMISSION))
            sender.sendMessage("/expertbridge update install");
    }

    static void link(CommandSender sender, String text, URI page) {
        if (sender instanceof Player player) {
            var component = new TextComponent(text + " [GitHub]");
            component.setColor(ChatColor.AQUA);
            component.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, page.toString()));
            player.spigot().sendMessage(component);
        } else sender.sendMessage(text + " " + page);
    }

    private static boolean ru(Player player) {
        return player.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");
    }

    private void stage(GitHubBridgeReleases.Release release) throws IOException {
        Files.createDirectories(updateFolder);
        if (!Files.isDirectory(updateFolder, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid update folder");
        Path target = updateFolder.resolve(STAGED_NAME);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            if (matches(target, release.asset())) {
                GitHubBridgeReleases.verifyJar(target, release.version(), apiVersion);
                return;
            }
            throw new IOException("Another ExpertBridge file is already staged");
        }
        Path temporary = Files.createTempFile(updateFolder, ".expertbridge-", ".tmp");
        try {
            releases.download(release, temporary);
            GitHubBridgeReleases.verifyJar(temporary, release.version(), apiVersion);
            synchronized (this) {
                if (closed) return;
                Files.createLink(target, temporary);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static boolean matches(Path file, GitHubBridgeReleases.Asset asset) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) != asset.bytes()) return false;
        var hash = GitHubBridgeReleases.sha256();
        try (var input = new DigestInputStream(Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS), hash)) {
            var buffer = new byte[16384];
            long size = 0;
            for (int count; (count = input.read(buffer)) != -1;) {
                size += count;
                if (size > asset.bytes()) return false;
            }
            if (size != asset.bytes()) return false;
        }
        return HexFormat.of().formatHex(hash.digest()).equals(asset.sha256());
    }

    static boolean recordVersion(Path state, String version) throws IOException {
        String previous = Files.isRegularFile(state, LinkOption.NOFOLLOW_LINKS) && Files.size(state) <= 128
                ? Files.readString(state, StandardCharsets.UTF_8).trim() : "";
        if (version.equals(previous)) return false;
        Files.createDirectories(state.getParent());
        Path temporary = Files.createTempFile(state.getParent(), ".last-server-version-", ".tmp");
        try {
            Files.writeString(temporary, version + '\n', StandardCharsets.UTF_8);
            Files.move(temporary, state, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return ModVersion.older(previous, version);
    }

    @Override public synchronized void close() {
        closed = true;
        worker.shutdownNow();
    }
}
