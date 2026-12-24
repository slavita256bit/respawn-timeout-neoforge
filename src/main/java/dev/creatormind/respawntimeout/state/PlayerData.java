package dev.creatormind.respawntimeout.state;

import net.minecraft.nbt.CompoundTag;

public class PlayerData {

    public int deathCount = 0;
    public long deathTimestamp = 0L;
    public long respawnTimeoutSeconds = 0L;
    public long lastDailyReduction = 0L;

    // Death location for frozen spectator (Y is already +1 block)
    public double deathX = 0D;
    public double deathY = 0D;
    public double deathZ = 0D;
    public String deathDimension = "";
    public float deathYaw = 0F;
    public float deathPitch = 0F;

    // Game mode to restore when the timeout expires
    public String previousGameMode = "survival";

    public CompoundTag serialize() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("deathCount", deathCount);
        tag.putLong("deathTimestamp", deathTimestamp);
        tag.putLong("respawnTimeoutSeconds", respawnTimeoutSeconds);
        tag.putLong("lastDailyReduction", lastDailyReduction);
        tag.putDouble("deathX", deathX);
        tag.putDouble("deathY", deathY);
        tag.putDouble("deathZ", deathZ);
        tag.putString("deathDimension", deathDimension);
        tag.putFloat("deathYaw", deathYaw);
        tag.putFloat("deathPitch", deathPitch);
        tag.putString("previousGameMode", previousGameMode);
        return tag;
    }

    public static PlayerData deserialize(CompoundTag tag) {
        PlayerData data = new PlayerData();
        data.deathCount = tag.getInt("deathCount");
        data.deathTimestamp = tag.getLong("deathTimestamp");
        data.respawnTimeoutSeconds = tag.getLong("respawnTimeoutSeconds");
        data.lastDailyReduction = tag.getLong("lastDailyReduction");
        data.deathX = tag.getDouble("deathX");
        data.deathY = tag.getDouble("deathY");
        data.deathZ = tag.getDouble("deathZ");
        data.deathDimension = tag.getString("deathDimension");
        data.deathYaw = tag.getFloat("deathYaw");
        data.deathPitch = tag.getFloat("deathPitch");
        String mode = tag.getString("previousGameMode");
        if (!mode.isEmpty()) {
            data.previousGameMode = mode;
        }
        return data;
    }

    public boolean isTimedOut() {
        if (deathTimestamp == 0L || respawnTimeoutSeconds <= 0L) {
            return false;
        }
        long elapsed = (System.currentTimeMillis() - deathTimestamp) / 1000L;
        return elapsed < respawnTimeoutSeconds;
    }

    public long getRemainingSeconds() {
        if (!isTimedOut()) {
            return 0L;
        }
        long elapsed = (System.currentTimeMillis() - deathTimestamp) / 1000L;
        return Math.max(0L, respawnTimeoutSeconds - elapsed);
    }
}
