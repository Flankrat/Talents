package com.seniors.talents.mixin;

import com.seniors.talents.handler.BrewingXp;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Learn by doing: {@link MixBrewingStandBrew} for BetterNether's brewing stands, which brew with their own code. */
@Pseudo
@Mixin(targets = "org.betterx.betternether.blockentities.BNBrewingStandBlockEntity", remap = false)
public abstract class MixBetterNetherBrewingStandBrew {

    @Inject(method = "craft()V", at = @At("HEAD"))
    private void talents$beforeBrew(CallbackInfo ci) {
        ((BrewingXp.Stand) this).talents$brewingXp().beforeBrew((Container) this);
    }

    @Inject(method = "craft()V", at = @At("RETURN"))
    private void talents$afterBrew(CallbackInfo ci) {
        ((BrewingXp.Stand) this).talents$brewingXp().afterBrew((Container) this);
    }
}
