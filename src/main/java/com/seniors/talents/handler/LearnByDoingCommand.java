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

import java.util.List;

/**
 * /talents_lbd (op level 2), for balancing learn by doing:
 * <ul>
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
        dispatcher.register(Commands.literal("talents_lbd").requires(source -> source.hasPermission(2))
                .then(Commands.literal("debug").executes(LearnByDoingCommand::debug))
                .then(Commands.literal("worth").executes(LearnByDoingCommand::worth)));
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
