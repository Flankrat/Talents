package com.seniors.talents.mixin;

import com.seniors.talents.handler.LearnByDoingLoot;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Learn by doing: a container's loot table filled for a player -> {@link LearnByDoingLoot}.
 * <p>
 * Every container loot roll ends in LootTable.fill: chests, barrels and other block containers (unpackLootTable),
 * minecart and boat chests (unpackChestVehicleLootTable), and modded containers that use vanilla's loot code. The
 * opening player is the roll's "this entity", so fills without a player (hoppers, explosions, world generation) are
 * skipped and that chest counts later, for whoever opens it. Hooked after the fill, so the container holds everything
 * every mod added. (unpackLootTable itself is no good: filling calls setItem, which calls unpackLootTable again.)
 */
@Mixin(LootTable.class)
public abstract class MixLootTableFill {

    @Inject(method = "fill", at = @At("TAIL"))
    private void talents$filled(Container container, LootParams params, long seed, CallbackInfo ci) {
        if (!(params.getParamOrNull(LootContextParams.THIS_ENTITY) instanceof ServerPlayer player)) return;
        ResourceLocation table = ((LootTable) (Object) this).getLootTableId();
        if (table != null) LearnByDoingLoot.chestOpened(player, table, container);
    }
}
