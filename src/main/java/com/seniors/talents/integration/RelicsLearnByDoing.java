package com.seniors.talents.integration;

import com.seniors.talents.Talents;
import com.seniors.talents.handler.HandlerLearnByDoing;
import com.seniors.talents.handler.HandlerLearnByDoingConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;

import java.lang.reflect.Method;

/**
 * Learn by doing: a smith identifying a Tarnished Relic -> magic, by the smith level the relic needs (1 to 5, higher
 * for rarer relics; relicIdentifyMagic). Tarnished Relics posts RelicIdentifiedEvent (0.7.3+) on the Forge bus.
 * <p>
 * Talents isn't built against Tarnished Relics, so the event class is looked up by name and its getters called by
 * reflection: with Tarnished Relics missing (or older than 0.7.3) this does nothing.
 */
public final class RelicsLearnByDoing {

    private static final String EVENT = "com.flankrat.tarnishedrelics.api.RelicIdentifiedEvent";
    private static Method getPlayer, getSmithLevel;

    private RelicsLearnByDoing() {}

    @SuppressWarnings("unchecked")
    public static void register() {
        Class<? extends Event> type;
        try {
            type = (Class<? extends Event>) Class.forName(EVENT);
            getPlayer = type.getMethod("getPlayer");
            getSmithLevel = type.getMethod("getSmithLevel");
        } catch (ReflectiveOperationException | LinkageError e) {
            return;   // Tarnished Relics isn't installed, or is too old to post the event
        }
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, type, RelicsLearnByDoing::onIdentified);
        Talents.getLOGGER().info("Learn by doing: Tarnished Relics identification gives magic XP");
    }

    private static void onIdentified(Event event) {
        if (!HandlerLearnByDoing.enabled()) return;
        try {
            if (!(getPlayer.invoke(event) instanceof Player player) || !(player instanceof ServerPlayer serverPlayer)) return;
            int level = (Integer) getSmithLevel.invoke(event);
            // smith level 1..5 -> list index 0..4
            HandlerLearnByDoing.give(serverPlayer, HandlerLearnByDoing.MAGIC,
                    HandlerLearnByDoingConfig.byTier(HandlerLearnByDoingConfig.HANDLER.instance().relicIdentifyMagic, level - 1));
        } catch (ReflectiveOperationException | ClassCastException e) {
            Talents.getLOGGER().warn("Learn by doing: couldn't read a Tarnished Relics identify event", e);
        }
    }
}
