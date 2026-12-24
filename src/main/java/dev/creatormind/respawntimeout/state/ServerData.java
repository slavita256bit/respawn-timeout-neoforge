package dev.creatormind.respawntimeout.state;

import dev.creatormind.respawntimeout.RespawnTimeoutMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class ServerData extends SavedData {

    private static final String DATA_NAME = RespawnTimeoutMod.MOD_ID + "_data";

    public final Map<UUID, PlayerData> players = new HashMap<>();
    public long lastDailyReductionCheck = 0L;

    public static ServerData get(MinecraftServer server) {
        return server.overworld()
                .getDataStorage()
                .computeIfAbsent(
                        new SavedData.Factory<>(ServerData::new, ServerData::load, null),
                        DATA_NAME
                );
    }

    public static PlayerData getPlayerData(ServerPlayer player) {
        ServerData data = get(player.getServer());
        return data.players.computeIfAbsent(player.getUUID(), uuid -> new PlayerData());
    }

    public static ServerData load(CompoundTag tag, HolderLookup.Provider provider) {
        ServerData data = new ServerData();

        CompoundTag playersTag = tag.getCompound("players");
        for (String key : playersTag.getAllKeys()) {
            UUID uuid = UUID.fromString(key);
            PlayerData playerData = PlayerData.deserialize(playersTag.getCompound(key));
            data.players.put(uuid, playerData);
        }

        data.lastDailyReductionCheck = tag.getLong("lastDailyReductionCheck");
        return data;
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider provider) {
        CompoundTag playersTag = new CompoundTag();
        players.forEach((uuid, playerData) -> {
            playersTag.put(uuid.toString(), playerData.serialize());
        });

        tag.put("players", playersTag);
        tag.putLong("lastDailyReductionCheck", lastDailyReductionCheck);
        return tag;
    }


}
