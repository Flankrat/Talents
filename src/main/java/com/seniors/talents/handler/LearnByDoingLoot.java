package com.seniors.talents.handler;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Learn by doing: loot chests -> gathering, the first time a container's loot is rolled for a player.
 * <p>
 * A container's loot table is rolled once, when the first player opens it (vanilla passes that player to the roll),
 * and then cleared, so each chest counts once and can't be farmed. MixLootTableFill calls {@link #chestOpened} right
 * after LootTable.fill, which every container roll goes through (chests, barrels, minecart and boat chests, modded
 * containers), so what's counted is what actually ended up in the container: everything every mod added to the loot
 * (KubeJS, relics, unique weapons...) and nothing that was rolled but didn't fit.
 * <p>
 * Worth: chestStackGathering per stack plus chestLockGathering per lock level of each item, times the table's tier
 * from chestTiers (the pack lists its rare and epic dungeon chests there). The opener gets all of it; other players
 * within chestShareRadius who moved or fought within chestShareActiveTicks get chestShareFraction of it.
 */
public final class LearnByDoingLoot {

    private LearnByDoingLoot() {}

    /** A container just rolled this loot table for this player. */
    public static void chestOpened(ServerPlayer player, ResourceLocation table, Container container) {
        if (!HandlerLearnByDoing.enabled()) return;
        List<ItemStack> loot = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize(); i++) loot.add(container.getItem(i));
        double worth = worth(loot, table.toString());
        HandlerLearnByDoing.give(player, HandlerLearnByDoing.GATHERING, worth);
        // the rest of the group nearby gets a share, so whoever reaches the chest first doesn't take it all
        HandlerLearnByDoingConfig rates = HandlerLearnByDoingConfig.HANDLER.instance();
        if (rates.chestShareFraction <= 0) return;
        double radius = rates.chestShareRadius;
        for (ServerPlayer other : player.serverLevel().players())
            if (other != player && !other.isSpectator() && other.distanceToSqr(player) <= radius * radius
                    && HandlerLearnByDoing.recentlyActive(other))   // standing AFK next to a looter earns nothing
                HandlerLearnByDoing.give(other, HandlerLearnByDoing.GATHERING, worth * rates.chestShareFraction);
    }

    /** Gathering XP a chest's loot is worth (also used by the pack GameTest). */
    public static double worth(Iterable<ItemStack> loot, String tableId) {
        HandlerLearnByDoingConfig rates = HandlerLearnByDoingConfig.HANDLER.instance();
        double xp = 0;
        for (ItemStack stack : loot) {
            if (stack.isEmpty()) continue;
            xp += rates.chestStackGathering + HandlerLearnByDoing.lockLevel(stack) * rates.chestLockGathering;
        }
        return xp * rates.chestTier(tableId);
    }
}
