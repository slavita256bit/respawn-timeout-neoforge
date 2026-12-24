package dev.creatormind.respawntimeout.config;

import net.neoforged.neoforge.common.ModConfigSpec;
import org.apache.commons.lang3.tuple.Pair;

import java.util.List;

public class ModConfig {

    public static final ModConfigSpec SPEC;
    public static final Config CONFIG;

    static {
        final Pair<Config, ModConfigSpec> pair = new ModConfigSpec.Builder().configure(Config::new);
        SPEC = pair.getRight();
        CONFIG = pair.getLeft();
    }

    public static class Config {
        // General settings
        public final ModConfigSpec.BooleanValue enabled;
        public final ModConfigSpec.IntValue freeDeaths;
        public final ModConfigSpec.BooleanValue dailyReductionEnabled;
        public final ModConfigSpec.IntValue dailyReductionAmount;

        // Timeout tiers: each entry is "deathNumber:timeoutSeconds"
        // e.g., "4:60" means 4th death = 60 seconds
        public final ModConfigSpec.ConfigValue<List<? extends String>> timeoutTiers;

        // Default/fallback timeout for deaths beyond the configured tiers (in seconds)
        public final ModConfigSpec.LongValue maxTimeoutSeconds;
        public final ModConfigSpec.LongValue timeoutIncrementSeconds;

        Config(ModConfigSpec.Builder builder) {
            builder.comment("General settings").push("general");

            enabled = builder
                    .comment("Enable/disable the respawn timeout system")
                    .define("enabled", true);

            freeDeaths = builder
                    .comment("Number of initial deaths with no timeout (default: 3)")
                    .defineInRange("freeDeaths", 3, 0, 100);

            dailyReductionEnabled = builder
                    .comment("Enable daily reduction of death count")
                    .define("dailyReductionEnabled", true);

            dailyReductionAmount = builder
                    .comment("How much to reduce death count per day (default: 1)")
                    .defineInRange("dailyReductionAmount", 1, 0, 10);

            builder.pop();

            builder.comment("Timeout tiers - format: deathNumber:timeoutSeconds").push("tiers");

            timeoutTiers = builder
                    .comment("Progressive timeout tiers. Format: deathNumber:seconds",
                            "Example: \"4:60\" = 4th death causes 60 second timeout",
                            "Values are clamped to maxTimeoutSeconds. Edit in-game with /respawntimeout tier <death> <seconds>",
                            "Default: 4th=1min, 5th=5min, later deaths=capped at 5min")
                    .defineListAllowEmpty(
                            "timeoutTiers",
                            List.of(
                                    "4:60",
                                    "5:300"
                            ),
                            () -> "4:60",
                            obj -> obj instanceof String s && s.matches("\\d+:\\d+")
                    );

            builder.pop();

            builder.comment("Fallback settings for deaths beyond configured tiers").push("fallback");

            maxTimeoutSeconds = builder
                    .comment("Hard cap on ANY timeout in seconds, including tiers (default: 300 = 5 minutes)",
                            "Edit in-game with /respawntimeout max <seconds> - this also regenerates the tier",
                            "progression as a linear ramp that reaches the cap exactly at death #10")
                    .defineInRange("maxTimeoutSeconds", 300L, 0L, 604800L);

            timeoutIncrementSeconds = builder
                    .comment("Additional seconds added per death beyond last tier (default: 60 = 1 minute)",
                            "Edit in-game with /respawntimeout increment <seconds>")
                    .defineInRange("timeoutIncrementSeconds", 60L, 0L, 86400L);

            builder.pop();
        }
    }
}
