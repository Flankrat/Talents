package com.seniors.talents.client;

import com.seniors.talents.handler.HandlerCommonConfig;
import com.seniors.talents.handler.HandlerLearnByDoing;
import com.seniors.talents.handler.HandlerLearnByDoingConfig;
import com.seniors.talents.network.packet.client.LearnByDoingConfigSyncCP;
import com.seniors.talents.registry.RegistryAptitudes;
import com.seniors.talents.registry.aptitude.Aptitude;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Learn by doing: item tooltips say what an item is worth in aptitude XP, using the server's rates
 * ({@link LearnByDoingConfigSyncCP}). Shown while Shift is held; otherwise one hint line, and only on items worth
 * something:
 * <ul>
 *   <li>ores with a lock level: mining XP for mining one (without silk touch)</li>
 *   <li>items in useItems (chest upgrades, socket gems...): XP for using one up</li>
 *   <li>food: farming XP for cooking or crafting one</li>
 *   <li>gear with a lock level: the most building XP crafting it can give (from unlocked parts)</li>
 * </ul>
 */
public class LearnByDoingTooltips {

    @SubscribeEvent(priority = EventPriority.LOW)
    public void onTooltip(ItemTooltipEvent event) {
        if (!HandlerCommonConfig.HANDLER.instance().learnByDoing) return;
        List<Component> lines = lines(event.getItemStack());
        if (lines.isEmpty()) return;
        if (Screen.hasShiftDown()) event.getToolTip().addAll(lines);
        else event.getToolTip().add(Component.translatable("talents.lbd.tooltip.hint").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** The XP lines for this item (empty if it's worth nothing). */
    private static List<Component> lines(ItemStack stack) {
        List<Component> lines = new ArrayList<>();
        if (stack.isEmpty()) return lines;
        HandlerLearnByDoingConfig rates = LearnByDoingConfigSyncCP.current();
        int lock = HandlerLearnByDoing.lockLevel(stack);
        if (lock > 0 && stack.is(Tags.Items.ORES))
            add(lines, "ore", Math.pow(lock, rates.oreLockPower) * rates.oreLockMining + rates.stoneMining, HandlerLearnByDoing.MINING, rates);
        HandlerLearnByDoingConfig.UseXp use = rates.useXp(stack);
        if (use != null) add(lines, "use", use.xp(), use.aptitude(), rates);
        FoodProperties food = stack.getFoodProperties(null);
        if (food != null) add(lines, "food", food.getNutrition() * rates.cookFoodFarming, HandlerLearnByDoing.FARMING, rates);
        if (lock > 0 && !stack.isStackable())
            add(lines, "craft", rates.craftBuilding + lock * rates.craftLockBuilding, HandlerLearnByDoing.BUILDING, rates);
        return lines;
    }

    // one gray line: "<what>: +<xp> <aptitude>", with the server's overall scale applied
    private static void add(List<Component> lines, String what, double xp, String aptitude, HandlerLearnByDoingConfig rates) {
        double shown = xp * rates.scale;
        if (shown <= 0) return;
        Aptitude registered = RegistryAptitudes.getAptitude(aptitude);
        Component name = registered == null ? Component.literal(aptitude) : Component.translatable(registered.getKey());
        lines.add(Component.translatable("talents.lbd.tooltip." + what, format(shown), name).withStyle(ChatFormatting.GRAY));
    }

    // 2 decimals at most, no trailing zeros: 0.15, 1.5, 12
    private static String format(double value) {
        String text = String.format(java.util.Locale.ROOT, "%.2f", value);
        return text.replaceAll("\\.?0+$", "");
    }
}
