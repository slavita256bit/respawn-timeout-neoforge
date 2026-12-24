package dev.creatormind.respawntimeout;

import com.mojang.logging.LogUtils;
import dev.creatormind.respawntimeout.commands.RespawnTimeoutCommand;
import dev.creatormind.respawntimeout.config.ModConfig;
import dev.creatormind.respawntimeout.state.PlayerData;
import dev.creatormind.respawntimeout.state.ServerData;
import dev.creatormind.respawntimeout.utils.TimeFormatter;
import dev.creatormind.respawntimeout.utils.TimeoutCalculator;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig.Type;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Mod(RespawnTimeoutMod.MOD_ID)
public class RespawnTimeoutMod {

    public static final String MOD_ID = "respawntimeout";
    public static final Logger LOGGER = LogUtils.getLogger();

    // Players currently frozen in spectator at their death location.
    // This set is only a cache: persisted PlayerData is the source of truth and
    // the tick handler re-derives frozen state from it every tick (self-healing),
    // so a missed event, relog or restart cannot leave a player stuck or unfrozen.
    private static final Set<UUID> timedOutPlayers = ConcurrentHashMap.newKeySet();

    // Max distance (squared) a frozen player may drift before being snapped back
    private static final double FREEZE_TOLERANCE_SQ = 0.0625D; // 0.25 blocks

    public RespawnTimeoutMod(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(Type.SERVER, ModConfig.SPEC);
        modEventBus.addListener(this::commonSetup);
        NeoForge.EVENT_BUS.register(this);
        LOGGER.info("[Respawn Timeout] Initializing...");
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        LOGGER.info("[Respawn Timeout] Setup complete");
    }

    /**
     * Player-facing message with an English fallback, so clients WITHOUT this mod
     * installed see readable text instead of raw translation keys.
     * Clients that have the mod get the localized (en/ru) version.
     */
    public static MutableComponent msg(String key, String fallback, Object... args) {
        return Component.translatableWithFallback("respawntimeout." + key, fallback, args);
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        RespawnTimeoutCommand.register(event.getDispatcher());
    }

