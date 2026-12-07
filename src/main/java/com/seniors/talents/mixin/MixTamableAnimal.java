package com.seniors.talents.mixin;

import com.seniors.talents.handler.LearnByDoingTaming;
import net.minecraft.world.entity.TamableAnimal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Learn by doing: tells {@link LearnByDoingTaming} when a TamableAnimal gets its first owner. Catches mods that tame
 * without Forge's AnimalTameEvent (Ice and Fire's dragon eggs set the hatchling's owner directly). Loading a save also
 * sets the owner; MixEntityLoad fences that off. Does nothing when learn by doing is off.
 */
@Mixin(TamableAnimal.class)
public abstract class MixTamableAnimal {

    @Shadow @Nullable public abstract UUID getOwnerUUID();

    @Inject(method = "setOwnerUUID", at = @At("HEAD"))
    private void talents$firstOwner(@Nullable UUID owner, CallbackInfo ci) {
        if (owner != null && getOwnerUUID() == null) LearnByDoingTaming.ownerSet((TamableAnimal) (Object) this, owner);
    }
}
