package com.seniors.talents.network.packet.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.seniors.talents.handler.HandlerLearnByDoingConfig;
import com.seniors.talents.network.ServerNetworking;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Sends the server's learn-by-doing rates to a joining player, so item tooltips show what the server actually pays.
 * The client keeps them in {@link #rates} and never writes them to its own config file (in singleplayer the server and
 * client share one config object, so overwriting it would be pointless, and on a server it isn't the client's to
 * change). chestTiers is left out: it's only used on the server and is thousands of entries long.
 */
public class LearnByDoingConfigSyncCP {

    private static final Gson GSON = new Gson();
    private static final int MAX_LENGTH = 1 << 20;

    /** The server's rates as last received; null until the first sync (then tooltips fall back to the local config). */
    public static volatile HandlerLearnByDoingConfig rates;

    private final String json;

    public LearnByDoingConfigSyncCP() {
        JsonObject object = GSON.toJsonTree(HandlerLearnByDoingConfig.HANDLER.instance()).getAsJsonObject();
        object.remove("chestTiers");
        json = object.toString();
    }

    public LearnByDoingConfigSyncCP(FriendlyByteBuf buffer) {
        json = buffer.readUtf(MAX_LENGTH);
    }

    public void toBytes(FriendlyByteBuf buffer) {
        buffer.writeUtf(json, MAX_LENGTH);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> rates = GSON.fromJson(json, HandlerLearnByDoingConfig.class));
        context.setPacketHandled(true);
    }

    /** The rates tooltips should show: the server's if received, else this side's own config. */
    public static HandlerLearnByDoingConfig current() {
        HandlerLearnByDoingConfig received = rates;
        return received != null ? received : HandlerLearnByDoingConfig.HANDLER.instance();
    }

    public static void sendToPlayer(ServerPlayer player) {
        ServerNetworking.sendToPlayer(new LearnByDoingConfigSyncCP(), player);
    }
}
