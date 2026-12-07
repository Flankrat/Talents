package com.seniors.talents.handler;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Learn by doing: remembers which blocks players placed, so placing a block and breaking it again can't be farmed.
 * <p>
 * Breaking a block a player placed pays no mining or gathering (crops still pay farming: replanting is real farming),
 * and placing a block where a placed block was broken within placedBlockCooldownTicks pays no building. Without this a
 * player could stand still placing and breaking one log for building and gathering XP forever. Blocks fluids make
 * (stone and basalt generators) count as placed too, and the marks move with blocks pistons push or pull.
 * <p>
 * Positions are kept per chunk and saved in the chunk's own data (key "talents:placed"), so they survive restarts and
 * cost nothing for chunks that aren't loaded. Recent breaks only live in memory: losing them on a restart just means
 * one extra placement pays.
 */
public final class LearnByDoingPlaced {

    private LearnByDoingPlaced() {}

    private static final String KEY = "talents:placed";

    // dimension -> chunk (ChunkPos.toLong) -> placed block positions (BlockPos.asLong) in that chunk
    private static final Map<ResourceKey<Level>, Map<Long, LongOpenHashSet>> PLACED = new ConcurrentHashMap<>();
    // dimension -> position -> game time a placed block there was broken
    private static final Map<ResourceKey<Level>, Long2LongOpenHashMap> BROKEN = new ConcurrentHashMap<>();
    // chunks that unloaded this tick: dropped at the tick's end, after vanilla has saved them
    private static final Set<Map.Entry<ResourceKey<Level>, Long>> UNLOADED = ConcurrentHashMap.newKeySet();

    private static Map<Long, LongOpenHashSet> chunks(Level level) {
        return PLACED.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>());
    }

    private static long chunkKey(BlockPos pos) {
        return ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
    }

    /**
     * A player placed a block here: remembers it. Returns false when a placed block was broken here within
     * placedBlockCooldownTicks (no building XP for putting it back).
     */
    public static boolean placed(Level level, BlockPos pos) {
        mark(level, pos);
        Long2LongOpenHashMap broken = BROKEN.get(level.dimension());
        if (broken == null) return true;
        synchronized (broken) {
            long at = broken.getOrDefault(pos.asLong(), Long.MIN_VALUE);
            return at == Long.MIN_VALUE || level.getGameTime() - at > HandlerLearnByDoingConfig.HANDLER.instance().placedBlockCooldownTicks;
        }
    }

    /** A block here was broken: forgets it and returns whether a player had placed it. */
    public static boolean broken(Level level, BlockPos pos) {
        boolean was = unmark(level, pos);
        if (was) {
            Long2LongOpenHashMap broken = BROKEN.computeIfAbsent(level.dimension(), k -> new Long2LongOpenHashMap());
            synchronized (broken) { broken.put(pos.asLong(), level.getGameTime()); }
        }
        return was;
    }

    private static void mark(Level level, BlockPos pos) {
        LongOpenHashSet set = chunks(level).computeIfAbsent(chunkKey(pos), k -> new LongOpenHashSet());
        synchronized (set) { set.add(pos.asLong()); }
    }

    private static boolean unmark(Level level, BlockPos pos) {
        LongOpenHashSet set = chunks(level).get(chunkKey(pos));
        if (set == null) return false;
        synchronized (set) { return set.remove(pos.asLong()); }
    }

    /**
     * A fluid made a block (lava meeting water: stone, cobblestone, obsidian; lava on soul soil by blue ice: basalt):
     * treated as placed, so stone and basalt generators can't be mined for endless mining XP.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFluidPlace(BlockEvent.FluidPlaceBlockEvent event) {
        if (!event.isCanceled() && level(event.getLevel()) instanceof ServerLevel level) mark(level, event.getPos());
    }

    /**
     * A piston is about to move blocks: placed marks move with their blocks (else pushing generator stone out of the
     * way, as most generators do, would make it "natural"), and blocks it breaks are forgotten. Pistons only move
     * anything when extending, or retracting a sticky piston.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPiston(PistonEvent.Pre event) {
        if (event.isCanceled() || !(level(event.getLevel()) instanceof ServerLevel level)) return;
        boolean extend = event.getPistonMoveType().isExtend;
        if (!extend && !event.getState().is(Blocks.STICKY_PISTON)) return;
        PistonStructureResolver structure = event.getStructureHelper();
        if (structure == null || !structure.resolve()) return;   // the piston won't move anything
        for (BlockPos pos : structure.getToDestroy()) unmark(level, pos);
        List<BlockPos> moved = new ArrayList<>();
        for (BlockPos pos : structure.getToPush()) if (unmark(level, pos)) moved.add(pos);
        for (BlockPos pos : moved) mark(level, pos.relative(structure.getPushDirection()));
    }

    /** Whether a player placed the block here (for the GameTest). */
    public static boolean isPlaced(Level level, BlockPos pos) {
        LongOpenHashSet set = chunks(level).get(chunkKey(pos));
        if (set == null) return false;
        synchronized (set) { return set.contains(pos.asLong()); }
    }

    /** Chunk loaded: read its placed blocks back. */
    @SubscribeEvent
    public static void onChunkLoad(ChunkDataEvent.Load event) {
        if (!(level(event.getLevel()) instanceof ServerLevel level)) return;
        long key = event.getChunk().getPos().toLong();
        UNLOADED.remove(Map.entry(level.dimension(), key));
        if (!event.getData().contains(KEY, Tag.TAG_LONG_ARRAY)) return;
        chunks(level).put(key, new LongOpenHashSet(event.getData().getLongArray(KEY)));
    }

    /** Chunk saved: write its placed blocks into the chunk's data. */
    @SubscribeEvent
    public static void onChunkSave(ChunkDataEvent.Save event) {
        if (!(level(event.getLevel()) instanceof ServerLevel level)) return;
        LongOpenHashSet set = chunks(level).get(event.getChunk().getPos().toLong());
        if (set == null) return;
        CompoundTag data = event.getData();
        synchronized (set) { if (!set.isEmpty()) data.putLongArray(KEY, set.toLongArray()); }
    }

    /** Chunk unloaded: forget it at the end of the tick (Forge posts this just before vanilla saves the chunk). */
    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (level(event.getLevel()) instanceof ServerLevel level)
            UNLOADED.add(Map.entry(level.dimension(), event.getChunk().getPos().toLong()));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (Map.Entry<ResourceKey<Level>, Long> chunk : UNLOADED) {
            Map<Long, LongOpenHashSet> chunks = PLACED.get(chunk.getKey());
            if (chunks != null) chunks.remove(chunk.getValue());
        }
        UNLOADED.clear();
        // every minute, drop breaks older than the cooldown so the map doesn't grow forever
        if (event.getServer().getTickCount() % 1200 != 0) return;
        int cooldown = HandlerLearnByDoingConfig.HANDLER.instance().placedBlockCooldownTicks;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            Long2LongOpenHashMap broken = BROKEN.get(level.dimension());
            if (broken == null) continue;
            long now = level.getGameTime();
            synchronized (broken) { broken.values().removeIf(at -> now - at > cooldown); }
        }
    }

    private static Level level(LevelAccessor accessor) {
        return accessor instanceof Level level ? level : null;
    }
}
