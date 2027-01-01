package com.pinnaclesmp.pinnacleafk;

import com.pinnaclesmp.pinnacleafk.AfkSessionState.Cause;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Transformation;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class PinnacleAfkPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final int DISPLAY_CHECK_INTERVAL_SECONDS = 1;
    private static final String LEGACY_SHARED_AFK_TEAM_NAME = "pinnacleafk";
    private static final Pattern LEGACY_PER_PLAYER_AFK_TEAM_NAME = Pattern.compile("^pafk_[0-9a-f]{11}$");

    private AfkTransitionController<AfkState> transitions;
    private Map<UUID, AfkState> afkPlayers;
    private final AfkConnections<Player> connections = new AfkConnections<>();
    private final Map<UUID, Location> lastObservedLocations = new HashMap<>();
    private final Map<UUID, AfkCorrectionTeleport> afkCorrectionTeleports = new HashMap<>();
    private final LegacyComponentSerializer legacy = LegacyComponentSerializer.legacyAmpersand();
    private AfkSettings settings;
    private int afkReconcileTaskId = -1;
    private int automaticAfkTaskId = -1;

    @Override
    public void onEnable() {
        transitions = new AfkTransitionController<>(this::onCommittedChange);
        afkPlayers = transitions.states();
        if (!loadAndValidateConfig()) {
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        cleanupLegacyAfkTeams();
        for (Player player : Bukkit.getOnlinePlayers()) {
            connections.join(player.getUniqueId(), player, System.nanoTime());
        }

        Bukkit.getPluginManager().registerEvents(this, this);
        registerCommand("afk");
        registerCommand("pafk");
        restartAutomaticAfkTask();
    }

    @Override
    public void onDisable() {
        stopAfkReconcileTask();
        stopAutomaticAfkTask();

        transitions.drain();
        for (AfkState state : List.copyOf(afkPlayers.values())) {
            leaveAfk(state, Cause.PLUGIN_DISABLE, false);
        }
        connections.clear();
        lastObservedLocations.clear();
        afkCorrectionTeleports.clear();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("pafk")) {
            return handleAdminCommand(sender, args);
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(message("messages.only-player", null));
            return true;
        }

        boolean enteringAfk = !isAfk(player);
        if (enteringAfk && !settings.allowsAfkWorld(player.getWorld().getName())) {
            player.sendMessage(message("messages.world-not-allowed", player));
            return true;
        }

        if (isToggleOnCooldown(player)) {
            return true;
        }

        boolean changed = enteringAfk
                ? enterAfk(player, Cause.MANUAL)
                : leaveAfk(stateFor(player), Cause.MANUAL, true);
        connections.commitToggle(player.getUniqueId(), player, changed && isAfk(player) == enteringAfk,
                settings.toggleCooldownSeconds(), System.nanoTime());
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equalsIgnoreCase("pafk") || !sender.hasPermission("pinnacleafk.admin")) {
            return Collections.emptyList();
        }

        if (args.length == 1) {
            return PafkAction.completions(args[0]);
        }

        if (args.length == 2
                && (args[0].equalsIgnoreCase("status") || args[0].equalsIgnoreCase("remove"))) {
            String prefix = args[1].toLowerCase(java.util.Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase(java.util.Locale.ROOT).startsWith(prefix))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        }

        return Collections.emptyList();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Location to = event.getTo();
        if (to == null) {
            return;
        }

        AfkState state = stateFor(player);
        if (state == null) {
            if (!samePosition(event.getFrom(), to)
                    || AfkMovement.viewChanged(
                            event.getFrom().getYaw(),
                            event.getFrom().getPitch(),
                            to.getYaw(),
                            to.getPitch()
                    )) {
                recordActivity(player);
            }
            return;
        }

        // Paper explicitly returns a player to getFrom() when a move event is cancelled.
        // Pin that origin to the saved AFK location so every movement packet, including
        // stop/start walking and view changes, is corrected to the exact AFK position.
        event.setFrom(state.lockLocation.clone());
        event.setCancelled(true);
        player.setVelocity(new org.bukkit.util.Vector(0.0D, 0.0D, 0.0D));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        AfkCorrectionTeleport expectedCorrection = afkCorrectionTeleports.get(playerId);
        if (expectedCorrection != null
                && expectedCorrection.matches(event.getCause(), event.getTo())) {
            // Keep the expected correction registered until Player#teleport returns.
            // A later HIGHEST listener can still change the destination after this handler,
            // while nested teleports to any other target must use the normal AFK blocker.
            return;
        }
        cancelAfkAction(event.getPlayer(), event);
    }

    // PlayerPortalEvent has its own handler list and must be handled separately.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerPortal(PlayerPortalEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onVehicleMove(VehicleMoveEvent event) {
        if (samePosition(event.getFrom(), event.getTo())) {
            return;
        }

        for (Entity passenger : event.getVehicle().getPassengers()) {
            handleMovingVehiclePassenger(passenger);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (isAfk(player)) {
            if (afkCorrectionTeleports.containsKey(playerId)) {
                // A redirected correction can change worlds before Player#teleport returns.
                // Defer cleanup until the correction's actual final location is revalidated,
                // including any replacement AFK state created during the world change.
                return;
            }

            // A world change that bypassed the cancellable teleport events cannot safely
            // retain a lock location from the previous world.
            leaveAfk(stateFor(player), Cause.WORLD_CHANGE, true);
        } else {
            recordActivity(player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        leaveAfk(stateFor(event.getEntity()), Cause.DEATH, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        // Failsafe for deaths or respawns initiated by other plugins outside the normal lifecycle.
        leaveAfk(stateFor(event.getPlayer()), Cause.RESPAWN, false);
        recordActivity(event.getPlayer());
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (!connections.current(id, player)) {
            connections.join(id, player, System.nanoTime());
            afkCorrectionTeleports.remove(id);
            leaveAfk(afkPlayers.get(id), Cause.SESSION_CLEANUP, false);
        }
        recordActivity(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!isAfk(event.getPlayer())) {
            recordActivity(event.getPlayer());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        // AsyncChatEvent can run away from the server thread, so only update the
        // thread-safe activity clock here. AFK state is evaluated by the main-thread scan.
        connections.activity(event.getPlayer().getUniqueId(), event.getPlayer(), System.nanoTime());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerInteract(PlayerInteractEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    // PlayerInteractAtEntityEvent has its own handler list and must be handled separately.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerInteractAtEntity(PlayerInteractAtEntityEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockDamage(BlockDamageEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockBreak(BlockBreakEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onBlockPlace(BlockPlaceEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onAfkPlayerDamageEntity(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Player player) {
            cancelAfkAction(player, event);
            return;
        }

        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            cancelAfkAction(player, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof Player player) {
            cancelAfkAction(player, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) {
            cancelAfkAction(player, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            cancelAfkAction(player, event);
        }
    }

    // InventoryCreativeEvent has its own handler list and must be handled separately.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryCreative(InventoryCreativeEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            cancelAfkAction(player, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            cancelAfkAction(player, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerItemConsume(PlayerItemConsumeEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerItemHeld(PlayerItemHeldEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEntityPickupItem(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && isAfk(player)) {
            // Pickup is passive and must not reset the inactivity timer for active players.
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerSwapHandItems(PlayerSwapHandItemsEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerToggleFlight(PlayerToggleFlightEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerToggleSneak(PlayerToggleSneakEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerToggleSprint(PlayerToggleSprintEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerFish(PlayerFishEvent event) {
        cancelAfkAction(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onEntityDamage(EntityDamageEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Player player)) {
            return;
        }

        AfkState state = stateFor(player);
        if (state == null) {
            return;
        }

        activateProtectionIfDue(player, state, System.nanoTime(), true);
        if (state.invincible) {
            event.setCancelled(true);
            event.setDamage(0.0D);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        // Retire the connection first so nested callbacks cannot re-enter or recreate activity.
        if (retireConnection(player)) {
            leaveAfk(stateFor(player), Cause.QUIT, false);
        }
    }

    private boolean retireConnection(Player player) {
        UUID playerId = player.getUniqueId();
        if (!connections.quit(playerId, player)) {
            return false;
        }
        lastObservedLocations.remove(playerId);
        afkCorrectionTeleports.remove(playerId);
        return true;
    }

    private void registerCommand(String commandName) {
        PluginCommand pluginCommand = getCommand(commandName);
        if (pluginCommand == null) {
            getLogger().severe("Command '" + commandName + "' is missing from plugin.yml.");
            return;
        }

        pluginCommand.setExecutor(this);
        pluginCommand.setTabCompleter(this);
    }

    private boolean handleAdminCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("pinnacleafk.admin")) {
            sender.sendMessage(message("messages.no-permission", null));
            return true;
        }

        if (args.length == 0) {
            sender.sendMessage(message("messages.admin-usage", null));
            return true;
        }

        PafkAction action = PafkAction.parse(args[0]).orElse(null);
        if (action == null) {
            sender.sendMessage(message("messages.admin-usage", null));
            return true;
        }

        return switch (action) {
            case RELOAD -> {
                if (args.length != 1) {
                    sender.sendMessage(message("messages.admin-usage", null));
                } else {
                    reloadPluginConfig(sender);
                }
                yield true;
            }
            case LIST -> {
                if (args.length != 1) {
                    sender.sendMessage(message("messages.admin-usage", null));
                } else {
                    sendAfkList(sender);
                }
                yield true;
            }
            case STATUS -> {
                if (args.length != 2) {
                    sender.sendMessage(message("messages.admin-usage", null));
                } else {
                    sendAfkStatus(sender, args[1]);
                }
                yield true;
            }
            case REMOVE -> {
                if (args.length != 2) {
                    sender.sendMessage(message("messages.admin-usage", null));
                } else {
                    removeAfkPlayer(sender, args[1]);
                }
                yield true;
            }
        };
    }

    private void sendAfkList(CommandSender sender) {
        List<String> afkNames = afkPlayers.keySet().stream()
                .map(Bukkit::getPlayer)
                .filter(Objects::nonNull)
                .map(Player::getName)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();

        if (afkNames.isEmpty()) {
            sender.sendMessage(message("messages.admin-list-empty", null));
            return;
        }

        sender.sendMessage(messageWithValues(
                "messages.admin-list",
                Map.of(
                        "count", String.valueOf(afkNames.size()),
                        "players", String.join(", ", afkNames)
                )
        ));
    }

    private void sendAfkStatus(CommandSender sender, String playerName) {
        Player target = Bukkit.getPlayerExact(playerName);
        if (target == null) {
            sender.sendMessage(messageWithValues(
                    "messages.player-not-found",
                    Map.of("player", playerName)
            ));
            return;
        }

        String path = isAfk(target)
                ? "messages.admin-status-afk"
                : "messages.admin-status-not-afk";
        sender.sendMessage(message(path, target));
    }

    private void removeAfkPlayer(CommandSender sender, String playerName) {
        Player target = Bukkit.getPlayerExact(playerName);
        if (target == null) {
            sender.sendMessage(messageWithValues(
                    "messages.player-not-found",
                    Map.of("player", playerName)
            ));
            return;
        }

        if (!isAfk(target)) {
            sender.sendMessage(message("messages.admin-status-not-afk", target));
            return;
        }

        leaveAfk(stateFor(target), Cause.STAFF_REMOVE, true);
        sender.sendMessage(message("messages.admin-removed", target));
    }

    private boolean enterAfk(Player player, Cause cause) {
        UUID id = player.getUniqueId();
        if (!connections.current(id, player) || afkPlayers.containsKey(id)
                || !settings.allowsAfkWorld(player.getWorld().getName())) {
            return false;
        }

        // Dismount can synchronously change the world, connection or AFK state.
        boolean detached = dismountForAfk(player);
        if (!connections.current(id, player) || afkPlayers.containsKey(id)
                || !settings.allowsAfkWorld(player.getWorld().getName())) {
            return false;
        }
        if (!detached) {
            recordActivity(player);
            player.sendMessage(message("messages.cannot-dismount", player));
            return false;
        }

        Component beforeEntry = player.playerListName();
        Location lock = player.getLocation().clone();
        long now = System.nanoTime();
        return transitions.enter(id, cause,
                session -> new AfkState(session, player, lock, now),
                state -> {
                    lastObservedLocations.put(id, lock.clone());
                    ensureAfkReconcileTask();
                    configureProtection(player, state, now, false);
                },
                state -> presentEntry(player, state, beforeEntry));
    }

    private void onCommittedChange(AfkTransitionController.Change change) {
        // Keep this internal until the public event types are available.
        getLogger().finest(() -> "AFK " + (change.entering() ? "entry " : "exit ")
                + change.session().sessionId() + " revision " + change.revision() + " " + change.cause());
    }

    private void presentEntry(Player player, AfkState state, Component beforeEntry) {
        UUID id = player.getUniqueId();
        player.clearActiveItem();
        if (!isCurrentAfkState(id, state)) {
            return;
        }
        player.closeInventory();
        if (!isCurrentAfkState(id, state)) {
            return;
        }

        // Entry listeners may have withdrawn a role component. Only the new read
        // is a restoration baseline, even if it looks like the pre-entry value.
        Component baseline = player.playerListName();
        if (!Objects.equals(beforeEntry, baseline)) {
            getLogger().fine("TAB changed during AFK entry for " + id);
        }
        state.displayReady = true;
        applyTabIndicator(player, state, baseline);
        if (!isCurrentAfkState(id, state)) {
            return;
        }
        refreshAfkDisplay(player, state);
        if (!isCurrentAfkState(id, state)) {
            return;
        }

        if (state.invincible) {
            player.sendMessage(message("messages.invincible-now", player));
        }
        player.sendMessage(message("messages.now-afk", player));
        broadcast(message("messages.broadcast-now-afk", player));
        if (!state.invincible && state.protectionDeadlineNanos != AfkTiming.NO_DEADLINE) {
            player.sendMessage(messageWithSeconds(
                    "messages.already-protected-delay",
                    player,
                    settings.invincibleAfterSeconds()
            ));
        }
    }

    private boolean leaveAfk(AfkState state, Cause cause, boolean announce) {
        if (state == null) {
            return false;
        }
        Player player = state.player;
        UUID id = state.session.playerId();
        return transitions.leave(state, cause, () -> {
            // Removal from the controller invalidates ownership before entity callbacks.
            if (cause != Cause.SESSION_CLEANUP && Bukkit.getPlayer(id) == player) {
                removeTabIndicator(player, state);
            }
            removeAfkDisplay(state);
            if (cause != Cause.PLUGIN_DISABLE && connections.current(id, player) && !afkPlayers.containsKey(id)) {
                recordActivity(player);
            }
            stopAfkReconcileTaskIfIdle();
        }, () -> {
            if (announce && connections.current(id, player)) {
                player.sendMessage(message("messages.no-longer-afk", player));
                broadcast(message("messages.broadcast-no-longer-afk", player));
            }
        });
    }

    private void broadcast(Component component) {
        if (!settings.broadcastsEnabled()) {
            return;
        }

        for (Player onlinePlayer : Bukkit.getOnlinePlayers()) {
            onlinePlayer.sendMessage(component);
        }
    }

    private boolean isToggleOnCooldown(Player player) {
        int cooldownSeconds = settings.toggleCooldownSeconds();
        if (cooldownSeconds == 0) {
            return false;
        }

        long now = System.nanoTime();
        Long lastToggle = connections.lastToggle(player.getUniqueId(), player);
        if (lastToggle != null) {
            int remainingSeconds = AfkTiming.remainingWholeSeconds(
                    now,
                    lastToggle,
                    cooldownSeconds
            );
            if (remainingSeconds > 0) {
                player.sendMessage(messageWithSeconds(
                        "messages.toggle-cooldown",
                        player,
                        remainingSeconds
                ));
                return true;
            }
        }

        return false;
    }

    private void ensureAfkReconcileTask() {
        if (afkReconcileTaskId != -1) {
            return;
        }

        afkReconcileTaskId = Bukkit.getScheduler()
                .runTaskTimer(this, this::reconcileAfkState, 1L, 1L)
                .getTaskId();
    }

    private void stopAfkReconcileTaskIfIdle() {
        if (afkPlayers.isEmpty()) {
            stopAfkReconcileTask();
        }
    }

    private void stopAfkReconcileTask() {
        if (afkReconcileTaskId == -1) {
            return;
        }

        Bukkit.getScheduler().cancelTask(afkReconcileTaskId);
        afkReconcileTaskId = -1;
    }

    private void reconcileAfkState() {
        long now = System.nanoTime();

        // Correction failure can remove AFK state immediately, so iterate a snapshot and
        // bind every action to the exact state instance captured by that snapshot entry.
        for (AfkState state : List.copyOf(afkPlayers.values())) {
            UUID playerId = state.session.playerId();
            if (!isCurrentAfkState(playerId, state)) {
                continue;
            }

            Player player = Bukkit.getPlayer(playerId);
            if (player != state.player) {
                retireConnection(state.player);
                leaveAfk(state, Cause.SESSION_CLEANUP, false);
                continue;
            }

            if (!enforceAfkLock(player, state)) {
                continue;
            }
            if (!isCurrentAfkState(playerId, state)) {
                continue;
            }

            activateProtectionIfDue(player, state, now, true);
            if (!isCurrentAfkState(playerId, state)) {
                continue;
            }

            reconcilePlayerListName(player, state);
            if (isCurrentAfkState(playerId, state)
                    && settings.nametagIndicatorEnabled()
                    && (state.nextDisplayCheckNanos == AfkTiming.NO_DEADLINE
                    || AfkTiming.isDue(now, state.nextDisplayCheckNanos))) {
                refreshAfkDisplay(player, state);
            }
        }
    }

    private boolean enforceAfkLock(Player player, AfkState state) {
        UUID playerId = player.getUniqueId();
        if (!isCurrentAfkState(playerId, state)) {
            return false;
        }

        if (player.isInsideVehicle()) {
            if (!dismountForAfk(player)) {
                failAfkDismount(player, state);
                return false;
            }
            if (!isCurrentAfkState(playerId, state)) {
                return false;
            }
        }

        Location current = player.getLocation();
        if (!samePosition(current, state.lockLocation)
                || AfkMovement.viewChanged(
                        current.getYaw(),
                        current.getPitch(),
                        state.lockLocation.getYaw(),
                        state.lockLocation.getPitch()
                )) {
            return correctAfkPosition(player, state);
        }

        player.setVelocity(new org.bukkit.util.Vector(0.0D, 0.0D, 0.0D));
        return true;
    }

    private boolean dismountForAfk(Player player) {
        AfkState expected = stateFor(player);
        boolean dismounted = AfkDismount.attempt(
                player::isInsideVehicle,
                () -> player.leaveVehicle(),
                () -> {
                    if (!connections.current(player.getUniqueId(), player) || stateFor(player) != expected) {
                        return;
                    }
                    Entity remainingVehicle = player.getVehicle();
                    if (remainingVehicle != null) {
                        remainingVehicle.removePassenger(player);
                    }
                }
        );
        if (!connections.current(player.getUniqueId(), player) || stateFor(player) != expected) {
            return false;
        }
        player.setVelocity(new org.bukkit.util.Vector(0.0D, 0.0D, 0.0D));
        return dismounted;
    }

    private void failAfkDismount(Player player, AfkState expectedState) {
        UUID playerId = player.getUniqueId();
        if (isCurrentAfkState(playerId, expectedState)) {
            leaveAfk(expectedState, Cause.DISMOUNT_FAILED, true);
        }
    }

    private boolean correctAfkPosition(Player player, AfkState state) {
        UUID playerId = player.getUniqueId();
        if (!isCurrentAfkState(playerId, state)) {
            return false;
        }

        Location correctionDestination = state.lockLocation.clone();
        AfkCorrectionTeleport expectedCorrection = AfkCorrectionTeleport.from(correctionDestination);

        AfkCorrectionAttempt.Result attempt = AfkCorrectionAttempt.run(
                afkCorrectionTeleports,
                playerId,
                expectedCorrection,
                () -> player.teleport(correctionDestination, PlayerTeleportEvent.TeleportCause.PLUGIN),
                () -> expectedCorrection.matchesDestination(player.getLocation())
        );

        if (attempt.failure() != null) {
            getLogger().warning(
                    "Could not correct AFK position for " + player.getName() + ": "
                            + attempt.failure().getMessage()
            );
        }

        if (!attempt.succeeded()) {
            failAfkCorrection(player, state, attempt);
            return false;
        }

        if (!AfkStateBinding.mayContinueAfterCorrection(
                afkPlayers,
                playerId,
                state,
                attempt
        )) {
            return false;
        }

        refreshAfkDisplay(player, state);
        if (!isCurrentAfkState(playerId, state)) {
            return false;
        }
        player.setVelocity(new org.bukkit.util.Vector(0.0D, 0.0D, 0.0D));
        return true;
    }

    private void failAfkCorrection(
            Player player,
            AfkState expectedState,
            AfkCorrectionAttempt.Result attempt
    ) {
        UUID playerId = player.getUniqueId();
        if (AfkStateBinding.shouldClearAfterFailedCorrection(
                afkPlayers,
                playerId,
                expectedState,
                attempt
        )) {
            // A failed correction invalidates the AFK session that requested it.
            leaveAfk(expectedState, Cause.CORRECTION_FAILED, true);
            return;
        }

        AfkState replacementState = stateFor(player);
        if (replacementState == null || replacementState == expectedState) {
            return;
        }

        boolean replacementMatchesFinalLocation = AfkCorrectionTeleport
                .from(replacementState.lockLocation)
                .matchesDestination(player.getLocation());
        if (AfkStateBinding.shouldClearReplacementAfterRedirectedCorrection(
                attempt,
                replacementMatchesFinalLocation
        ) && isCurrentAfkState(playerId, replacementState)) {
            // World-change cleanup can be deferred while an old correction is in flight.
            // Preserve a replacement AFK state created at the actual final destination,
            // but fail closed if its lock belongs to a different position or world.
            leaveAfk(replacementState, Cause.CORRECTION_FAILED, true);
        }
    }

    private boolean isCurrentAfkState(UUID playerId, AfkState expectedState) {
        return AfkStateBinding.isCurrent(afkPlayers, playerId, expectedState);
    }

    private void handleMovingVehiclePassenger(Entity passenger) {
        if (passenger instanceof Player player) {
            UUID playerId = player.getUniqueId();
            AfkState state = stateFor(player);
            if (state == null) {
                recordActivity(player);
            } else if (!dismountForAfk(player)) {
                failAfkDismount(player, state);
            } else if (isCurrentAfkState(playerId, state)) {
                correctAfkPosition(player, state);
            }
        }

        for (Entity nestedPassenger : passenger.getPassengers()) {
            handleMovingVehiclePassenger(nestedPassenger);
        }
    }

    private boolean isProtectionEligible(Player player) {
        return settings.allowsProtectionWorld(player.getWorld().getName())
                && (!settings.protectionRequiresPermission()
                || player.hasPermission("pinnacleafk.protection"));
    }

    private void configureProtection(
            Player player,
            AfkState state,
            long now,
            boolean notifyActivation
    ) {
        state.invincible = false;
        state.protectionDeadlineNanos = AfkTiming.NO_DEADLINE;

        if (!isProtectionEligible(player)) {
            return;
        }

        state.protectionDeadlineNanos = AfkTiming.deadlineFrom(
                state.enteredAtNanos,
                settings.invincibleAfterSeconds()
        );
        activateProtectionIfDue(player, state, now, notifyActivation);
    }

    private void activateProtectionIfDue(
            Player player,
            AfkState state,
            long now,
            boolean notify
    ) {
        if (!isProtectionEligible(player)) {
            state.invincible = false;
            state.protectionDeadlineNanos = AfkTiming.NO_DEADLINE;
            return;
        }

        if (state.invincible) {
            return;
        }

        if (state.protectionDeadlineNanos == AfkTiming.NO_DEADLINE) {
            state.protectionDeadlineNanos = AfkTiming.deadlineFrom(
                    state.enteredAtNanos,
                    settings.invincibleAfterSeconds()
            );
        }

        if (!AfkTiming.isDue(now, state.protectionDeadlineNanos)) {
            return;
        }

        state.invincible = true;
        state.protectionDeadlineNanos = AfkTiming.NO_DEADLINE;
        if (notify) {
            player.sendMessage(message("messages.invincible-now", player));
        }
    }

    private void restartAutomaticAfkTask() {
        stopAutomaticAfkTask();
        lastObservedLocations.clear();
        if (!settings.automaticAfkEnabled()) {
            return;
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            lastObservedLocations.put(player.getUniqueId(), player.getLocation().clone());
        }

        automaticAfkTaskId = Bukkit.getScheduler()
                .runTaskTimer(this, this::checkAutomaticAfkPlayers, 20L, 20L)
                .getTaskId();
    }

    private void stopAutomaticAfkTask() {
        if (automaticAfkTaskId == -1) {
            return;
        }

        Bukkit.getScheduler().cancelTask(automaticAfkTaskId);
        automaticAfkTaskId = -1;
    }

    private void checkAutomaticAfkPlayers() {
        if (!settings.automaticAfkEnabled()) {
            return;
        }

        long now = System.nanoTime();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isAfk(player)) {
                lastObservedLocations.put(player.getUniqueId(), player.getLocation().clone());
                continue;
            }

            recordObservedActivity(player);

            if (!settings.allowsAfkWorld(player.getWorld().getName())) {
                connections.activity(player.getUniqueId(), player, now);
                continue;
            }

            long lastActivity = connections.lastActivity(player.getUniqueId(), player, now);
            long deadline = AfkTiming.deadlineFrom(
                    lastActivity,
                    settings.automaticAfkAfterSeconds()
            );
            if (AfkTiming.isDue(now, deadline)) {
                enterAfk(player, Cause.AUTOMATIC);
            }
        }
    }

    private void recordObservedActivity(Player player) {
        Location current = player.getLocation().clone();
        Location previous = lastObservedLocations.put(player.getUniqueId(), current);
        if (previous == null) {
            return;
        }

        if (!samePosition(previous, current)
                || AfkMovement.viewChanged(
                        previous.getYaw(),
                        previous.getPitch(),
                        current.getYaw(),
                        current.getPitch()
                )) {
            connections.activity(player.getUniqueId(), player, System.nanoTime());
        }
    }

    private void recordActivity(Player player) {
        if (!connections.current(player.getUniqueId(), player)) {
            return;
        }
        connections.activity(player.getUniqueId(), player, System.nanoTime());
        lastObservedLocations.put(player.getUniqueId(), player.getLocation().clone());
    }

    private void captureOriginalPlayerListName(Player player, AfkState state) {
        Component currentPlayerListName = player.playerListName();
        state.originalPlayerListName = currentPlayerListName;
        state.restoreDefaultPlayerListName = usesDefaultPlayerListName(player, currentPlayerListName);
    }

    private boolean usesDefaultPlayerListName(Player player, Component playerListName) {
        return Objects.equals(playerListName, Component.text(player.getName()));
    }

    private void reconcilePlayerListName(Player player, AfkState state) {
        if (!settings.tabIndicatorEnabled()) {
            removeTabIndicator(player, state);
            captureOriginalPlayerListName(player, state);
            return;
        }

        Component current = player.playerListName();
        if (state.tabIndicatorApplied && ValueOwnership.stillOwns(current, state.appliedPlayerListName)) {
            return;
        }
        applyTabIndicator(player, state, current);
    }

    private void applyTabIndicator(Player player, AfkState state, Component baseline) {
        state.originalPlayerListName = baseline;
        state.restoreDefaultPlayerListName = usesDefaultPlayerListName(player, baseline);
        if (!settings.tabIndicatorEnabled()) {
            return;
        }
        state.appliedPlayerListName = formatPlayerListName(
                TabComponentFormatting.grayRecursively(
                        playerListNameOrUsername(player, state.originalPlayerListName)
                )
        );
        state.tabIndicatorApplied = true;
        player.playerListName(state.appliedPlayerListName);
    }

    private void refreshTabIndicator(Player player, AfkState state) {
        removeTabIndicator(player, state);
        captureOriginalPlayerListName(player, state);
        reconcilePlayerListName(player, state);
    }

    private void removeTabIndicator(Player player, AfkState state) {
        if (state.tabIndicatorApplied
                && ValueOwnership.stillOwns(
                        player.playerListName(),
                        state.appliedPlayerListName
                )) {
            // A null player-list name restores Minecraft's normal username rendering,
            // which allows the client's scoreboard team prefix/suffix/color to appear again.
            player.playerListName(
                    state.restoreDefaultPlayerListName ? null : state.originalPlayerListName
            );
        }

        state.appliedPlayerListName = null;
        state.tabIndicatorApplied = false;
    }

    private Component playerListNameOrUsername(Player player, Component playerListName) {
        return playerListName != null ? playerListName : Component.text(player.getName());
    }

    private Component formatPlayerListName(Component playerListName) {
        String raw = configString("display.tab-format");
        String placeholder = "%player%";
        Component result = Component.empty();
        int cursor = 0;
        int placeholderIndex;

        while ((placeholderIndex = raw.indexOf(placeholder, cursor)) >= 0) {
            result = result
                    .append(legacy.deserialize(raw.substring(cursor, placeholderIndex)))
                    .append(playerListName);
            cursor = placeholderIndex + placeholder.length();
        }

        return result.append(legacy.deserialize(raw.substring(cursor)));
    }

    private TextDisplay createAfkDisplay(Player player) {
        Location displayLocation = player.getLocation().clone();
        Component marker = afkMarker(player);

        return player.getWorld().spawn(displayLocation, TextDisplay.class, spawnedDisplay -> {
            spawnedDisplay.text(marker);

            positionAfkDisplay(spawnedDisplay);

            spawnedDisplay.setBillboard(Display.Billboard.CENTER);
            spawnedDisplay.setAlignment(TextDisplay.TextAlignment.CENTER);
            spawnedDisplay.setDefaultBackground(false);
            spawnedDisplay.setSeeThrough(true);
            spawnedDisplay.setShadowed(true);
            spawnedDisplay.setGravity(false);
            spawnedDisplay.setInvulnerable(true);
            spawnedDisplay.setPersistent(false);
            spawnedDisplay.setSilent(true);
        });
    }

    private void positionAfkDisplay(TextDisplay display) {
        Transformation transformation = display.getTransformation();
        if (AfkMarkerPosition.apply(transformation)) {
            display.setTransformation(transformation);
        }
    }

    private Component afkMarker(Player player) {
        return format("display.nametag-prefix", player)
                .append(format("display.nametag-suffix", player));
    }

    private void refreshAfkDisplay(Player player, AfkState state) {
        UUID playerId = player.getUniqueId();
        if (!isCurrentAfkState(playerId, state)) {
            return;
        }
        if (!state.displayReady) {
            return;
        }
        if (!settings.nametagIndicatorEnabled()) {
            removeAfkDisplay(state);
            return;
        }

        long now = System.nanoTime();
        if (state.displayRecoveryInProgress
                || (state.nextDisplayRetryNanos != AfkTiming.NO_DEADLINE
                && !AfkTiming.isDue(now, state.nextDisplayRetryNanos))) {
            return;
        }

        // Healthy displays are checked once per second even without movement.
        // Failed attachments are also throttled, including repeated corrections.
        state.nextDisplayCheckNanos = AfkTiming.deadlineFrom(now, DISPLAY_CHECK_INTERVAL_SECONDS);
        state.displayRecoveryInProgress = true;
        try {
            Entity existing = state.afkDisplayEntityId == null
                    ? null
                    : Bukkit.getEntity(state.afkDisplayEntityId);
            Entity recovered = AfkDisplayRecovery.recover(existing, new AfkDisplayRecovery.Operations<Entity>() {
                @Override
                public boolean isCurrent() {
                    return isCurrentAfkState(playerId, state)
                            && settings.nametagIndicatorEnabled();
                }

                @Override
                public boolean isUsable(Entity marker) {
                    return marker instanceof TextDisplay textDisplay
                            && textDisplay.isValid()
                            && textDisplay.getWorld().equals(player.getWorld());
                }

                @Override
                public boolean isAttached(Entity marker) {
                    return player.getPassengers().contains(marker);
                }

                @Override
                public boolean attach(Entity marker) {
                    return player.addPassenger(marker);
                }

                @Override
                public Entity spawn() {
                    return createAfkDisplay(player);
                }

                @Override
                public void refresh(Entity marker) {
                    TextDisplay textDisplay = (TextDisplay) marker;
                    Component text = afkMarker(player);
                    if (!Objects.equals(textDisplay.text(), text)) {
                        textDisplay.text(text);
                    }
                    positionAfkDisplay(textDisplay);
                }

                @Override
                public void remove(Entity marker) {
                    marker.remove();
                }
            });

            // Spawn/mount events can synchronously deactivate or replace AFK state.
            // Do not commit an entity ID into a stale session.
            if (!isCurrentAfkState(playerId, state) || !settings.nametagIndicatorEnabled()) {
                if (recovered != null) {
                    recovered.remove();
                }
                return;
            }
            state.afkDisplayEntityId = recovered == null ? null : recovered.getUniqueId();
            state.nextDisplayRetryNanos = recovered == null
                    ? AfkTiming.deadlineFrom(System.nanoTime(), DISPLAY_CHECK_INTERVAL_SECONDS)
                    : AfkTiming.NO_DEADLINE;
            if (recovered != null) {
                state.displayRecoveryWarningLogged = false;
            } else {
                state.nextDisplayCheckNanos = state.nextDisplayRetryNanos;
            }
        } catch (RuntimeException exception) {
            // Recovery cleans up a failed candidate before propagating an error.
            // Avoid throwing out of the reconciliation task or logging every retry.
            state.nextDisplayRetryNanos = AfkTiming.deadlineFrom(
                    System.nanoTime(), DISPLAY_CHECK_INTERVAL_SECONDS);
            state.nextDisplayCheckNanos = state.nextDisplayRetryNanos;
            if (!state.displayRecoveryWarningLogged) {
                getLogger().warning("Could not recover AFK display for " + player.getName()
                        + ": " + exception.getMessage());
                state.displayRecoveryWarningLogged = true;
            }
        } finally {
            state.displayRecoveryInProgress = false;
        }
    }

    private void removeAfkDisplay(AfkState state) {
        UUID displayId = state.afkDisplayEntityId;
        state.afkDisplayEntityId = null;
        state.nextDisplayCheckNanos = AfkTiming.NO_DEADLINE;
        state.nextDisplayRetryNanos = AfkTiming.NO_DEADLINE;
        state.displayRecoveryWarningLogged = false;
        if (displayId != null) {
            Entity display = Bukkit.getEntity(displayId);
            if (display != null) {
                display.remove();
            }
        }
    }

    private boolean loadAndValidateConfig() {
        saveDefaultConfig();
        File configFile = new File(getDataFolder(), "config.yml");

        try {
            ConfigSyntaxValidator.validate(configFile);
        } catch (IOException | InvalidConfigurationException exception) {
            getLogger().severe(
                    "Could not load config.yml during startup; the existing file was left unchanged. "
                            + "Fix the YAML and restart the server: " + exception.getMessage()
            );
            return false;
        }

        settings = readAndPersistConfig();
        return true;
    }

    private AfkSettings readAndPersistConfig() {
        getConfig().options().copyDefaults(true);
        AfkSettings loadedSettings = AfkSettings.load(getConfig(), getLogger());

        // Persist newly introduced defaults and any corrected invalid values.
        saveConfig();
        return loadedSettings;
    }

    private void reloadPluginConfig(CommandSender sender) {
        File configFile = new File(getDataFolder(), "config.yml");

        try {
            ConfigSyntaxValidator.validate(configFile);
        } catch (IOException | InvalidConfigurationException exception) {
            getLogger().warning("Could not reload config.yml: " + exception.getMessage());
            sender.sendMessage(message("messages.reload-failed", null));
            return;
        }

        AfkSettings previousSettings = settings;
        reloadConfig();
        settings = readAndPersistConfig();
        applyReloadedSettings(previousSettings);
        sender.sendMessage(message("messages.reload-success", null));
    }

    private void applyReloadedSettings(AfkSettings previousSettings) {
        restartAutomaticAfkTask();
        boolean protectionChanged = !settings.protectionPolicyEquals(previousSettings);

        for (UUID playerId : List.copyOf(afkPlayers.keySet())) {
            Player player = Bukkit.getPlayer(playerId);
            AfkState state = afkPlayers.get(playerId);
            if (state == null || player != state.player) {
                continue;
            }

            if (!settings.allowsAfkWorld(player.getWorld().getName())) {
                leaveAfk(state, Cause.CONFIG_RELOAD, false);
                if (connections.current(playerId, player) && !isAfk(player)) {
                    player.sendMessage(message("messages.afk-cleared-world", player));
                }
                continue;
            }

            if (protectionChanged) {
                configureProtection(player, state, System.nanoTime(), false);
            }

            if (state.displayReady) {
                refreshTabIndicator(player, state);
                refreshAfkDisplay(player, state);
            }
        }
    }

    private void cleanupLegacyAfkTeams() {
        Scoreboard scoreboard = Bukkit.getScoreboardManager().getMainScoreboard();

        Team legacySharedTeam = scoreboard.getTeam(LEGACY_SHARED_AFK_TEAM_NAME);
        if (legacySharedTeam != null) {
            Set<String> legacyEntries = new HashSet<>(legacySharedTeam.getEntries());
            legacySharedTeam.unregister();

            for (Player player : Bukkit.getOnlinePlayers()) {
                if (legacyEntries.contains(player.getName())) {
                    player.playerListName(null);
                }
            }

            getLogger().info("Removed legacy shared AFK scoreboard team from older PinnacleAFK versions.");
        }

        int removedPerPlayerTeams = 0;
        for (Team team : new HashSet<>(scoreboard.getTeams())) {
            if (!LEGACY_PER_PLAYER_AFK_TEAM_NAME.matcher(team.getName()).matches()) {
                continue;
            }

            team.unregister();
            removedPerPlayerTeams++;
        }

        if (removedPerPlayerTeams > 0) {
            getLogger().info(
                    "Removed " + removedPerPlayerTeams
                            + " legacy per-player AFK scoreboard team(s) left by older PinnacleAFK versions."
            );
        }
    }

    private AfkState stateFor(Player player) {
        AfkState state = afkPlayers.get(player.getUniqueId());
        return state != null && state.player == player ? state : null;
    }

    private boolean isAfk(Player player) {
        return stateFor(player) != null;
    }

    private void cancelAfkAction(Player player, Cancellable event) {
        if (isAfk(player)) {
            event.setCancelled(true);
        } else {
            recordActivity(player);
        }
    }

    private Component message(String path, Player player) {
        return messageWithValues(
                path,
                player == null ? Map.of() : Map.of("player", player.getName())
        );
    }

    private Component messageWithSeconds(String path, Player player, int seconds) {
        Map<String, String> values = new HashMap<>();
        values.put("seconds", String.valueOf(seconds));
        if (player != null) {
            values.put("player", player.getName());
        }
        return messageWithValues(path, values);
    }

    private Component format(String path, Player player) {
        return message(path, player);
    }

    private Component messageWithValues(String path, Map<String, String> values) {
        String raw = configString(path);
        for (Map.Entry<String, String> value : values.entrySet()) {
            raw = raw.replace("%" + value.getKey() + "%", value.getValue());
        }
        return legacy.deserialize(raw);
    }

    private String configString(String path) {
        String configured = getConfig().getString(path);
        if (configured != null) {
            return configured;
        }

        if (getConfig().getDefaults() != null) {
            String bundledDefault = getConfig().getDefaults().getString(path);
            if (bundledDefault != null) {
                return bundledDefault;
            }
        }

        getLogger().warning("Missing string configuration value: " + path);
        return "";
    }

    private boolean samePosition(Location first, Location second) {
        World firstWorld = first.getWorld();
        World secondWorld = second.getWorld();

        if (firstWorld == null || secondWorld == null || !firstWorld.equals(secondWorld)) {
            return false;
        }

        return Math.abs(first.getX() - second.getX()) < 0.0001D
                && Math.abs(first.getY() - second.getY()) < 0.0001D
                && Math.abs(first.getZ() - second.getZ()) < 0.0001D;
    }

    private static final class AfkState implements AfkTransitionController.Bound {
        private final AfkSessionState session;
        private final Player player;
        private final Location lockLocation;
        private final long enteredAtNanos;
        private Component originalPlayerListName;
        private Component appliedPlayerListName;
        private UUID afkDisplayEntityId;
        private long nextDisplayCheckNanos = AfkTiming.NO_DEADLINE;
        private long nextDisplayRetryNanos = AfkTiming.NO_DEADLINE;
        private boolean displayReady;
        private boolean displayRecoveryInProgress = false;
        private boolean displayRecoveryWarningLogged = false;
        private long protectionDeadlineNanos = AfkTiming.NO_DEADLINE;
        private boolean restoreDefaultPlayerListName = false;
        private boolean tabIndicatorApplied = false;
        private boolean invincible = false;

        @Override
        public AfkSessionState session() {
            return session;
        }

        private AfkState(
                AfkSessionState session,
                Player player,
                Location lockLocation,
                long enteredAtNanos
        ) {
            this.session = session;
            this.player = player;
            this.lockLocation = lockLocation;
            this.enteredAtNanos = enteredAtNanos;
        }
    }
}
