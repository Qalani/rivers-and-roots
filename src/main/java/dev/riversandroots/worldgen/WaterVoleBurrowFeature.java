package dev.riversandroots.worldgen;

import dev.riversandroots.vole.WaterVoleBurrowBlock;
import dev.riversandroots.vole.WaterVoleContent;
import dev.riversandroots.vole.WaterVoleHabitat;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.util.FeatureContext;

/** One occasional hollow shelter in new natural bank cover, never excavation in a live world. */
public final class WaterVoleBurrowFeature extends Feature<DefaultFeatureConfig> {
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    public WaterVoleBurrowFeature() {
        super(DefaultFeatureConfig.CODEC);
    }

    @Override
    public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
        var world = context.getWorld();
        if (!(world instanceof ChunkRegion)
                || world.toServerWorld().getRegistryKey() != World.OVERWORLD
                || !WaterVoleContent.enabled()) return false;
        ChunkPos bounds = new ChunkPos(context.getOrigin());
        var chunk = world.getChunk(bounds.x, bounds.z);
        if (!(chunk instanceof ProtoChunk)
                || chunk instanceof WrapperProtoChunk
                || chunk.hasBelowZeroRetrogen()
                || chunk.hasStructureReferences()) return false;
        var random = context.getRandom();
        if (random.nextInt(5) != 0) return false;
        for (int attempt = 0; attempt < 12; attempt++) {
            // Habitat reads may use the surrounding generation region; writes are owned by this one chunk.
            int x = bounds.getStartX() + 4 + random.nextInt(8), z = bounds.getStartZ() + 4 + random.nextInt(8);
            int top = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
            BlockPos feet = new BlockPos(x, top + 1, z);
            for (int down = 0; down < 5 && feet.getY() > world.getBottomY() + 1; down++) {
                if (naturalSoil(world.getBlockState(feet.down()))) break;
                feet = feet.down();
            }
            if (!WaterVoleHabitat.readable(world, feet)
                    || !naturalSoil(world.getBlockState(feet.down()))
                    || !replaceablePlant(world.getBlockState(feet))
                    || world.getBiome(feet).isIn(BiomeTags.IS_OCEAN)
                    || !WaterVoleHabitat.isCoveredBank(world, feet)
                    || WaterVoleHabitat.connectedCover(world, feet, WaterVoleHabitat.REQUIRED_CONNECTED_COVER)
                            < WaterVoleHabitat.REQUIRED_CONNECTED_COVER) continue;
            int start = random.nextInt(SIDES.length);
            for (int n = 0; n < SIDES.length; n++) {
                Direction facing = SIDES[(start + n) & 3];
                BlockPos entrance = feet.offset(facing);
                if (!WaterVoleHabitat.isDryBank(world, entrance)) continue;
                BlockState shelter = WaterVoleContent.BURROW
                        .getDefaultState()
                        .with(WaterVoleBurrowBlock.FACING, facing)
                        .with(WaterVoleBurrowBlock.WATERLOGGED, false);
                if (shelter.canPlaceAt(world, feet) && world.isValidForSetBlock(feet))
                    return world.setBlockState(feet, shelter, Block.NOTIFY_LISTENERS);
            }
        }
        return false;
    }

    private static boolean naturalSoil(BlockState state) {
        return state.isIn(BlockTags.DIRT) || state.isOf(Blocks.MUD);
    }

    private static boolean replaceablePlant(BlockState state) {
        return state.isAir() || state.isOf(Blocks.SHORT_GRASS) || state.isOf(Blocks.FERN);
    }
}
