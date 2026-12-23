package dev.expertbridge.paper;

import dev.expertbridge.api.BridgeClients;
import dev.expertbridge.api.ClientState;
import dev.expertbridge.core.ModVersion;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Holds gameplay until the install check can read the connection's Bridge handshake. */
final class PaperClientRequirement implements Listener {
    static final String MINIMUM_VERSION = "5.0.0";
    private static final Duration LEAVE_AFTER = Duration.ofSeconds(30);
    private static final long KICK_RETRY_NANOS = Duration.ofSeconds(1).toNanos();

    private final BridgeClients clients;
    private final Consumer<Player> admitted;
    private final Logger logger;
    private final String downloadUrl;
    private final long handshakeNanos;
    private final Map<UUID, Pending> waiting = new ConcurrentHashMap<>();

    PaperClientRequirement(BridgePlugin plugin, BridgeClients clients, Consumer<Player> admitted) {
        this.clients = clients;
        this.admitted = admitted;
        logger = plugin.getLogger();
        var config = plugin.getConfig();
        downloadUrl = PaperClientMessages.resolveRequiredDownload(
                config.getString("client.download-repository", GitHubBridgeReleases.REPOSITORY).trim(),
                plugin.getDescription().getVersion(), config.getString("client.required-download-url")).toString();
        handshakeNanos = Duration.ofMillis(Math.max(0, config.getLong("protocol.handshake-timeout-ms", 5000))).toNanos();
    }

    void join(Player player) {
        waiting.put(player.getUniqueId(), new Pending(player, System.nanoTime() + handshakeNanos));
    }

    void quit(Player player) {
        Pending pending = waiting.get(player.getUniqueId());
        if (pending != null && pending.player == player) waiting.remove(player.getUniqueId(), pending);
    }

    boolean pending(Player player) {
        Pending pending = waiting.get(player.getUniqueId());
        return pending != null && pending.player == player;
    }

    static boolean meetsMinimum(String version) {
        try {
            return ModVersion.compare(version, MINIMUM_VERSION) >= 0;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    void tick() {
        long now = System.nanoTime();
        waiting.forEach((id, pending) -> {
            Player player = pending.player;
            if (!player.isOnline()) {
                waiting.remove(id, pending);
                return;
            }
            ClientState state = clients.state(id);
            if (state == ClientState.CONSENT_PENDING || state == ClientState.ACTIVE || state == ClientState.DENIED) {
                if (clients.clientVersion(id).filter(PaperClientRequirement::meetsMinimum).isPresent()) {
                    if (waiting.remove(id, pending)) {
                        if (pending.dialogShown) player.closeDialog();
                        admitted.accept(player);
                    }
                    return;
                }
            }
            if (now - pending.deadline < 0) return;
            if (pending.notified) {
                pending.deadline = now + KICK_RETRY_NANOS;
                kick(player);
            } else {
                pending.notified = true;
                pending.deadline = System.nanoTime() + LEAVE_AFTER.toNanos();
                try {
                    showDialog(pending);
                    pending.dialogShown = true;
                } catch (RuntimeException error) {
                    logger.log(Level.WARNING, "Could not open the required client dialog for " + player.getName(), error);
                    player.sendMessage(kickMessage(player) + " " + downloadUrl);
                }
            }
        });
    }

    void close() {
        for (Pending pending : waiting.values()) {
            if (pending.dialogShown && pending.player.isOnline()) pending.player.closeDialog();
        }
        waiting.clear();
    }

    private void showDialog(Pending pending) {
        Player player = pending.player;
        boolean ru = PaperClientMessages.ru(player);
        var download = ActionButton.builder(Component.text(ru ? "Скачать ExpertBridge" : "Download ExpertBridge"))
                .action(DialogAction.staticAction(ClickEvent.openUrl(downloadUrl))).build();
        var exit = ActionButton.builder(Component.text(ru ? "Выйти с сервера" : "Leave server"))
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience == player && waiting.get(player.getUniqueId()) == pending) kick(player);
                }, ClickCallback.Options.builder().lifetime(LEAVE_AFTER).build())).build();
        var base = DialogBase.builder(Component.text(ru
                        ? "Для игры нужен ExpertBridge " + MINIMUM_VERSION + " или новее"
                        : "ExpertBridge " + MINIMUM_VERSION + " or newer is required"))
                .canCloseWithEscape(false)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .build();
        player.showDialog(Dialog.create(factory -> factory.empty()
                .base(base)
                .type(DialogType.multiAction(List.of(download, exit), null, 2))));
    }

    private static void kick(Player player) {
        player.kickPlayer(kickMessage(player));
    }

    private static String kickMessage(Player player) {
        return PaperClientMessages.ru(player)
                ? "Для игры нужен ExpertBridge " + MINIMUM_VERSION + " или новее."
                : "ExpertBridge " + MINIMUM_VERSION + " or newer is required to play.";
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        if (pending(event.getPlayer()) && event.hasChangedPosition()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void interact(PlayerInteractEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void interactEntity(PlayerInteractEntityEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void breakBlock(BlockBreakEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void placeBlock(BlockPlaceEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player target && pending(target)
                || event instanceof EntityDamageByEntityEvent attack
                && attack.getDamager() instanceof Player attacker && pending(attacker)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && pending(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void drop(PlayerDropItemEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void swapHands(PlayerSwapHandItemsEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void inventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && pending(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void inventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player && pending(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void inventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && pending(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void chat(AsyncChatEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void legacyChat(AsyncPlayerChatEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void command(PlayerCommandPreprocessEvent event) {
        if (pending(event.getPlayer())) event.setCancelled(true);
    }

    private static final class Pending {
        final Player player;
        long deadline;
        boolean notified;
        boolean dialogShown;

        Pending(Player player, long deadline) {
            this.player = player;
            this.deadline = deadline;
        }
    }
}
