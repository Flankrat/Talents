package com.seniors.talents.handler;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Learn by doing: building XP for using workstations (anvil, smithing table, grindstone, stonecutter, loom,
 * cartography table, modded forges... listed in talents.learn-by-doing.json5 by menu type).
 * <p>
 * Most stations fire no event when you take their output, so MixAbstractContainerMenu watches the clicked slot
 * instead: before the click, if the menu is a listed station and the slot is an output slot (not the player's
 * inventory, and it won't accept the item it holds), its stack is remembered; if the click took items from it,
 * that counts as one use. Crafting tables use Forge's ItemCraftedEvent instead (in HandlerLearnByDoing).
 */
public final class StationXp {

    // the output slot and its stack before the current click (server thread only)
    private static Slot watched;
    private static ItemStack stackBefore = ItemStack.EMPTY;
    private static int countBefore;
    // highest lock level among the station's input slots before the click, and the lock XP the output adds
    private static int inputLock;
    private static double lockBonus;
    // the output's item and farming XP per item if it's food, remembered before the click
    private static net.minecraft.world.item.Item outputItem;
    private static double foodPerItem;

    private StationXp() {}

    /** Before a click: remember a station's output slot and how much it holds. */
    public static void beforeClick(AbstractContainerMenu menu, int slotId, Player player) {
        watched = null;
        if (!HandlerLearnByDoing.enabled() || !(player instanceof ServerPlayer) || slotId < 0 || slotId >= menu.slots.size()) return;
        if (stationXp(menu) <= 0) return;
        Slot slot = menu.getSlot(slotId);
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || slot.container instanceof Inventory || slot.mayPlace(stack)) return;   // not an output slot
        watched = slot;
        stackBefore = stack;
        countBefore = stack.getCount();
        // highest lock among the station's other (input) slots, for the lock bonus (see HandlerLearnByDoing.lockBonus)
        inputLock = 0;
        for (Slot other : menu.slots) {
            if (other != slot && !(other.container instanceof Inventory))
                inputLock = Math.max(inputLock, HandlerLearnByDoing.lockLevel(other.getItem()));
        }
        // worked out now: once taken, the output stack may be empty (and an empty stack's item is air)
        lockBonus = HandlerLearnByDoing.lockBonus(stack, inputLock);
        outputItem = stack.getItem();
        foodPerItem = HandlerLearnByDoing.foodXp(stack.copyWithCount(1));   // meals from a cooking pot
    }

    /**
     * After the click: if the remembered output was taken, the player used the station. Taken means the slot now
     * holds less, or a different stack: stations like the stonecutter put a fresh output in the moment you take one.
     */
    public static void afterClick(AbstractContainerMenu menu, Player player) {
        Slot slot = watched;
        ItemStack before = stackBefore;
        watched = null;
        stackBefore = ItemStack.EMPTY;
        if (slot == null || !(player instanceof ServerPlayer serverPlayer)) return;
        ItemStack now = slot.getItem();
        if (now != before || now.getCount() < countBefore) {
            String id = menuId(menu);
            HandlerLearnByDoingConfig rates = HandlerLearnByDoingConfig.HANDLER.instance();
            // the station's own XP, plus the lock levels the output gained over its inputs (smithing a netherite sword)
            String aptitude = rates.stationAptitude(id);
            HandlerLearnByDoing.give(serverPlayer, aptitude, rates.stationXp(id) + lockBonus);
            // farming stations: each food item taken pays by how filling it is (a shift-click can take a stack)
            if (HandlerLearnByDoing.FARMING.equals(aptitude) && foodPerItem > 0) {
                int taken = countBefore - (now.is(outputItem) && now == before ? now.getCount() : 0);
                HandlerLearnByDoing.give(serverPlayer, aptitude, Math.max(1, taken) * foodPerItem);
            }
        }
    }

    /** XP for one use of this menu's station, or 0 if it isn't a listed station. */
    private static double stationXp(AbstractContainerMenu menu) {
        String id = menuId(menu);
        return id == null ? 0 : HandlerLearnByDoingConfig.HANDLER.instance().stationXp(id);
    }

    /** The menu type id ("minecraft:smithing"), or null for the player inventory / unregistered menus. */
    private static String menuId(AbstractContainerMenu menu) {
        MenuType<?> type;
        try {
            type = menu.getType();
        } catch (UnsupportedOperationException e) {   // the player inventory has no menu type
            return null;
        }
        ResourceLocation id = ForgeRegistries.MENU_TYPES.getKey(type);
        return id == null ? null : id.toString();
    }
}
