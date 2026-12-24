package dev.creatormind.respawntimeout.commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.LiteralCommandNode;
import dev.creatormind.respawntimeout.RespawnTimeoutMod;
import dev.creatormind.respawntimeout.config.ModConfig;
import dev.creatormind.respawntimeout.state.PlayerData;
import dev.creatormind.respawntimeout.state.ServerData;
import dev.creatormind.respawntimeout.utils.TimeFormatter;
import dev.creatormind.respawntimeout.utils.TimeoutCalculator;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public class RespawnTimeoutCommand {

    private static final int ADMIN_PERMISSION = 2;

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralCommandNode<CommandSourceStack> root = dispatcher.register(literal("respawntimeout")
                .requires(source -> source.hasPermission(ADMIN_PERMISSION))

                // /respawntimeout get [player]
                .then(literal("get")
                        .executes(ctx -> getOwnStats(ctx.getSource()))
                        .then(argument("player", EntityArgument.player())
                                .executes(ctx -> getPlayerStats(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"))))
                )

                // /respawntimeout set <player> <deaths>
                .then(literal("set")
                        .then(argument("player", EntityArgument.player())
                                .then(argument("deaths", IntegerArgumentType.integer(0))
                                        .executes(ctx -> setDeaths(
                                                ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                IntegerArgumentType.getInteger(ctx, "deaths")
                                        )))
                        )
                )

                // /respawntimeout add <player> [amount]
                .then(literal("add")
                        .then(argument("player", EntityArgument.player())
                                .executes(ctx -> addDeaths(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"), 1))
                                .then(argument("amount", IntegerArgumentType.integer(1))
                                        .executes(ctx -> addDeaths(
                                                ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                IntegerArgumentType.getInteger(ctx, "amount")
                                        )))
                        )
                )

                // /respawntimeout reduce <player> [amount]
                .then(literal("reduce")
                        .then(argument("player", EntityArgument.player())
                                .executes(ctx -> reduceDeaths(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"), 1))
                                .then(argument("amount", IntegerArgumentType.integer(1))
                                        .executes(ctx -> reduceDeaths(
                                                ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                IntegerArgumentType.getInteger(ctx, "amount")
                                        )))
                        )
                )

                // /respawntimeout reset <player>
                .then(literal("reset")
                        .then(argument("player", EntityArgument.player())
                                .executes(ctx -> resetPlayer(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"))))
                )

                // /respawntimeout clear <player> - clear active timeout
                .then(literal("clear")
                        .then(argument("player", EntityArgument.player())
                                .executes(ctx -> clearTimeout(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"))))
                )

                // /respawntimeout respawn <player> - force respawn
                .then(literal("respawn")
                        .then(argument("player", EntityArgument.player())
                                .executes(ctx -> forceRespawn(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"))))
                )

                // --- Configuration commands: all changes apply instantly and are
                // --- saved to the config file automatically. No file editing needed.

                // /respawntimeout tier <deathNumber> <seconds> - add/update a timeout tier
                .then(literal("tier")
                        .then(argument("deathNumber", IntegerArgumentType.integer(1))
                                .then(argument("seconds", LongArgumentType.longArg(0))
                                        .executes(ctx -> setTier(
                                                ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "deathNumber"),
                                                LongArgumentType.getLong(ctx, "seconds")
                                        )))
                        )
                )

                // /respawntimeout removetier <deathNumber> - remove a timeout tier
                .then(literal("removetier")
                        .then(argument("deathNumber", IntegerArgumentType.integer(1))
                                .executes(ctx -> removeTier(
                                        ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "deathNumber")
                                )))
                )

                // /respawntimeout free <count> - deaths with no timeout
                .then(literal("free")
                        .then(argument("count", IntegerArgumentType.integer(0, 100))
                                .executes(ctx -> setFreeDeaths(
                                        ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "count")
                                )))
                )

                // /respawntimeout max <seconds> - hard cap on any timeout
                .then(literal("max")
                        .then(argument("seconds", LongArgumentType.longArg(0, 604800))
                                .executes(ctx -> setMaxTimeout(
                                        ctx.getSource(),
                                        LongArgumentType.getLong(ctx, "seconds")
                                )))
                )

                // /respawntimeout increment <seconds> - added per death beyond last tier
                .then(literal("increment")
                        .then(argument("seconds", LongArgumentType.longArg(0, 86400))
                                .executes(ctx -> setIncrement(
                                        ctx.getSource(),
                                        LongArgumentType.getLong(ctx, "seconds")
                                )))
                )

                // /respawntimeout daily <amount> - daily death-count reduction (0 = off)
                .then(literal("daily")
                        .then(argument("amount", IntegerArgumentType.integer(0, 10))
                                .executes(ctx -> setDailyReduction(
                                        ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "amount")
                                )))
                )

                // /respawntimeout toggle - enable/disable the whole mod
                .then(literal("toggle")
                        .executes(ctx -> toggleEnabled(ctx.getSource()))
                )

                // /respawntimeout tiers - list all tiers + cap
                .then(literal("tiers")
                        .executes(ctx -> listTiers(ctx.getSource()))
                )

                // /respawntimeout settings - show all current values
                .then(literal("settings")
                        .executes(ctx -> showSettings(ctx.getSource()))
                )
        );

        // /rt is a full alias of /respawntimeout; bare /rt shows own stats to everyone
        dispatcher.register(literal("rt")
                .executes(ctx -> getOwnStats(ctx.getSource()))
                .redirect(root)
        );
    }

    private static int getOwnStats(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        return getPlayerStats(source, player);
    }

    private static int getPlayerStats(CommandSourceStack source, ServerPlayer target) {
        ServerData serverData = ServerData.get(source.getServer());
        PlayerData data = serverData.players.get(target.getUUID());

        if (data == null) {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.get.no_data",
                    "No data found for %s", target.getName())
                    .withStyle(ChatFormatting.YELLOW), false);
            return Command.SINGLE_SUCCESS;
        }

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.get.header",
                "=== Respawn Timeout stats for %s ===", target.getName())
                .withStyle(ChatFormatting.GOLD), false);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.get.deaths",
                "Death count: %s", data.deathCount)
                .withStyle(ChatFormatting.WHITE), false);

        if (data.isTimedOut()) {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.get.timeout",
                    "Currently timed out! Remaining: %s", TimeFormatter.format(data.getRemainingSeconds()))
                    .withStyle(ChatFormatting.RED), false);
        } else {
            long nextTimeout = TimeoutCalculator.getTimeoutForDeath(data.deathCount + 1);
            if (nextTimeout > 0) {
                source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.get.next_timeout",
                        "Next death (#%s) timeout: %s", data.deathCount + 1, TimeFormatter.format(nextTimeout))
                        .withStyle(ChatFormatting.YELLOW), false);
            } else {
                source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.get.no_timeout",
                        "Next death: no timeout")
                        .withStyle(ChatFormatting.GREEN), false);
            }
        }

        return Command.SINGLE_SUCCESS;
    }

    private static int setDeaths(CommandSourceStack source, ServerPlayer target, int deaths) {
        ServerData serverData = ServerData.get(source.getServer());
        PlayerData data = ServerData.getPlayerData(target);

        data.deathCount = deaths;
        serverData.setDirty();
        RespawnTimeoutMod.saveNow(source.getServer());

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.set.success",
                "Set %s's death count to %s", target.getName(), deaths)
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    private static int addDeaths(CommandSourceStack source, ServerPlayer target, int amount) {
        ServerData serverData = ServerData.get(source.getServer());
        PlayerData data = ServerData.getPlayerData(target);

        data.deathCount += amount;
        serverData.setDirty();
        RespawnTimeoutMod.saveNow(source.getServer());

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.add.success",
                "Added %s death(s) to %s. New count: %s", amount, target.getName(), data.deathCount)
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    private static int reduceDeaths(CommandSourceStack source, ServerPlayer target, int amount) {
        ServerData serverData = ServerData.get(source.getServer());
        PlayerData data = ServerData.getPlayerData(target);

        data.deathCount = Math.max(0, data.deathCount - amount);
        serverData.setDirty();
        RespawnTimeoutMod.saveNow(source.getServer());

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.reduce.success",
                "Reduced %s death(s) from %s. New count: %s", amount, target.getName(), data.deathCount)
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    private static int resetPlayer(CommandSourceStack source, ServerPlayer target) {
        ServerData serverData = ServerData.get(source.getServer());
        PlayerData data = ServerData.getPlayerData(target);

        RespawnTimeoutMod.clearTimeout(target);
        data.deathCount = 0;
        serverData.setDirty();
        RespawnTimeoutMod.saveNow(source.getServer());

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.reset.success",
                "Reset all data for %s", target.getName())
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    private static int clearTimeout(CommandSourceStack source, ServerPlayer target) {
        RespawnTimeoutMod.clearTimeout(target);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.clear.success",
                "Cleared timeout for %s", target.getName())
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    private static int forceRespawn(CommandSourceStack source, ServerPlayer target) {
        RespawnTimeoutMod.forceRespawn(target);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.respawn.success",
                "Force respawned %s", target.getName())
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    // ------------------------------------------------------------------
    // Configuration commands. Every mutation is applied immediately via
    // ConfigValue.set() (restart type NONE, so the cache updates at once)
    // and persisted to the config file via ModConfigSpec.save().
    // ------------------------------------------------------------------

    private static Map<Integer, Long> readTiers() {
        Map<Integer, Long> tiers = new TreeMap<>();
        for (String entry : ModConfig.CONFIG.timeoutTiers.get()) {
            String[] parts = entry.split(":");
            if (parts.length == 2) {
                try {
                    tiers.put(Integer.parseInt(parts[0].trim()), Long.parseLong(parts[1].trim()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return tiers;
    }

    private static void writeTiers(Map<Integer, Long> tiers) {
        List<String> entries = new ArrayList<>();
        tiers.forEach((death, seconds) -> entries.add(death + ":" + seconds));
        ModConfig.CONFIG.timeoutTiers.set(entries);
        ModConfig.SPEC.save();
    }

    private static int setTier(CommandSourceStack source, int deathNumber, long seconds) {
        Map<Integer, Long> tiers = readTiers();
        tiers.put(deathNumber, seconds);
        writeTiers(tiers);

        long cap = ModConfig.CONFIG.maxTimeoutSeconds.get();
        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.tier.set",
                "Death #%s timeout set to %s (saved to config)", deathNumber, TimeFormatter.format(seconds))
                .withStyle(ChatFormatting.GREEN), true);

        if (seconds > cap) {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.tier.clamped",
                    "Note: this exceeds the max cap (%s), so the effective timeout is %s",
                    TimeFormatter.format(cap), TimeFormatter.format(cap))
                    .withStyle(ChatFormatting.YELLOW), false);
        }

        return Command.SINGLE_SUCCESS;
    }

    private static int removeTier(CommandSourceStack source, int deathNumber) {
        Map<Integer, Long> tiers = readTiers();

        if (!tiers.containsKey(deathNumber)) {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.tier.notfound",
                    "No tier configured for death #%s", deathNumber)
                    .withStyle(ChatFormatting.YELLOW), false);
            return Command.SINGLE_SUCCESS;
        }

        tiers.remove(deathNumber);
        writeTiers(tiers);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.tier.removed",
                "Tier for death #%s removed (saved to config)", deathNumber)
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    private static int setFreeDeaths(CommandSourceStack source, int count) {
        ModConfig.CONFIG.freeDeaths.set(count);
        ModConfig.SPEC.save();

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.free.set",
                "Free deaths (no timeout) set to %s (saved to config)", count)
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    /**
     * Sets the hard cap and regenerates the whole tier progression as a linear ramp
     * that reaches the cap exactly at death #10 (starting after the free deaths).
     * Individual tiers can be fine-tuned afterwards with /respawntimeout tier.
     */
    private static int setMaxTimeout(CommandSourceStack source, long seconds) {
        ModConfig.CONFIG.maxTimeoutSeconds.set(seconds);

        int freeDeaths = ModConfig.CONFIG.freeDeaths.get();
        int capDeath = 10;
        boolean regenerated = false;

        if (seconds > 0 && freeDeaths < capDeath) {
            Map<Integer, Long> tiers = new TreeMap<>();
            int steps = capDeath - freeDeaths;
            for (int death = freeDeaths + 1; death <= capDeath; death++) {
                long value = Math.round((double) seconds * (death - freeDeaths) / steps);
                tiers.put(death, Math.max(1L, value));
            }
            tiers.put(capDeath, seconds); // cap reached exactly at death #10
            writeTiers(tiers); // also saves the config file (cap included)
            regenerated = true;
        } else {
            ModConfig.SPEC.save();
        }

        final boolean didRegenerate = regenerated;
        final int startDeath = freeDeaths + 1;

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.max.set",
                "Max timeout cap set to %s (saved to config)", TimeFormatter.format(seconds))
                .withStyle(ChatFormatting.GREEN), true);

        if (didRegenerate) {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.max.tiers_regenerated",
                    "Tier progression regenerated for deaths %s-%s; the cap is reached at death #%s",
                    startDeath, capDeath, capDeath)
                    .withStyle(ChatFormatting.YELLOW), false);
        } else {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.max.no_regen",
                    "Tiers were NOT regenerated (cap is 0 or free deaths >= %s); adjust them manually with /respawntimeout tier",
                    capDeath)
                    .withStyle(ChatFormatting.YELLOW), false);
        }

        return Command.SINGLE_SUCCESS;
    }

    private static int setIncrement(CommandSourceStack source, long seconds) {
        ModConfig.CONFIG.timeoutIncrementSeconds.set(seconds);
        ModConfig.SPEC.save();

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.increment.set",
                "Timeout increment set to %s (saved to config)", TimeFormatter.format(seconds))
                .withStyle(ChatFormatting.GREEN), true);

        return Command.SINGLE_SUCCESS;
    }

    private static int setDailyReduction(CommandSourceStack source, int amount) {
        ModConfig.CONFIG.dailyReductionAmount.set(amount);
        ModConfig.CONFIG.dailyReductionEnabled.set(amount > 0);
        ModConfig.SPEC.save();

        if (amount > 0) {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.daily.set",
                    "Daily death-count reduction set to -%s per day (saved to config)", amount)
                    .withStyle(ChatFormatting.GREEN), true);
        } else {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.daily.off",
                    "Daily reduction disabled (saved to config)")
                    .withStyle(ChatFormatting.GREEN), true);
        }

        return Command.SINGLE_SUCCESS;
    }

    private static int toggleEnabled(CommandSourceStack source) {
        boolean newState = !ModConfig.CONFIG.enabled.get();
        ModConfig.CONFIG.enabled.set(newState);
        ModConfig.SPEC.save();

        if (!newState) {
            // Releasing everyone so nobody is left stuck in spectator
            RespawnTimeoutMod.clearAllTimeouts(source.getServer());
        }

        if (newState) {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.toggle.enabled",
                    "Respawn timeout is now ENABLED (saved to config)")
                    .withStyle(ChatFormatting.GREEN), true);
        } else {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.toggle.disabled",
                    "Respawn timeout is now DISABLED (saved to config); all active timeouts were cleared")
                    .withStyle(ChatFormatting.RED), true);
        }

        return Command.SINGLE_SUCCESS;
    }

    private static int listTiers(CommandSourceStack source) {
        Map<Integer, Long> tiers = readTiers();
        int freeDeaths = ModConfig.CONFIG.freeDeaths.get();
        long cap = ModConfig.CONFIG.maxTimeoutSeconds.get();

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.tiers.header",
                "=== Respawn Timeout tiers ===")
                .withStyle(ChatFormatting.GOLD), false);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.tiers.free",
                "Deaths 1-%s: no timeout", freeDeaths)
                .withStyle(ChatFormatting.GREEN), false);

        for (Map.Entry<Integer, Long> entry : tiers.entrySet()) {
            source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.tiers.entry",
                    "Death #%s: %s", entry.getKey(), TimeFormatter.format(entry.getValue()))
                    .withStyle(ChatFormatting.WHITE), false);
        }

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.tiers.cap",
                "Max cap: %s (all timeouts are clamped to this)", TimeFormatter.format(cap))
                .withStyle(ChatFormatting.YELLOW), false);

        return Command.SINGLE_SUCCESS;
    }

    private static int showSettings(CommandSourceStack source) {
        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.settings.header",
                "=== Respawn Timeout settings ===")
                .withStyle(ChatFormatting.GOLD), false);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.settings.enabled",
                "Mod enabled: %s", ModConfig.CONFIG.enabled.get())
                .withStyle(ChatFormatting.WHITE), false);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.settings.freedeaths",
                "Free deaths (no timeout): %s", ModConfig.CONFIG.freeDeaths.get())
                .withStyle(ChatFormatting.WHITE), false);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.settings.max",
                "Max timeout cap: %s", TimeFormatter.format(ModConfig.CONFIG.maxTimeoutSeconds.get()))
                .withStyle(ChatFormatting.WHITE), false);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.settings.increment",
                "Increment per death beyond last tier: %s", TimeFormatter.format(ModConfig.CONFIG.timeoutIncrementSeconds.get()))
                .withStyle(ChatFormatting.WHITE), false);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.settings.daily",
                "Daily reduction: -%s (enabled: %s)",
                ModConfig.CONFIG.dailyReductionAmount.get(), ModConfig.CONFIG.dailyReductionEnabled.get())
                .withStyle(ChatFormatting.WHITE), false);

        source.sendSuccess(() -> RespawnTimeoutMod.msg("commands.settings.hint",
                "All /respawntimeout config commands apply instantly and save to the config file automatically")
                .withStyle(ChatFormatting.GRAY), false);

        return Command.SINGLE_SUCCESS;
    }
}
