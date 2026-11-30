package dev.riversandroots.worldgen;

import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.block.ReedBedBlock;
import dev.riversandroots.content.WetlandContent;
import dev.riversandroots.content.WetlandPlantBlock;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.ecology.RiverForm;
import dev.riversandroots.ecology.RiverLandscape;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PillarBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.util.FeatureContext;

/** Coherent natural habitat conditions; every score change is visible in generated blocks. */
public final class RiverHabitatFeature extends Feature<DefaultFeatureConfig> {
    public RiverHabitatFeature() {
        super(DefaultFeatureConfig.CODEC);
    }

    @Override
    public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
        var world = context.getWorld();
        var server = world.toServerWorld();
        if (!(world instanceof ChunkRegion) || server.getRegistryKey() != World.OVERWORLD) return false;
        ChunkPos bounds = new ChunkPos(context.getOrigin());
        var chunk = world.getChunk(bounds.x, bounds.z);
        if (!(chunk instanceof ProtoChunk)
                || chunk instanceof WrapperProtoChunk
                || chunk.hasBelowZeroRetrogen()
                || chunk.hasStructureReferences()) return false;
        int waterY = world.getSeaLevel() - 1, placed = 0;
        long seed = world.getSeed();
        var noise = RiverEcology.generationNoise(server, context.getGenerator(), seed);
        java.util.Map<Long, RiverForm> forms = new java.util.HashMap<>();
        for (int x = bounds.getStartX(); x < bounds.getStartX() + 16; x++)
            for (int z = bounds.getStartZ(); z < bounds.getStartZ() + 16; z++) {
                BlockPos near = new BlockPos(x, waterY, z);
                var biome = world.getBiome(near);
                boolean river = biome.isIn(BiomeTags.IS_RIVER)
                        || biome.matchesKey(BiomeKeys.SWAMP)
                        || biome.matchesKey(BiomeKeys.MANGROVE_SWAMP);
                // Bank strips just outside the river biome remain part of its habitat.
                boolean adjacentWater = false;
                for (int dx = -3; dx <= 3 && !adjacentWater; dx++)
                    for (int dz = -3; dz <= 3; dz++) {
                        if (dx * dx + dz * dz > 9) continue;
                        BlockPos q = near.add(dx, 0, dz);
                        if (!world.isValidForSetBlock(q)) continue;
                        if (world.getFluidState(q).isIn(FluidTags.WATER)) {
                            adjacentWater = true;
                            break;
                        }
                    }
                if (!river && !adjacentWater) continue;
                RiverForm form = forms.computeIfAbsent(
                        RiverEcology.formKey(near),
                        ignored -> RiverEcology.form(seed, near, context.getGenerator(), noise));
                double health = RiverLandscape.planting(seed, x, z),
                        density = health * Math.min(1.15, form.greeneryTarget() / .65);
                double draw = RiverLandscape.unit(seed ^ 0x681a2d4ac85bL, x, z),
                        choice = RiverLandscape.unit(seed ^ 0x12a8b7d31eL, x, z);
                BlockState surface = world.getBlockState(near);
                if (surface.getFluidState().isIn(FluidTags.WATER)
                        && world.getBlockState(near.up()).isAir()) {
                    int depth = 0;
                    for (int d = 0; d < 8; d++) {
                        if (!world.getFluidState(near.down(d)).isIn(FluidTags.WATER)) break;
                        depth++;
                    }
                    if (draw < density * .27 && depth > 0) {
                        if (depth == 1
                                && choice < .09
                                && form != RiverForm.COLD
                                && world.getBlockState(near.up()).isAir()) {
                            BlockState lower =
                                    ModBlocks.REED_BED.getDefaultState().with(ReedBedBlock.WATERLOGGED, true);
                            if (lower.canPlaceAt(world, near)) {
                                world.setBlockState(near, lower, Block.NOTIFY_LISTENERS);
                                world.setBlockState(
                                        near.up(),
                                        ModBlocks.REED_BED
                                                .getDefaultState()
                                                .with(ReedBedBlock.HALF, DoubleBlockHalf.UPPER),
                                        Block.NOTIFY_LISTENERS);
                                placed++;
                            }
                        } else if (depth == 1 && choice < .25 && form != RiverForm.COLD) {
                            BlockState plant = (choice < .12 ? WetlandContent.RUSHES : WetlandContent.MARSH_IRIS)
                                    .getDefaultState()
                                    .with(WetlandPlantBlock.WATERLOGGED, true);
                            if (plant.canPlaceAt(world, near)) {
                                world.setBlockState(near, plant, Block.NOTIFY_LISTENERS);
                                placed++;
                            }
                        } else {
                            BlockPos bed = near.down(Math.max(0, depth - 1));
                            BlockState seagrass = Blocks.SEAGRASS.getDefaultState();
                            if (seagrass.canPlaceAt(world, bed)) {
                                world.setBlockState(bed, seagrass, Block.NOTIFY_LISTENERS);
                                placed++;
                            }
                        }
                    }
                    continue;
                }
                if (!adjacentWater) continue;
                int top = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
                if (top < waterY || top > waterY + 4) continue;
                BlockPos planting = new BlockPos(x, top + 1, z);
                // Find the actual supporting soil beneath replaceable plants/snow, not a tall-grass heightmap.
                for (int down = 0; down < 5 && planting.getY() > waterY; down++) {
                    BlockState below = world.getBlockState(planting.down());
                    if (below.isIn(BlockTags.DIRT)
                            || below.isOf(Blocks.SAND)
                            || below.isOf(Blocks.GRAVEL)
                            || below.isOf(Blocks.CLAY)
                            || below.isOf(Blocks.MUD)) break;
                    planting = planting.down();
                }
                BlockState ground = world.getBlockState(planting.down()), old = world.getBlockState(planting);
                if (!(ground.isIn(BlockTags.DIRT)
                        || ground.isOf(Blocks.SAND)
                        || ground.isOf(Blocks.GRAVEL)
                        || ground.isOf(Blocks.MUD))) continue;
                if (!old.isReplaceable() || !old.getFluidState().isEmpty()) continue;
                if (health < .20
                        && (old.isOf(Blocks.SHORT_GRASS)
                                || old.isOf(Blocks.TALL_GRASS)
                                || old.isIn(BlockTags.FLOWERS))) {
                    world.setBlockState(planting, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                    if (world.getBlockState(planting.up()).isReplaceable()
                            && !world.getBlockState(planting.up()).isAir())
                        world.setBlockState(planting.up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                    old = Blocks.AIR.getDefaultState();
                }
                if (draw < density * .63) {
                    BlockState plant;
                    if (choice < .34) plant = WetlandContent.RUSHES.getDefaultState();
                    else if (choice < .64) plant = WetlandContent.MARSH_IRIS.getDefaultState();
                    else if (choice < .83)
                        plant = (form == RiverForm.COLD ? Blocks.FERN : Blocks.OXEYE_DAISY).getDefaultState();
                    else plant = Blocks.DANDELION.getDefaultState();
                    if (plant.canPlaceAt(world, planting)) {
                        world.setBlockState(planting, plant, Block.NOTIFY_LISTENERS);
                        placed++;
                    }
                } else if (draw > 1 - density * .030 && form.woodyTarget() > 0 && old.isAir()) {
                    world.setBlockState(
                            planting,
                            Blocks.OAK_LOG
                                    .getDefaultState()
                                    .with(PillarBlock.AXIS, choice < .5 ? Direction.Axis.X : Direction.Axis.Z),
                            Block.NOTIFY_LISTENERS);
                    placed++;
                }
                if (form.wantsCanopy()
                        && draw > .985
                        && health > .65
                        && within(planting, bounds, 2)
                        && ground.isIn(BlockTags.DIRT)
                        && world.getBlockState(planting).isReplaceable()) {
                    boolean room = true;
                    for (int y = 0; y <= 5; y++)
                        if (!world.getBlockState(planting.up(y)).isReplaceable()) {
                            room = false;
                            break;
                        }
                    if (room) {
                        for (int y = 0; y < 4; y++)
                            world.setBlockState(
                                    planting.up(y), Blocks.OAK_LOG.getDefaultState(), Block.NOTIFY_LISTENERS);
                        for (int dx = -2; dx <= 2; dx++)
                            for (int dz = -2; dz <= 2; dz++)
                                for (int y = 3; y <= 4; y++)
                                    if (dx * dx + dz * dz <= 5) {
                                        BlockPos leaf = planting.add(dx, y, dz);
                                        if (world.getBlockState(leaf).isReplaceable())
                                            world.setBlockState(
                                                    leaf,
                                                    Blocks.OAK_LEAVES
                                                            .getDefaultState()
                                                            .with(
                                                                    LeavesBlock.DISTANCE,
                                                                    Math.min(7, Math.abs(dx) + Math.abs(dz) + 1)),
                                                    Block.NOTIFY_LISTENERS);
                                    }
                        world.setBlockState(
                                planting.up(5),
                                Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.DISTANCE, 2),
                                Block.NOTIFY_LISTENERS);
                        placed++;
                    }
                }
            }
        return placed > 0;
    }

    private static boolean within(BlockPos pos, ChunkPos chunk, int margin) {
        return (pos.getX() & 15) >= margin
                && (pos.getX() & 15) < 16 - margin
                && (pos.getZ() & 15) >= margin
                && (pos.getZ() & 15) < 16 - margin;
    }
}
