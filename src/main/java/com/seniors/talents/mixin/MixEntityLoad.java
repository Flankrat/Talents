package com.seniors.talents.mixin;

import com.seniors.talents.handler.LearnByDoingTaming;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Learn by doing: marks the time an entity spends reading its save (chunk loads, /summon with NBT, spawn eggs with
 * data), so a pet setting the owner it already had isn't counted as a new tame by {@link LearnByDoingTaming}.
 * Entity.load is the one entry point every entity's save data goes through, whatever its own readAdditionalSaveData does.
 */
@Mixin(Entity.class)
public abstract class MixEntityLoad {

    @Inject(method = "load", at = @At("HEAD"))
    private void talents$loadStart(CompoundTag tag, CallbackInfo ci) {
        LearnByDoingTaming.beginLoad();
    }

    @Inject(method = "load", at = @At("RETURN"))
    private void talents$loadEnd(CompoundTag tag, CallbackInfo ci) {
        LearnByDoingTaming.endLoad();
    }
}
