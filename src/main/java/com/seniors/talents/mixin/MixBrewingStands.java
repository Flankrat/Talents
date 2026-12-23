package com.seniors.talents.mixin;

import com.seniors.talents.handler.BrewingXp;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Learn by doing: gives brewing stands a {@link BrewingXp} that remembers their unpaid bottles, saved with the block.
 * BetterNether's stands have their own block entity but open the vanilla menu, so they need it too
 * ({@code @Pseudo}: BetterNether may not be installed).
 */
@Pseudo
@Mixin(value = BrewingStandBlockEntity.class, targets = "org.betterx.betternether.blockentities.BNBrewingStandBlockEntity")
public abstract class MixBrewingStands implements BrewingXp.Stand {

    @Unique
    private final BrewingXp talents$brewingXp = new BrewingXp();

    @Override
    public BrewingXp talents$brewingXp() {
        return talents$brewingXp;
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void talents$saveUnpaidBottles(CompoundTag tag, CallbackInfo ci) {
        talents$brewingXp.save((Container) this, tag);
    }

    @Inject(method = "load", at = @At("TAIL"))
    private void talents$loadUnpaidBottles(CompoundTag tag, CallbackInfo ci) {
        talents$brewingXp.load((Container) this, tag);
    }
}
