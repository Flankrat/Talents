package com.seniors.talents.handler;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.AnimalTameEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Learn by doing: taming an animal -> farming, by its max health (tameHealthFarming each, at most tameMaxFarming) or a
 * fixed amount from tameOverrides (Ice and Fire dragons). Each animal counts once ({@link #TAMED} on it).
 * <p>
 * Mods tame in different ways, so three paths feed one queue:
 * <ul>
 *   <li>Forge's AnimalTameEvent: vanilla wolves, cats, parrots, horses, llamas, and mods that fire it</li>
 *   <li>a TamableAnimal getting its first owner (MixTamableAnimal): mods that set the owner without the event, like
 *       Ice and Fire's dragon eggs hatching. Owners read back from a save don't count (MixEntityLoad, {@link #beginLoad})</li>
 *   <li>Lycanites' tame() with treats (MixLycanitesTameable; Lycanites pets aren't TamableAnimals)</li>
 * </ul>
 * The queue is handled at the end of the server tick, when the animal is in the world with its tamed max health, and
 * after BabyEntitySpawnEvent has marked bred babies (a wolf puppy gets its owner while it's being made; that's
 * breeding, already counted, not taming).
 */
public final class LearnByDoingTaming {

    // persistent-data key on an animal that has already counted as tamed
    public static final String TAMED = "talents_tamed";

    // the tamer when the path knows them (event, Lycanites), else looked up by the owner UUID
    private record Pending(Entity animal, UUID owner, ServerPlayer tamer) {}

    private static final List<Pending> PENDING = new ArrayList<>();
    // > 0 while a TamableAnimal reads its save data, where it sets the owner it already had
    private static int loading;

    private LearnByDoingTaming() {}

    /** MixEntityLoad: an entity is reading its save (or a summon's NBT), so owners set now aren't new tames. */
    public static void beginLoad() {
        loading++;
    }

    public static void endLoad() {
        loading = Math.max(0, loading - 1);
    }

    /** MixTamableAnimal: a TamableAnimal with no owner got one. */
    public static void ownerSet(Entity animal, UUID owner) {
        queue(animal, owner, null);
    }

    /** MixLycanitesTameable: a Lycanites creature was just tamed by this player. */
    public static void lycanitesTamed(Entity animal, Player player) {
        queue(animal, player.getUUID(), player instanceof ServerPlayer serverPlayer ? serverPlayer : null);
    }

    /** Forge's tame event (vanilla and many mods). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTame(AnimalTameEvent event) {
        Player tamer = event.getTamer();
        if (!event.isCanceled()) queue(event.getAnimal(), tamer.getUUID(), tamer instanceof ServerPlayer serverPlayer ? serverPlayer : null);
    }

    private static void queue(Entity animal, UUID owner, ServerPlayer tamer) {
        if (loading == 0 && owner != null && !animal.level().isClientSide && HandlerLearnByDoing.enabled())
            PENDING.add(new Pending(animal, owner, tamer));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        loading = 0;   // safety: a save that threw halfway would otherwise leave this set
        if (PENDING.isEmpty()) return;
        List<Pending> now = new ArrayList<>(PENDING);
        PENDING.clear();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        for (Pending pending : now) reward(server, pending);
    }

    private static void reward(MinecraftServer server, Pending pending) {
        Entity animal = pending.animal();
        var data = animal.getPersistentData();
        // gone again, counted already, or a bred baby (breeding gave its own XP)
        if (animal.isRemoved() || data.getBoolean(TAMED) || data.getBoolean(HandlerLearnByDoing.BRED)) return;
        // the tamer, else the owner: in the animal's world first (where they hatched or tamed it), then anywhere
        ServerPlayer player = pending.tamer();
        if (player == null && animal.level().getPlayerByUUID(pending.owner()) instanceof ServerPlayer near) player = near;
        if (player == null) player = server.getPlayerList().getPlayer(pending.owner());
        if (player == null || player.isRemoved()) return;
        data.putBoolean(TAMED, true);
        HandlerLearnByDoing.give(player, HandlerLearnByDoing.FARMING, worth(animal));
    }

    /** Farming XP for taming this animal (also used by /talents_lbd worth). */
    public static double worth(Entity animal) {
        HandlerLearnByDoingConfig rates = HandlerLearnByDoingConfig.HANDLER.instance();
        ResourceLocation type = ForgeRegistries.ENTITY_TYPES.getKey(animal.getType());
        Double fixed = type == null ? null : rates.tameOverride(type.toString());
        if (fixed != null) return fixed;
        float health = animal instanceof LivingEntity living ? living.getMaxHealth() : 0;
        return Math.min(health * rates.tameHealthFarming, rates.tameMaxFarming);
    }
}
