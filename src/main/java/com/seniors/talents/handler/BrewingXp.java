package com.seniors.talents.handler;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Learn by doing: magic XP for potions, once per bottle a brewing stand really brewed. Each stand has one of these.
 * <p>
 * Forge's PlayerBrewedPotionEvent can't be used: it fires for anything taken out of a potion slot, so putting a water
 * bottle in and taking it out again paid every time. Instead the stand remembers the exact ItemStack objects its brews
 * produced. Whatever else ends up in the slot (a bottle put back, one from a hopper) is another object, so it pays
 * nothing, and the potion itself needs no NBT that would stop it from stacking.
 */
public final class BrewingXp {

    /** A brewing stand that remembers its unpaid bottles (added by MixBrewingStands). */
    public interface Stand {
        BrewingXp talents$brewingXp();
    }

    private static final int BOTTLES = 3;   // slots 0 to 2 hold the bottles
    private static final String UNPAID_TAG = "TalentsUnpaidBottles";

    // the stand in the current click, and its unpaid slots before that click (server thread only)
    private static Stand clicked;
    private static int unpaidBefore;

    // per bottle slot: what the last brew put there, null once paid
    private final ItemStack[] brewed = new ItemStack[BOTTLES];
    // the bottles as they were just before a brew
    private final ItemStack[] beforeBrew = new ItemStack[BOTTLES];

    public void beforeBrew(Container stand) {
        for (int i = 0; i < BOTTLES; i++) beforeBrew[i] = stand.getItem(i);
    }

    /** A brew replaces the stacks it changes; bottles the ingredient did nothing to keep their old stack. */
    public void afterBrew(Container stand) {
        for (int i = 0; i < BOTTLES; i++) {
            ItemStack now = stand.getItem(i);
            if (now != beforeBrew[i]) brewed[i] = now;
            beforeBrew[i] = null;
        }
    }

    /** The slots that still hold an unpaid bottle, one bit each. */
    private int unpaidSlots(Container stand) {
        int slots = 0;
        for (int i = 0; i < BOTTLES; i++) {
            ItemStack now = stand.getItem(i);
            if (now == brewed[i] && !now.isEmpty()) slots |= 1 << i;   // a taken stack can stay behind with count 0
        }
        return slots;
    }

    /** Loading makes new ItemStack objects, so the slots are saved and matched up again in load. */
    public void save(Container stand, CompoundTag tag) {
        int slots = unpaidSlots(stand);
        if (slots != 0) tag.putByte(UNPAID_TAG, (byte) slots);
    }

    public void load(Container stand, CompoundTag tag) {
        int slots = tag.getByte(UNPAID_TAG);
        for (int i = 0; i < BOTTLES; i++) brewed[i] = (slots & 1 << i) != 0 ? stand.getItem(i) : null;
    }

    /** Before a click in a brewing stand: remember which bottles are unpaid. */
    public static void beforeClick(AbstractContainerMenu menu, Player player) {
        if (!(player instanceof ServerPlayer)) return;
        clicked = null;
        if (menu instanceof BrewingStandMenu && menu.getSlot(0).container instanceof Stand stand) {
            clicked = stand;
            unpaidBefore = stand.talents$brewingXp().unpaidSlots((Container) stand);
        }
    }

    /**
     * After it: pay for each unpaid bottle that left its slot. Comparing the slots covers every way to take one
     * (pick up, shift-click, hotbar key, drop, swapping it with the bottle on the cursor).
     */
    public static void afterClick(Player player) {
        if (clicked == null || !(player instanceof ServerPlayer serverPlayer)) return;
        BrewingXp stand = clicked.talents$brewingXp();
        int taken = unpaidBefore & ~stand.unpaidSlots((Container) clicked);
        clicked = null;
        for (int i = 0; i < BOTTLES; i++) {
            if ((taken & 1 << i) == 0) continue;
            stand.brewed[i] = null;   // a swap can bring the same stack object back, so forget it
            HandlerLearnByDoing.give(serverPlayer, HandlerLearnByDoing.MAGIC,
                    HandlerLearnByDoingConfig.HANDLER.instance().brewingMagic);
        }
    }
}
