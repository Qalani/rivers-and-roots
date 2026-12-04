package dev.riversandroots;

import dev.riversandroots.ecology.RiverWildlifePolicy;
import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronPopulation;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.entity.WhiteTailedEagleEntity;
import dev.riversandroots.watershed.HabitatSnapshot;
import dev.riversandroots.watershed.WatershedManager;
import java.util.List;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.passive.FishEntity;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameRules;

/** Smoothly quality-scaled, locally capped spawning that supplements vanilla's own populations. */
public final class RiverWildlife {
    private RiverWildlife() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(RiverWildlife::tick);
    }

    private static void tick(ServerWorld world) {
        var config = RiversAndRoots.CONFIG;
        if (!config.thrivingWildlifeEnabled
                || world.getTime() % config.wildlifePulseIntervalTicks != 0
                || !world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)) return;
        List<ServerPlayerEntity> players = world.getPlayers(player -> !player.isSpectator());
        if (players.isEmpty()) return;
        // One player per world per pulse: busy servers do not multiply the scan/spawn budget.
        int index = (int) ((world.getTime() / config.wildlifePulseIntervalTicks) % players.size());
        BlockPos origin = players.get(index).getBlockPos();
        int ox = (world.random.nextInt(3) - 1) * 16;
        int oz = (world.random.nextInt(3) - 1) * 16;
        BlockPos candidate = origin.add(ox, 0, oz);
        if (!world.isChunkLoaded(candidate)) return;
        var habitat = WatershedManager.inspect(world, candidate);
        if (!habitat.assessed()
                || !habitat.applicable()
                || habitat.isStale(world.getTime(), WatershedManager.settings().rescanIntervalTicks() * 2)
                || habitat.representativeWater() == Long.MIN_VALUE) return;
        BlockPos water = BlockPos.fromLong(habitat.representativeWater());
        if (!world.isChunkLoaded(water)
                || !world.getFluidState(water).isIn(FluidTags.WATER)
                || world.getBiome(water).isIn(BiomeTags.IS_OCEAN)) return;
        Box area = new Box(water).expand(24, 8, 24);
        int fishCount = world.getEntitiesByClass(FishEntity.class, area, entity -> entity.isAlive())
                .size();
        replenishFish(world, water, habitat, world.random.nextDouble());
        // Use the existing bounded wildlife pulse: planted corridors can bring voles
        // to an old save without extra world scans or regenerated terrain.
        if (config.waterVolesEnabled && world.random.nextInt(3) == 0)
            dev.riversandroots.vole.WaterVoleContent.replenish(world, water);
        if (world.isDay() && world.random.nextInt(4) == 0) WhiteTailedEagleEntity.arrive(world, water);
        if (fishCount >= 3
                && world.isDay()
                && world.random.nextDouble() < RiverWildlifePolicy.heronInterest(habitat.score())
                && world.getEntitiesByClass(HeronEntity.class, area.expand(12, 4, 12), entity -> entity.isAlive())
                                .size()
                        < config.maxNearbyHerons) {
            BlockPos shore = findShallows(world, water);
            if (shore != null && HeronPopulation.canAdd(world, shore)) {
                var heron = ModEntities.HERON.create(world);
                if (heron != null) {
                    heron.refreshPositionAndAngles(
                            shore.getX() + 0.5, shore.getY(), shore.getZ() + 0.5, world.random.nextFloat() * 360, 0);
                    if (world.isSpaceEmpty(heron)) {
                        heron.initialize(world, world.getLocalDifficulty(shore), SpawnReason.NATURAL, null);
                        world.spawnEntity(heron);
                    }
                }
            }
        }
    }

    /** One real replenishment attempt, shared by the world pulse and the required integration test. */
    static int replenishFish(ServerWorld world, BlockPos water, HabitatSnapshot habitat, double roll) {
        var config = RiversAndRoots.CONFIG;
        if (!config.thrivingWildlifeEnabled
                || !world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)
                || !habitat.assessed()
                || !habitat.applicable()
                || habitat.isStale(world.getTime(), WatershedManager.settings().rescanIntervalTicks() * 2)
                || !world.isChunkLoaded(water)
                || !world.getFluidState(water).isIn(FluidTags.WATER)
                || world.getBiome(water).isIn(BiomeTags.IS_OCEAN)
                || !Double.isFinite(roll)
                || roll < 0
                || roll >= RiverWildlifePolicy.replenishmentChance(habitat.score())) return 0;
        Box area = new Box(water).expand(24, 8, 24);
        int population = world.getEntitiesByClass(FishEntity.class, area, entity -> entity.isAlive())
                .size();
        int school = RiverWildlifePolicy.schoolSize(habitat.score(), population, config.maxNearbyFish), spawned = 0;
        for (int member = 0; member < school; member++) {
            BlockPos spawn = findFishWater(world, water);
            if (spawn == null || world.getBiome(spawn).isIn(BiomeTags.IS_OCEAN)) continue;
            var fish = EntityType.SALMON.create(world);
            if (fish == null) continue;
            fish.refreshPositionAndAngles(
                    spawn.getX() + .5, spawn.getY() + .2, spawn.getZ() + .5, world.random.nextFloat() * 360, 0);
            if (!world.isSpaceEmpty(fish)) continue;
            fish.initialize(world, world.getLocalDifficulty(spawn), SpawnReason.NATURAL, null);
            if (world.spawnEntity(fish)) spawned++;
        }
        return spawned;
    }

    private static BlockPos findFishWater(ServerWorld world, BlockPos origin) {
        for (int attempt = 0; attempt < 12; attempt++) {
            BlockPos pos =
                    origin.add(world.random.nextInt(7) - 3, -world.random.nextInt(2), world.random.nextInt(7) - 3);
            if (world.isChunkLoaded(pos)
                    && world.getFluidState(pos).isIn(FluidTags.WATER)
                    && world.getFluidState(pos.up()).isIn(FluidTags.WATER)) return pos;
        }
        return null;
    }

    private static BlockPos findShallows(ServerWorld world, BlockPos origin) {
        for (int attempt = 0; attempt < 24; attempt++) {
            BlockPos pos = origin.add(world.random.nextInt(17) - 8, 0, world.random.nextInt(17) - 8);
            if (!world.isChunkLoaded(pos)) continue;
            if (world.getFluidState(pos).isIn(FluidTags.WATER)
                    && world.getBlockState(pos.down()).isSolidBlock(world, pos.down())
                    && world.getBlockState(pos.up()).isAir()
                    && world.getBlockState(pos.up(2)).isAir()) return pos;
        }
        return null;
    }
}
