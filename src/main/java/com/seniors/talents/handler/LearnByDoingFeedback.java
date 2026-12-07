package com.seniors.talents.handler;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Learn by doing feedback, fed by every XP gain ({@link HandlerLearnByDoing#give}):
 * <ul>
 *   <li>Diminishing returns per source ({@link #diminished}), so no single repeated action (an AFK farm) carries a
 *       player.</li>
 *   <li>Action-bar popups: gains are added up per aptitude and shown once a second ("+9.6 Mining  +2.0 Farming"), for
 *       totals of at least gainPopupMin. Off by default (gainPopupsByDefault); each player switches it with
 *       /talents_lbd popups, kept in their persisted data so it survives death.</li>
 *   <li>Stats for balancing (/talents_lbd stats): each player's gains this session, by aptitude and source. The
 *       source is the method that called give() (e.g. HandlerLearnByDoing.onBreak, LearnByDoingLoot.chestOpened),
 *       found with a StackWalker, so no call site needs a label.</li>
 * </ul>
 */
public final class LearnByDoingFeedback {

    private static final String POPUPS = "talents_lbd_popups";
    private static final StackWalker WALKER = StackWalker.getInstance();
    // frames that are part of giving XP, not where it came from
    private static final Set<String> PLUMBING = Set.of("give", "gained", "source");
    // diminishing returns: recent XP decays with this time constant (ticks), so it reads as "about the last hour"
    private static final double RECENT_TICKS = 72000;

    // player -> "aptitude <- source" -> total this session
    private static final Map<UUID, Map<String, Double>> STATS = new HashMap<>();
    // player -> aptitude -> gains not shown yet
    private static final Map<UUID, Map<String, Double>> POPUP = new HashMap<>();
    // player -> "aptitude <- source" -> {recent XP (decaying), game time it was last updated}. Kept over logouts, so
    // relogging doesn't reset it (a few entries per player, gone on restart)
    private static final Map<UUID, Map<String, double[]>> RECENT = new HashMap<>();

    private LearnByDoingFeedback() {}

    /** The handler that called give(), as "Class.method" (e.g. "HandlerLearnByDoing.onBreak"). */
    static String source() {
        return WALKER.walk(frames -> frames
                .filter(f -> !f.getClassName().equals(LearnByDoingFeedback.class.getName()) && !PLUMBING.contains(f.getMethodName()))
                .findFirst()
                .map(f -> f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1) + "." + f.getMethodName())
                .orElse("?"));
    }

    /**
     * Diminishing returns: what a gain is worth after this source's recent XP for this player. Recent XP decays over
     * about an hour; the part of a gain that takes it past repeatHourlyCap x the aptitude's current level cost only
     * pays repeatOverCapFactor. So any one repeated source can give roughly one level an hour at full rate (more at
     * the reduced rate), while doing many different things is never slowed. Sources in repeatExempt pay in full.
     */
    static double diminished(ServerPlayer player, String aptitude, String source, double amount, int levelCost) {
        HandlerLearnByDoingConfig rates = HandlerLearnByDoingConfig.HANDLER.instance();
        if (rates.repeatHourlyCap <= 0 || exempt(source, rates)) return amount;
        long now = player.level().getGameTime();
        double[] recent = RECENT.computeIfAbsent(player.getUUID(), id -> new HashMap<>())
                .computeIfAbsent(aptitude + " <- " + source, k -> new double[]{0, now});
        recent[0] *= Math.exp(-Math.max(0, now - recent[1]) / RECENT_TICKS);
        recent[1] = now;
        double cap = rates.repeatHourlyCap * levelCost;
        double full = Math.max(0, Math.min(amount, cap - recent[0]));   // the part still under the cap
        recent[0] += amount;                                            // count all of it, so farming stays capped
        return full + (amount - full) * rates.repeatOverCapFactor;
    }

    private static boolean exempt(String source, HandlerLearnByDoingConfig rates) {
        for (String entry : rates.repeatExempt)
            if (source.equals(entry) || source.startsWith(entry + ".")) return true;
        return false;
    }

    /** Called by give() for every real gain (after scale and diminishing returns, not in creative). */
    static void gained(ServerPlayer player, String aptitude, String source, double amount) {
        STATS.computeIfAbsent(player.getUUID(), id -> new TreeMap<>()).merge(aptitude + " <- " + source, amount, Double::sum);
        if (popupsOn(player)) POPUP.computeIfAbsent(player.getUUID(), id -> new TreeMap<>()).merge(aptitude, amount, Double::sum);
    }

    /** Whether this player sees gain popups (their own choice, else the config default). */
    public static boolean popupsOn(Player player) {
        CompoundTag data = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        return data.contains(POPUPS) ? data.getBoolean(POPUPS) : HandlerLearnByDoingConfig.HANDLER.instance().gainPopupsByDefault;
    }

    /** Switches the popups for a player; returns the new state. */
    public static boolean togglePopups(ServerPlayer player) {
        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        boolean on = !popupsOn(player);
        persisted.putBoolean(POPUPS, on);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        if (!on) POPUP.remove(player.getUUID());
        return on;
    }

    /** This session's gains for a player, "aptitude <- source" -> total (empty map if none). */
    public static Map<String, Double> stats(UUID player) {
        return STATS.getOrDefault(player, Map.of());
    }

    public static void resetStats(UUID player) {
        STATS.remove(player);
    }

    /** Once a second: show each player's gains since the last popup in the action bar. */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || POPUP.isEmpty()) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % 20 != 0) return;
        double min = HandlerLearnByDoingConfig.HANDLER.instance().gainPopupMin;
        for (Map.Entry<UUID, Map<String, Double>> entry : POPUP.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) continue;
            MutableComponent line = Component.empty();
            boolean any = false;
            var gains = entry.getValue().entrySet().iterator();
            while (gains.hasNext()) {
                Map.Entry<String, Double> gain = gains.next();
                if (gain.getValue() < min) continue;   // small gains keep adding up until they're worth showing
                gains.remove();
                if (any) line.append("   ");
                var aptitude = com.seniors.talents.registry.RegistryAptitudes.getAptitude(gain.getKey());
                line.append(Component.literal(String.format("+%.1f ", gain.getValue())).withStyle(ChatFormatting.GREEN))
                        .append((aptitude == null ? Component.literal(gain.getKey()) : Component.translatable(aptitude.getKey()))
                                .withStyle(ChatFormatting.GRAY));
                any = true;
            }
            if (any) player.displayClientMessage(line, true);
        }
        POPUP.values().removeIf(Map::isEmpty);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        POPUP.remove(event.getEntity().getUUID());
        STATS.remove(event.getEntity().getUUID());
    }
}
