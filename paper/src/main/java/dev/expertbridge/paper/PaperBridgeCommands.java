package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.BridgeClients;
import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.ResourceProfiles;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.BridgeServer;
import dev.expertbridge.core.ServerAnimations;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.UUID;

final class PaperBridgeCommands implements CommandExecutor {
    private final BridgePlugin plugin;
    private final BridgeClients clients;
    private final PaperClientMessages messages;
    private final ServerAnimations animations;
    private final Visuals visuals;
    private final PaperBridgeUpdates updates;

    PaperBridgeCommands(
            BridgePlugin plugin,
            BridgeClients clients,
            PaperClientMessages messages,
            ServerAnimations animations,
            Visuals visuals,
            PaperBridgeUpdates updates) {
        this.plugin = plugin;
        this.clients = clients;
        this.messages = messages;
        this.animations = animations;
        this.visuals = visuals;
        this.updates = updates;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("update")) return updates.command(sender, args);
        if (args.length >= 1 && args[0].equalsIgnoreCase("resources"))
            return resourceCommand(sender, args);
        if (args.length == 1 && args[0].equalsIgnoreCase("physics")) {
            if (!sender.hasPermission("expertbridge.admin.status")) sender.sendMessage("No permission: expertbridge.admin.status");
            else if (clients instanceof ExpertBridgeApi bridge && bridge.hasPhysics()) sender.sendMessage(new TreeMap<>(bridge.physics().diagnostics()).toString());
            else sender.sendMessage("Physics adapter unavailable");
            return true;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("animation"))
            return animationCommand(sender, args);
        if (args.length == 2 && args[0].equalsIgnoreCase("status")) {
            if (!sender.hasPermission("expertbridge.admin.status")) {
                sender.sendMessage("No permission: expertbridge.admin.status");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            sender.sendMessage(!visibleTarget(sender, target) ? "Player is not online or visible" : messages.status(target));
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Usage: expertbridge status <player>");
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("download")) {
            if (args.length > 2 || args.length == 2 && !args[1].equalsIgnoreCase("all"))
                sender.sendMessage("Usage: /expertbridge download [all]");
            else messages.download(p, clients.state(p.getUniqueId()), args.length == 2);
        }
        else p.sendMessage(messages.status(p));
        return true;
    }

