package com.seniors.talents.mixin;

import com.seniors.talents.handler.BrewingXp;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Learn by doing: tells {@link BrewingXp} when a brewing stand finishes a brew. Hooked around the call to doBrew
 * because doBrew only gets the item list, not the stand.
 */
@Mixin(BrewingStandBlockEntity.class)
public abstract class MixBrewingStandBrew {

    private static final String DO_BREW = "Lnet/minecraft/world/level/block/entity/BrewingStandBlockEntity;doBrew(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/NonNullList;)V";

    @Inject(method = "serverTick", at = @At(value = "INVOKE", target = DO_BREW))
    private static void talents$beforeBrew(Level level, BlockPos pos, BlockState state, BrewingStandBlockEntity stand, CallbackInfo ci) {
        ((BrewingXp.Stand) stand).talents$brewingXp().beforeBrew(stand);
    }

    @Inject(method = "serverTick", at = @At(value = "INVOKE", target = DO_BREW, shift = At.Shift.AFTER))
    private static void talents$afterBrew(Level level, BlockPos pos, BlockState state, BrewingStandBlockEntity stand, CallbackInfo ci) {
        ((BrewingXp.Stand) stand).talents$brewingXp().afterBrew(stand);
    }
}
