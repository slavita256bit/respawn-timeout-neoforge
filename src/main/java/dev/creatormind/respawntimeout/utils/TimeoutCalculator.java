package dev.creatormind.respawntimeout.utils;

import dev.creatormind.respawntimeout.config.ModConfig;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TimeoutCalculator {

    private static Map<Integer, Long> parseTiers() {
        Map<Integer, Long> tiers = new HashMap<>();
        List<? extends String> tierList = ModConfig.CONFIG.timeoutTiers.get();

        for (String entry : tierList) {
            String[] parts = entry.split(":");
            if (parts.length == 2) {
                try {
                    int deathNumber = Integer.parseInt(parts[0].trim());
                    long seconds = Long.parseLong(parts[1].trim());
                    tiers.put(deathNumber, seconds);
                } catch (NumberFormatException ignored) {
                }
            }
        }

        return tiers;
    }

    /**
     * Calculate the timeout in seconds for a given death count.
     * The result is always clamped to the configured maxTimeoutSeconds hard cap.
     *
     * @param deathCount The number of times the player has died
     * @return Timeout in seconds, or 0 if no timeout applies
     */
    public static long getTimeoutForDeath(int deathCount) {
        int freeDeaths = ModConfig.CONFIG.freeDeaths.get();

        // First N deaths are free
        if (deathCount <= freeDeaths) {
            return 0L;
        }

        long cap = ModConfig.CONFIG.maxTimeoutSeconds.get();
        Map<Integer, Long> tiers = parseTiers();

        // Check if there's an exact tier configured for this death count
        if (tiers.containsKey(deathCount)) {
            return Math.min(tiers.get(deathCount), cap);
        }

        // Find the highest configured tier below this death count
        int highestTier = 0;
        long highestTimeout = 0L;
        for (Map.Entry<Integer, Long> entry : tiers.entrySet()) {
            if (entry.getKey() < deathCount && entry.getKey() > highestTier) {
                highestTier = entry.getKey();
                highestTimeout = entry.getValue();
            }
        }

        // If no tiers configured at or below this death count, no timeout applies
        if (highestTier == 0) {
            return 0L;
        }

        // Calculate progressive timeout beyond the last tier
        long increment = ModConfig.CONFIG.timeoutIncrementSeconds.get();

        int deathsBeyond = deathCount - highestTier;
        long calculatedTimeout = highestTimeout + (deathsBeyond * increment);

        return Math.min(calculatedTimeout, cap);
    }
}
