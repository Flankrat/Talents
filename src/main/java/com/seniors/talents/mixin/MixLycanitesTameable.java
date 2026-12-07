package com.seniors.talents.mixin;

import com.seniors.talents.handler.LearnByDoingTaming;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Learn by doing: Lycanites pets aren't TamableAnimals and Lycanites fires no tame event, so this hooks the moment
 * its tame() (feeding treats) hands the creature to the player. @Pseudo: skipped when Lycanites isn't installed.
 * Summoned minions don't go through tame(), so they never count.
 */
@Pseudo
@Mixin(targets = "com.lycanitesmobs.core.entity.base.TameableCreatureEntity", remap = false)
public abstract class MixLycanitesTameable {

    @Inject(method = "tame", remap = false, require = 0,
            at = @At(value = "INVOKE", shift = At.Shift.AFTER, remap = false,
                    target = "Lcom/lycanitesmobs/core/entity/base/TameableCreatureEntity;setPlayerOwner(Lnet/minecraft/world/entity/player/Player;)V"))
    private void talents$tamed(Player player, CallbackInfoReturnable<Boolean> cir) {
        LearnByDoingTaming.lycanitesTamed((Entity) (Object) this, player);
    }
}