    private boolean resourceCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("expertbridge.admin.status")) {
            sender.sendMessage("No permission: expertbridge.admin.status");
            return true;
        }
        if (args.length > 2 || args.length == 1 && !(sender instanceof Player)) {
            sender.sendMessage("Usage: expertbridge resources [player]");
            return true;
        }
        Player target = args.length == 1 ? (Player) sender : Bukkit.getPlayerExact(args[1]);
        if (!visibleTarget(sender, target)) {
            sender.sendMessage("Player is not online or visible");
            return true;
        }
        sender.sendMessage("ExpertBridge resources: " + target.getName() + " | "
                + clients.state(target.getUniqueId()) + " | VisualAPI: "
                + (visuals == null ? "unavailable" : Integer.toString(visuals.version(target.getUniqueId())))
                + " (GUI requires " + Visuals.GUI_RESOURCE_VERSION + ") | submitted bytes are not an ACK");
        if (clients instanceof BridgeServer bridge) {
            for (var catalog : bridge.resourceCatalogDiagnostics(target.getUniqueId())) {
                sender.sendMessage(catalogLine(catalog));
                new TreeMap<>(catalog.components()).forEach((id, component) -> sender.sendMessage("  " + id
                        + " | stage=" + component.stage() + " | revision=" + component.revision()
                        + " | ownerGeneration=" + component.ownerGeneration()));
            }
        }
        if (visuals == null) {
            sender.sendMessage("Resource diagnostics unavailable");
            return true;
        }
        var rows = new TreeMap<>(visuals.resourceStatus(target.getUniqueId()));
        if (rows.isEmpty()) {
            sender.sendMessage("No resource delivery records, or this adapter does not expose diagnostics");
            return true;
        }
        var catalogs = visuals.catalogStatus(target.getUniqueId());
        rows.entrySet().stream().limit(64).forEach(entry -> sender.sendMessage(resourceLine(entry.getKey(), entry.getValue())
                + " | catalog=" + catalogs.getOrDefault(entry.getKey(), Visuals.CatalogStage.UNKNOWN)));
        return true;
    }

    static boolean visibleTarget(CommandSender sender, Player target) {
        return target != null && (!(sender instanceof Player viewer) || viewer.canSee(target));
    }

    static String catalogLine(ResourceProfiles.CatalogStatus catalog) {
        return "catalog=" + catalog.catalog() + " | stage=" + catalog.stage() + " | epoch=" + catalog.epoch()
                + " | revision=" + catalog.revision() + " | reason=" + catalog.failure();
    }

    static String resourceLine(String namespace, Visuals.ResourceStatus status) {
        return namespace + ": " + status.stage() + " | attempts=" + status.attempts()
                + " | submitted=" + status.sentBytes() + "/"
                + (status.totalBytes() < 0 ? "unknown" : Long.toString(status.totalBytes()))
                + " | reason=" + status.reason();
    }

    private boolean animationCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("expertbridge.admin.status")) {
            sender.sendMessage("No permission: expertbridge.admin.status");
            return true;
        }
        if (animations == null) {
            sender.sendMessage("Animation adapter unavailable");
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("stats") && args.length == 2) {
            sender.sendMessage(new TreeMap<>(animations.diagnostics()).toString());
            return true;
        }
        boolean lab = Boolean.getBoolean("expertbridge.lab");
        if (!lab && !plugin.getConfig().getBoolean("animation.debug-commands", false)) {
            sender.sendMessage("Enable animation.debug-commands to inspect animation sessions");
            return true;
        }
        try {
            if (action.equals("inspect") && args.length == 3) {
                sender.sendMessage(
                        animations
                                .inspect(animationTarget(args[2]))
                                .map(Object::toString)
                                .orElse("Animation target unavailable"));
                return true;
            }
            if (action.equals("sessions") && (args.length == 2 || args.length == 3)) {
                var sessions =
                        animations.sessions(args.length == 3 ? animationTarget(args[2]) : null);
                sender.sendMessage("Animation sessions " + sessions.size());
                sessions.stream().limit(32).forEach(row -> sender.sendMessage(row.toString()));
                return true;
            }
            if (action.equals("stop") && args.length == 3) {
                sender.sendMessage(
                        animations.stopSession(UUID.fromString(args[2]))
                                ? "Animation session stopped"
                                : "Animation session unavailable");
                return true;
            }
            if (action.equals("validate") && args.length == 3) {
                sender.sendMessage(
                        animations
                                .validateAsset(new ActionId(args[2]))
                                .map(Object::toString)
                                .orElse("Animation clip unavailable"));
                return true;
            }
            if (lab && action.equals("metrics") && args.length == 2) {
                sender.sendMessage("ANIMATION_TICK_NS " + new TreeMap<>(animations.takeTiming()));
                return true;
            }
        } catch (IllegalArgumentException error) {
            sender.sendMessage("Animation command rejected: " + error.getMessage());
            return true;
        }
        sender.sendMessage("Usage: expertbridge animation <stats|inspect|sessions|stop|validate>");
        return true;
    }

    private static UUID animationTarget(String value) {
        var player = Bukkit.getPlayerExact(value);
        return player == null ? UUID.fromString(value) : player.getUniqueId();
    }

    static List<String> suggestions(CommandSender sender, String[] args) {
        return suggestions(sender, args, Bukkit.getOnlinePlayers());
    }

    static List<String> suggestions(CommandSender sender, String[] args,
                                    java.util.Collection<? extends Player> online) {
        if (args.length == 1) {
            var prefix = args[0].toLowerCase(Locale.ROOT);
            var choices = sender.hasPermission("expertbridge.admin.status")
                    ? List.of("status", "download", "animation", "resources", "physics", "multimedia")
                    : List.of("status", "download");
            var result = new java.util.ArrayList<>(choices.stream().filter(v -> v.startsWith(prefix)).toList());
            if (sender instanceof Player && "voice-share".startsWith(prefix)) result.add("voice-share");
            if (sender instanceof Player && "recover-items".startsWith(prefix)) result.add("recover-items");
            if (sender.hasPermission(PaperBridgeUpdates.PERMISSION) && "update".startsWith(prefix)) result.add("update");
            return result;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("voice-share") && sender instanceof Player)
            return List.of("allow", "off").stream().filter(v -> v.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 2 && args[0].equalsIgnoreCase("update") && sender.hasPermission(PaperBridgeUpdates.PERMISSION))
            return List.of("check", "install").stream().filter(v -> v.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 2 && args[0].equalsIgnoreCase("download") && "all".startsWith(args[1].toLowerCase(Locale.ROOT)))
            return List.of("all");
        if (args.length == 2 && (args[0].equalsIgnoreCase("resources") || args[0].equalsIgnoreCase("status"))
                && sender.hasPermission("expertbridge.admin.status")) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return online.stream().filter(p -> visibleTarget(sender, p)).map(Player::getName)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .sorted(String.CASE_INSENSITIVE_ORDER).limit(64).toList();
        }
        return List.of();
    }
}
