package com.seniors.talents.handler;

import com.seniors.talents.Talents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.lang.reflect.Method;

/**
 * Learn by doing: pets growing up -> farming, for the owner.
 * <ul>
 *   <li>Ice and Fire dragons reaching a new stage (dragonStageFarming, by stage 1 to 5)</li>
 *   <li>Lycanites Mobs pets reaching a new level (petLevelFarming x the level reached); minions and temporary summons
 *       don't count</li>
 * </ul>
 * Neither mod fires an event for this, so each tamed one is checked every {@link #EVERY} ticks. The highest stage or
 * level already counted is kept in the pet's persistent data; the first check only records it (no XP for growth
 * that happened before this, e.g. pets from before the update), so each stage or level pays once and only goes up.
 * The mods' classes and getters are looked up by name, so Talents doesn't depend on them.
 */
public final class LearnByDoingGrowth {

    private static final int EVERY = 100;
    private static final String DRAGON_STAGE = "talents_dragon_stage", PET_LEVEL = "talents_pet_level";

    // looked up once; null when the mod isn't installed
    private static boolean looked;
    private static Class<?> dragonClass, lycanitesClass;
    private static Method dragonStage, petLevel, petTamed, petMinion, petTemporary, petOwner;

    private LearnByDoingGrowth() {}

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.tickCount % EVERY != 0 || entity.level().isClientSide || !HandlerLearnByDoing.enabled()) return;
        check(entity);
    }

    /** Checks one entity for new growth now (also used by the pack GameTest). */
    public static void check(LivingEntity entity) {
        lookUp();
        try {
            if (dragonClass != null && dragonClass.isInstance(entity)) checkDragon(entity);
            else if (lycanitesClass != null && lycanitesClass.isInstance(entity)) checkPet(entity);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Talents.getLOGGER().debug("Learn by doing: couldn't read {}'s growth", entity, e);
        }
    }

    private static void checkDragon(LivingEntity dragon) throws ReflectiveOperationException {
        if (!(dragon instanceof OwnableEntity pet) || !(pet.getOwner() instanceof ServerPlayer owner)) return;
        int stage = (Integer) dragonStage.invoke(dragon);
        int seen = counted(dragon, DRAGON_STAGE, stage);
        HandlerLearnByDoingConfig rates = HandlerLearnByDoingConfig.HANDLER.instance();
        double xp = 0;
        for (int s = seen + 1; s <= stage; s++) xp += HandlerLearnByDoingConfig.byTier(rates.dragonStageFarming, s - 1);
        HandlerLearnByDoing.give(owner, HandlerLearnByDoing.FARMING, xp);
    }

    private static void checkPet(LivingEntity pet) throws ReflectiveOperationException {
        if (!(Boolean) petTamed.invoke(pet) || (Boolean) petMinion.invoke(pet) || (Boolean) petTemporary.invoke(pet)) return;
        if (!(petOwner.invoke(pet) instanceof Player player) || !(player instanceof ServerPlayer owner)) return;
        int level = (Integer) petLevel.invoke(pet);
        int seen = counted(pet, PET_LEVEL, level);
        double xp = 0;
        for (int l = seen + 1; l <= level; l++) xp += l * HandlerLearnByDoingConfig.HANDLER.instance().petLevelFarming;
        HandlerLearnByDoing.give(owner, HandlerLearnByDoing.FARMING, xp);
    }

    /**
     * The highest value already counted for this pet, saving {@code now} as the new one. The first time a pet is seen
     * there is nothing stored, so it returns {@code now} (nothing to pay) and only records it.
     */
    private static int counted(LivingEntity pet, String key, int now) {
        CompoundTag data = pet.getPersistentData();
        int seen = data.contains(key) ? data.getInt(key) : now;
        if (now > seen || !data.contains(key)) data.putInt(key, Math.max(now, seen));
        return seen;
    }

    private static void lookUp() {
        if (looked) return;
        looked = true;
        try {
            Class<?> c = Class.forName("com.github.alexthe666.iceandfire.entity.EntityDragonBase");
            dragonStage = c.getMethod("getDragonStage");
            dragonClass = c;
        } catch (ReflectiveOperationException | LinkageError e) {
            dragonClass = null;   // Ice and Fire isn't installed
        }
        try {
            Class<?> c = Class.forName("com.lycanitesmobs.core.entity.base.TameableCreatureEntity");
            petLevel = c.getMethod("getMobLevel");
            petTamed = c.getMethod("isTamed");
            petMinion = c.getMethod("isMinion");
            petTemporary = c.getMethod("isTemporary");
            petOwner = c.getMethod("getPlayerOwner");
            lycanitesClass = c;
        } catch (ReflectiveOperationException | LinkageError e) {
            lycanitesClass = null;   // Lycanites isn't installed
        }
    }
}
