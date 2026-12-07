package com.seniors.talents.handler;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * /talents_lbd. For every player:
 * <ul>
 *   <li>{@code popups}: switches the action-bar popups that show aptitude XP as it's gained</li>
 * </ul>
 * For balancing (op level 2):
 * <ul>
 *   <li>{@code stats [player] [reset]}: a player's aptitude XP this session, per aptitude and per source</li>
 *   <li>{@code stations}: menu types the stations config doesn't list, to find modded workstations</li>
 *   <li>{@code debug}: toggles a chat line for every aptitude XP gain you get (also shown in creative, where the XP
 *       itself isn't given), so you can see exactly what an action was worth</li>
 *   <li>{@code worth}: what the held item and the mob you look at are worth: lock level, crafting/smithing lock bonus,
 *       as a loot-chest stack, as an ore, and taming the mob</li>
 * </ul>
 */
public final class LearnByDoingCommand {

    private LearnByDoingCommand() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // the root is open to everyone for "popups"; everything else is for balancing and needs op level 2
        java.util.function.Predicate<CommandSourceStack> op = source -> source.hasPermission(2);
        dispatcher.register(Commands.literal("talents_lbd")
                .then(Commands.literal("popups").executes(LearnByDoingCommand::popups))
                .then(Commands.literal("debug").requires(op).executes(LearnByDoingCommand::debug))
                .then(Commands.literal("worth").requires(op).executes(LearnByDoingCommand::worth))
                .then(Commands.literal("stations").requires(op).executes(LearnByDoingCommand::stations))
                .then(Commands.literal("stats").requires(op)
                        .executes(c -> stats(c, c.getSource().getPlayerOrException(), false))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(c -> stats(c, EntityArgument.getPlayer(c, "player"), false))
                                .then(Commands.literal("reset")
                                        .executes(c -> stats(c, EntityArgument.getPlayer(c, "player"), true))))));
    }

    private static int popups(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        boolean on = LearnByDoingFeedback.togglePopups(context.getSource().getPlayerOrException());
        context.getSource().sendSuccess(() -> Component.translatable(on ? "talents.lbd.popups.on" : "talents.lbd.popups.off"), false);
        return 1;
    }

    /** A player's aptitude XP this session, by aptitude and source, biggest first; with reset, clears it after. */
    private static int stats(CommandContext<CommandSourceStack> context, ServerPlayer player, boolean reset) {
        Map<String, Double> stats = LearnByDoingFeedback.stats(player.getUUID());
        say(context, "Learn-by-doing gains this session for " + player.getGameProfile().getName() + ":");
        if (stats.isEmpty()) say(context, "  (none yet)");
        // per-aptitude totals first, then each source
        Map<String, Double> totals = new TreeMap<>();
        stats.forEach((key, xp) -> totals.merge(key.substring(0, key.indexOf(" <- ")), xp, Double::sum));
        totals.forEach((aptitude, xp) -> say(context, String.format("  %s: %.1f", aptitude, xp)));
        stats.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .forEach(e -> say(context, String.format("    %.1f  %s", e.getValue(), e.getKey())));
        if (reset) {
            LearnByDoingFeedback.resetStats(player.getUUID());
            say(context, "Reset.");
        }
        return stats.size();
    }

    /** Menu types no stations entry covers, to check modded workstations against the config. */
    private static int stations(CommandContext<CommandSourceStack> context) {
        HandlerLearnByDoingConfig rates = HandlerLearnByDoingConfig.HANDLER.instance();
        List<String> missing = new ArrayList<>();
        for (ResourceLocation id : ForgeRegistries.MENU_TYPES.getKeys())
            if (rates.stationXp(id.toString()) == 0) missing.add(id.toString());
        Collections.sort(missing);
        say(context, missing.size() + " menu types aren't stations:");
        for (String id : missing) {
            say(context, "  " + id);
            com.mojang.logging.LogUtils.getLogger().info("[talents_lbd stations] {}", id);   // also logged, for copying
        }
        return missing.size();
    }

    private static int debug(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        boolean on = HandlerLearnByDoing.toggleDebug(player);
        context.getSource().sendSuccess(() -> Component.literal("Learn-by-doing debug log " + (on ? "on" : "off")), false);
        return 1;
    }

    private static int worth(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        HandlerLearnByDoingConfig rates = HandlerLearnByDoingConfig.HANDLER.instance();
        ItemStack held = player.getMainHandItem();
        if (!held.isEmpty()) {
            int lock = HandlerLearnByDoing.lockLevel(held);
            say(context, String.format("%s: lock level %d", held.getHoverName().getString(), lock));
            say(context, String.format("  crafted from unlocked parts: +%.2f building", HandlerLearnByDoing.lockBonus(held, 0)));
            say(context, String.format("  in a loot chest: %.2f gathering per stack (before the chest tier)",
                    rates.chestStackGathering + lock * rates.chestLockGathering));
            say(context, String.format("  as an ore (if it's in forge:ores): +%.2f mining", Math.pow(lock, rates.oreLockPower) * rates.oreLockMining));
            HandlerLearnByDoingConfig.UseXp use = rates.useXp(held);
            if (use != null) say(context, String.format("  used up by a right-click: +%.2f %s", use.xp(), use.aptitude()));
            if (HandlerLearnByDoing.foodXp(held.copyWithCount(1)) > 0)
                say(context, String.format("  cooked or crafted: +%.2f farming each", HandlerLearnByDoing.foodXp(held.copyWithCount(1))));
        }
        Entity looked = lookedAt(player);
        if (looked != null)
            say(context, String.format("%s: taming +%.2f farming", looked.getDisplayName().getString(), LearnByDoingTaming.worth(looked)));
        if (held.isEmpty() && looked == null) say(context, "Hold an item or look at a mob");
        return 1;
    }

    // the entity in the crosshair within 20 blocks, or null
    private static Entity lookedAt(ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(20));
        AABB box = player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player.level(), player, eye, end, box, e -> !e.isSpectator());
        return hit == null ? null : hit.getEntity();
    }

    private static void say(CommandContext<CommandSourceStack> context, String text) {
        context.getSource().sendSuccess(() -> Component.literal(text), false);
    }
}