    @SubscribeEvent
    public void onPlayerDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!ModConfig.CONFIG.enabled.get()) {
            return;
        }

        ServerData serverData = ServerData.get(player.getServer());
        PlayerData playerData = ServerData.getPlayerData(player);

        playerData.deathCount++;
        long timeoutSeconds = TimeoutCalculator.getTimeoutForDeath(playerData.deathCount);

        if (timeoutSeconds > 0) {
            playerData.deathTimestamp = System.currentTimeMillis();
            playerData.respawnTimeoutSeconds = timeoutSeconds;

            // Capture death location (one block higher) for the frozen spectator
            playerData.deathX = player.getX();
            playerData.deathY = player.getY() + 1D;
            playerData.deathZ = player.getZ();
            playerData.deathDimension = player.level().dimension().location().toString();
            playerData.deathYaw = player.getYRot();
            playerData.deathPitch = player.getXRot();
            playerData.previousGameMode = player.gameMode.getGameModeForPlayer().getName();

            player.sendSystemMessage(msg("info.death.timeout",
                    "You died! (Death #%s) Respawn timeout: %s",
                    playerData.deathCount, TimeFormatter.format(timeoutSeconds))
                    .withStyle(ChatFormatting.RED));

            LOGGER.info("[Respawn Timeout] Player {} died (#{}) - timeout: {}s",
                    player.getName().getString(), playerData.deathCount, timeoutSeconds);
        } else {
            player.sendSystemMessage(msg("info.death.free",
                    "You died! (Death #%s) - No timeout (first %s deaths are free)",
                    playerData.deathCount, ModConfig.CONFIG.freeDeaths.get())
                    .withStyle(ChatFormatting.YELLOW));
        }

        serverData.setDirty();
        saveNow(player.getServer());
    }

    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!ModConfig.CONFIG.enabled.get()) {
            return;
        }

        ServerData serverData = ServerData.get(player.getServer());
        PlayerData playerData = ServerData.getPlayerData(player);

        if (playerData.isTimedOut()) {
            freezeAtDeathLocation(player, playerData);

            long remaining = playerData.getRemainingSeconds();
            player.sendSystemMessage(msg("info.respawn.blocked",
                    "You are frozen at your death location! Time remaining: %s",
                    TimeFormatter.format(remaining))
                    .withStyle(ChatFormatting.RED));
        } else if (playerData.deathTimestamp > 0) {
            // Timeout already expired while on the death screen
            clearTimeoutData(playerData);
            serverData.setDirty();
            saveNow(player.getServer());
            player.refreshTabListName();
            player.sendSystemMessage(msg("info.respawn.allowed",
                    "Timeout expired. You can now respawn!")
                    .withStyle(ChatFormatting.GREEN));
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!ModConfig.CONFIG.enabled.get()) {
            return;
        }

        ServerData serverData = ServerData.get(player.getServer());
        PlayerData playerData = ServerData.getPlayerData(player);

        checkDailyReduction(serverData, playerData, player);

        if (playerData.isTimedOut()) {
            freezeAtDeathLocation(player, playerData);

            long remaining = playerData.getRemainingSeconds();
            player.sendSystemMessage(msg("info.login.timeout",
                    "You are timed out and frozen at your death location! Time remaining: %s",
                    TimeFormatter.format(remaining))
                    .withStyle(ChatFormatting.RED));

            LOGGER.info("[Respawn Timeout] Player {} reconnected with active timeout: {}s remaining",
                    player.getName().getString(), remaining);
        } else if (playerData.deathTimestamp > 0) {
            // Timeout expired while offline (possibly during a restart/crash).
            // A player who left while frozen is still in spectator (persisted in
            // their NBT); release them exactly like the online expiry flow:
            // restore the previous game mode and move to the spawn point.
            boolean wasFrozen = player.gameMode.getGameModeForPlayer() == GameType.SPECTATOR;
            clearTimeoutData(playerData);
            serverData.setDirty();
            saveNow(player.getServer());

            if (wasFrozen) {
                player.setGameMode(GameType.byName(playerData.previousGameMode, player.getServer().getDefaultGameType()));
                teleportToSpawn(player);
            }
            player.refreshTabListName();

            player.sendSystemMessage(msg("info.timeout.expired",
                    "Timeout expired! You can now play again.")
                    .withStyle(ChatFormatting.GREEN));
        }

        if (playerData.deathCount > 0) {
            player.sendSystemMessage(msg("info.login.deaths",
                    "Your death count: %s", playerData.deathCount)
                    .withStyle(ChatFormatting.GRAY));
        }

        // Deterministic tab-list state after every (re)connect: recompute all online
        // timed-out players' names from persisted data instead of relying on the
        // per-entity name cache the joining client would otherwise receive.
        refreshAllTimedOutTabNames(player.getServer());
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        timedOutPlayers.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onTabListNameFormat(PlayerEvent.TabListNameFormat event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }

        PlayerData playerData = ServerData.get(server).players.get(player.getUUID());
        if (playerData == null || !playerData.isTimedOut()) {
            // Leave the name unset (null) so the client renders the default name
            return;
        }

        String remaining = TimeFormatter.format(playerData.getRemainingSeconds());
        event.setDisplayName(Component.literal(player.getScoreboardName())
                .append(Component.literal(" [" + remaining + "]").withStyle(ChatFormatting.RED)));
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!ModConfig.CONFIG.enabled.get()) {
            return;
        }

        ServerData serverData = ServerData.get(server);
        boolean changed = false;

        // Every tick: derive frozen state from persisted data (self-healing).
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerData playerData = serverData.players.get(player.getUUID());
            if (playerData == null) {
                continue;
            }

            if (playerData.isTimedOut()) {
                if (player.isDeadOrDying()) {
                    // Still on the death screen; onPlayerRespawn freezes them after respawn
                    continue;
                }
                if (timedOutPlayers.add(player.getUUID())) {
                    // Newly detected timed-out player (e.g. just logged in): freeze now
                    player.setGameMode(GameType.SPECTATOR);
                    teleportToDeathLocation(player, playerData);
                    player.refreshTabListName();
                    changed = true;
                } else {
                    // Already frozen: pin to the death location if they drifted
                    pinToDeathLocation(player, playerData);
                }
            } else if (playerData.deathTimestamp > 0) {
                // Timeout expired
                boolean wasFrozen = timedOutPlayers.remove(player.getUUID());
                boolean inSpectator = player.gameMode.getGameModeForPlayer() == GameType.SPECTATOR;
                clearTimeoutData(playerData);
                changed = true;

                if (wasFrozen || inSpectator) {
                    // Restore the game mode the player had before death
                    player.setGameMode(GameType.byName(playerData.previousGameMode, server.getDefaultGameType()));
                    player.refreshTabListName();
                    player.sendSystemMessage(msg("info.timeout.expired",
                            "Timeout expired! You can now play again.")
                            .withStyle(ChatFormatting.GREEN));
                }
                if (wasFrozen || inSpectator) {
                    // Released from the frozen state: same destination as the normal
                    // online expiry flow (spawn point), even if tracking was lost.
                    teleportToSpawn(player);
                }
            }
        }

        // Once per second: live tab-list countdown for frozen players.
        // refreshTabListName re-fires TabListNameFormat and broadcasts only on change.
        if (server.getTickCount() % 20 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!timedOutPlayers.contains(player.getUUID())) {
                    continue;
                }
                PlayerData playerData = serverData.players.get(player.getUUID());
                if (playerData != null && playerData.isTimedOut()) {
                    player.refreshTabListName();
                }
            }
        }

        // Daily reduction check (once per hour)
        if (ModConfig.CONFIG.dailyReductionEnabled.get() && server.getTickCount() % 72000 == 0) {
            long now = System.currentTimeMillis();
            long lastCheck = serverData.lastDailyReductionCheck;

            LocalDate lastDate = lastCheck > 0
                    ? Instant.ofEpochMilli(lastCheck).atZone(ZoneId.systemDefault()).toLocalDate()
                    : null;
            LocalDate currentDate = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate();

            if (lastDate == null || !lastDate.equals(currentDate)) {
                serverData.lastDailyReductionCheck = now;
                int reduction = ModConfig.CONFIG.dailyReductionAmount.get();

                if (reduction > 0) {
                    for (Map.Entry<UUID, PlayerData> entry : serverData.players.entrySet()) {
                        PlayerData data = entry.getValue();
                        if (data.deathCount > 0) {
                            data.deathCount = Math.max(0, data.deathCount - reduction);
                            changed = true;

                            ServerPlayer onlinePlayer = server.getPlayerList().getPlayer(entry.getKey());
                            if (onlinePlayer != null) {
                                onlinePlayer.sendSystemMessage(msg("info.daily.reduced",
                                        "Daily reduction applied! -%s death(s). Current count: %s",
                                        reduction, data.deathCount)
                                        .withStyle(ChatFormatting.GREEN));
                            }
                        }
                    }
                    LOGGER.info("[Respawn Timeout] Applied daily death count reduction of {}", reduction);
                }
            }
        }

        if (changed) {
            serverData.setDirty();
            saveNow(server);
        }
    }

    private void checkDailyReduction(ServerData serverData, PlayerData playerData, ServerPlayer player) {
        if (!ModConfig.CONFIG.dailyReductionEnabled.get()) {
            return;
        }

        long now = System.currentTimeMillis();
        long lastReduction = playerData.lastDailyReduction;

        if (lastReduction == 0L) {
            playerData.lastDailyReduction = now;
            serverData.setDirty();
            return;
        }

        LocalDate lastDate = Instant.ofEpochMilli(lastReduction).atZone(ZoneId.systemDefault()).toLocalDate();
        LocalDate currentDate = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate();

        if (!lastDate.equals(currentDate)) {
            int reduction = ModConfig.CONFIG.dailyReductionAmount.get();
            if (reduction > 0 && playerData.deathCount > 0) {
                playerData.deathCount = Math.max(0, playerData.deathCount - reduction);
                player.sendSystemMessage(msg("info.daily.reduced",
                        "Daily reduction applied! -%s death(s). Current count: %s",
                        reduction, playerData.deathCount)
                        .withStyle(ChatFormatting.GREEN));
            }
            playerData.lastDailyReduction = now;
            serverData.setDirty();
        }
    }

    private static void freezeAtDeathLocation(ServerPlayer player, PlayerData playerData) {
        timedOutPlayers.add(player.getUUID());
        player.setGameMode(GameType.SPECTATOR);
        teleportToDeathLocation(player, playerData);
        player.refreshTabListName();
    }

    private static void teleportToDeathLocation(ServerPlayer player, PlayerData playerData) {
        ServerLevel deathWorld = resolveDimension(player.getServer(), playerData.deathDimension);
        if (deathWorld != null) {
            player.teleportTo(deathWorld, playerData.deathX, playerData.deathY, playerData.deathZ,
                    Set.of(), playerData.deathYaw, playerData.deathPitch);
        }
    }

    private static void pinToDeathLocation(ServerPlayer player, PlayerData playerData) {
        ServerLevel deathWorld = resolveDimension(player.getServer(), playerData.deathDimension);
        if (deathWorld == null) {
            return;
        }

        double dx = player.getX() - playerData.deathX;
        double dy = player.getY() - playerData.deathY;
        double dz = player.getZ() - playerData.deathZ;
        if (player.level() != deathWorld || dx * dx + dy * dy + dz * dz > FREEZE_TOLERANCE_SQ) {
            // Snap back, keeping the player's current view direction
            player.teleportTo(deathWorld, playerData.deathX, playerData.deathY, playerData.deathZ,
                    Set.of(), player.getYRot(), player.getXRot());
        }
    }

    private static void clearTimeoutData(PlayerData playerData) {
        playerData.deathTimestamp = 0L;
        playerData.respawnTimeoutSeconds = 0L;
    }

    /**
     * Re-compute and re-broadcast the tab-list name of every online timed-out player.
     * refreshTabListName re-fires TabListNameFormat (which reads persisted data) and
     * broadcasts only when the name changed, so this is cheap to call on every login.
     */
    private static void refreshAllTimedOutTabNames(MinecraftServer server) {
        if (server == null) {
            return;
        }
        ServerData serverData = ServerData.get(server);
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            PlayerData data = serverData.players.get(online.getUUID());
            if (data != null && data.isTimedOut()) {
                online.refreshTabListName();
            }
        }
    }

    private static ServerLevel resolveDimension(MinecraftServer server, String dimension) {
        if (server == null || dimension == null || dimension.isEmpty()) {
            return null;
        }
        try {
            ResourceLocation location = ResourceLocation.parse(dimension);
            return server.getLevel(ResourceKey.create(Registries.DIMENSION, location));
        } catch (Exception e) {
            return null;
        }
    }

    private static void teleportToSpawn(ServerPlayer player) {
        ServerLevel spawnWorld = player.server.getLevel(player.getRespawnDimension());
        BlockPos spawnPos = player.getRespawnPosition();

        if (spawnWorld == null || spawnPos == null) {
            spawnWorld = player.server.overworld();
            spawnPos = spawnWorld.getSharedSpawnPos();
        }

        player.teleportTo(spawnWorld, spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5,
                Set.of(), player.getYRot(), player.getXRot());
    }

    /**
     * Force-respawn a player: clears the timeout, restores game mode, teleports to spawn.
     */
    public static void forceRespawn(ServerPlayer player) {
        ServerData serverData = ServerData.get(player.getServer());
        PlayerData playerData = ServerData.getPlayerData(player);

        timedOutPlayers.remove(player.getUUID());
        GameType mode = GameType.byName(playerData.previousGameMode, player.getServer().getDefaultGameType());
        clearTimeoutData(playerData);
        serverData.setDirty();
        saveNow(player.getServer());

        player.setGameMode(mode);
        teleportToSpawn(player);
        player.refreshTabListName();

        player.sendSystemMessage(msg("info.respawned", "You have been respawned!")
                .withStyle(ChatFormatting.GREEN));
    }

    /**
     * Clear a player's timeout without teleporting: restores game mode where they stand.
     */
    public static void clearTimeout(ServerPlayer player) {
        ServerData serverData = ServerData.get(player.getServer());
        PlayerData playerData = ServerData.getPlayerData(player);

        timedOutPlayers.remove(player.getUUID());
        clearTimeoutData(playerData);
        serverData.setDirty();
        saveNow(player.getServer());

        if (player.gameMode.getGameModeForPlayer() == GameType.SPECTATOR) {
            GameType mode = GameType.byName(playerData.previousGameMode, player.getServer().getDefaultGameType());
            player.setGameMode(mode);
        }
        player.refreshTabListName();
    }

    /**
     * Clear every active timeout (online and offline players), restoring frozen
     * players to their previous game mode. Used when the mod is disabled.
     */
    public static void clearAllTimeouts(MinecraftServer server) {
        ServerData serverData = ServerData.get(server);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (timedOutPlayers.contains(player.getUUID())) {
                clearTimeout(player);
            }
        }
        timedOutPlayers.clear();

        boolean changed = false;
        for (PlayerData data : serverData.players.values()) {
            if (data.deathTimestamp > 0) {
                clearTimeoutData(data);
                changed = true;
            }
        }
        if (changed) {
            serverData.setDirty();
            saveNow(server);
        }
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        ServerData serverData = ServerData.get(server);

        // Recover frozen state from disk after a (re)start
        int active = 0;
        for (Map.Entry<UUID, PlayerData> entry : serverData.players.entrySet()) {
            if (entry.getValue().isTimedOut()) {
                active++;
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (player != null) {
                    freezeAtDeathLocation(player, entry.getValue());
                }
            }
        }
        LOGGER.info("[Respawn Timeout] Server started - recovered {} active timeout(s) from disk", active);
    }

    /**
     * Force an immediate disk save of world saved data so timeout state survives
     * unexpected restarts or crashes between auto-saves.
     */
    public static void saveNow(MinecraftServer server) {
        if (server == null) {
            return;
        }
        try {
            server.overworld().getDataStorage().save();
        } catch (Exception e) {
            LOGGER.warn("[Respawn Timeout] Failed to force-save data", e);
        }
    }
}
