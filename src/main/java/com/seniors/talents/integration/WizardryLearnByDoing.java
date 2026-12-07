package com.seniors.talents.integration;

import com.binaris.wizardry.api.content.event.DiscoverSpellEvent;
import com.binaris.wizardry.api.content.event.SpellBindEvent;
import com.binaris.wizardry.api.content.event.SpellCastEvent;
import com.binaris.wizardry.api.content.spell.Spell;
import com.binaris.wizardry.api.content.spell.SpellTier;
import com.binaris.wizardry.content.item.ArcaneTomeItem;
import com.binaris.wizardry.content.item.WandUpgradeItem;
import com.binaris.wizardry.content.menu.ArcaneWorkbenchMenu;
import com.binaris.wizardry.core.event.EventPriorityOrder;
import com.binaris.wizardry.core.event.WizardryEventBus;
import com.binaris.wizardry.setup.registries.SpellTiers;
import com.seniors.talents.handler.HandlerLearnByDoing;
import com.seniors.talents.handler.HandlerLearnByDoingConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Learn by doing for Electroblob's Wizardry -> magic. Wizardry has its own event bus (not Forge's), so the listeners
 * are registered there. Only loaded when Wizardry is installed (Talents checks for the "ebwizardry" mod first).
 * <ul>
 *   <li>Casting from a wand, by the spell's mana cost. Post fires once when a cast starts (instant spells give their
 *       whole cost then); Tick fires every tick a continuous spell is held, and those give their cost (which Wizardry
 *       charges per second) once per 20 casting ticks. Only wands count (not scrolls, NPCs or commands).</li>
 *   <li>Discovering a spell, by its tier (spellDiscoveryMagic). Each spell is discovered once per player, so this
 *       can't be repeated; discoveries from commands don't count.</li>
 *   <li>Using up an arcane tome (by the tier it unlocks, arcaneTomeMagic) or another wand upgrade (wandUpgradeMagic)
 *       at the arcane workbench. SpellBindEvent fires when Apply is pressed, before anything changes, so the upgrade
 *       slot is remembered then and checked at the end of the player's tick: counted only if the item was used up.</li>
 * </ul>
 * All listen at LOWEST priority and skip cancelled events.
 */
public final class WizardryLearnByDoing {

    // player -> the workbench and its upgrade slot as Apply was pressed, waiting to see if the upgrade got used
    private record Apply(ArcaneWorkbenchMenu menu, ItemStack upgrade, int count) {}
    private static final Map<UUID, Apply> APPLYING = new HashMap<>();

    private WizardryLearnByDoing() {}

    public static void register() {
        WizardryEventBus.getInstance().register(SpellCastEvent.Post.class, WizardryLearnByDoing::onCast, EventPriorityOrder.LOWEST);
        WizardryEventBus.getInstance().register(SpellCastEvent.Tick.class, WizardryLearnByDoing::onCastTick, EventPriorityOrder.LOWEST);
        WizardryEventBus.getInstance().register(DiscoverSpellEvent.class, WizardryLearnByDoing::onDiscover, EventPriorityOrder.LOWEST);
        WizardryEventBus.getInstance().register(SpellBindEvent.class, WizardryLearnByDoing::onApply, EventPriorityOrder.LOWEST);
        MinecraftForge.EVENT_BUS.addListener(WizardryLearnByDoing::onPlayerTick);
        MinecraftForge.EVENT_BUS.addListener(WizardryLearnByDoing::onLogout);
    }

    private static HandlerLearnByDoingConfig rates() {
        return HandlerLearnByDoingConfig.HANDLER.instance();
    }

    // ---------------------------------------------------------------- casting

    /** A cast started: instant spells give magic XP for their full cost. */
    private static void onCast(SpellCastEvent.Post event) {
        Spell spell = event.getSpell();
        if (spell.isInstantCast()) give(event, spell);
    }

    /** A continuous spell is being held: give its per-second cost every 20 ticks. */
    private static void onCastTick(SpellCastEvent.Tick event) {
        Spell spell = event.getSpell();
        if (!spell.isInstantCast() && event.getTicksCasting() > 0 && event.getTicksCasting() % 20 == 0) give(event, spell);
    }

    private static void give(SpellCastEvent event, Spell spell) {
        if (event.isCanceled() || event.getSource() != SpellCastEvent.Sources.WAND) return;
        if (event.getCaster() instanceof ServerPlayer player)
            HandlerLearnByDoing.give(player, HandlerLearnByDoing.MAGIC, spell.getCost() * rates().wandSpellMagic);
    }

    // ---------------------------------------------------------------- discovery

    /** A spell discovered (by casting it, an identification scroll, buying it...), by its tier. */
    private static void onDiscover(DiscoverSpellEvent event) {
        if (event.isCanceled() || event.getSource() == DiscoverSpellEvent.Sources.COMMAND) return;
        if (event.getPlayer() instanceof ServerPlayer player)
            HandlerLearnByDoing.give(player, HandlerLearnByDoing.MAGIC,
                    HandlerLearnByDoingConfig.byTier(rates().spellDiscoveryMagic, tierIndex(event.getSpell().getTier())));
    }

    /** 0 novice, 1 apprentice, 2 advanced, 3 master (compared with Wizardry's own tiers; other tiers by their level). */
    private static int tierIndex(SpellTier tier) {
        if (tier == SpellTiers.NOVICE) return 0;
        if (tier == SpellTiers.APPRENTICE) return 1;
        if (tier == SpellTiers.ADVANCED) return 2;
        if (tier == SpellTiers.MASTER) return 3;
        return tier == null ? 0 : tier.getLevel();
    }

    // ---------------------------------------------------------------- arcane workbench

    /** Apply pressed: remember what's in the upgrade slot (Wizardry applies it right after this event). */
    private static void onApply(SpellBindEvent event) {
        if (event.isCanceled() || !(event.getPlayer() instanceof ServerPlayer player)) return;
        ArcaneWorkbenchMenu menu = event.getMenu();
        ItemStack upgrade = menu.getSlot(ArcaneWorkbenchMenu.UPGRADE_SLOT).getItem();
        if (upgrade.isEmpty()) return;
        APPLYING.put(player.getUUID(), new Apply(menu, upgrade.copy(), upgrade.getCount()));
    }

    /** End of the player's tick: if the remembered upgrade was used up, it was applied to the wand. */
    private static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || APPLYING.isEmpty()) return;
        Apply apply = APPLYING.remove(player.getUUID());
        if (apply == null) return;
        ItemStack now = apply.menu().getSlot(ArcaneWorkbenchMenu.UPGRADE_SLOT).getItem();
        boolean usedUp = now.isEmpty() || !ItemStack.isSameItemSameTags(now, apply.upgrade()) || now.getCount() < apply.count();
        if (!usedUp) return;
        ItemStack upgrade = apply.upgrade();
        if (upgrade.getItem() instanceof ArcaneTomeItem tome)
            HandlerLearnByDoing.give(player, HandlerLearnByDoing.MAGIC,
                    HandlerLearnByDoingConfig.byTier(rates().arcaneTomeMagic, tierIndex(tome.getTier(upgrade))));
        else if (upgrade.getItem() instanceof WandUpgradeItem)
            HandlerLearnByDoing.give(player, HandlerLearnByDoing.MAGIC, rates().wandUpgradeMagic);
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        APPLYING.remove(event.getEntity().getUUID());
    }
}
