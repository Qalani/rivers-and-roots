package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.MapColor;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldView;
import org.jetbrains.annotations.Nullable;

/**
 * Wear from regular traffic. Each time a working wagon or a porter Cogling crosses into a new block of natural
 * ground, that block has a chance to take a mark or have its mark deepened; see {@link PathWearRules}.
 */
public final class PathWear {
    /** Ground that wears into a path; a datapack can change it. Grass, dirt, sand and gravel by default. */
    public static final TagKey<Block> WEARS = TagKey.of(RegistryKeys.BLOCK, RiversAndRoots.id("wears_into_path"));

    public static final PathWearBlock RUTS = new PathWearBlock(PathWearBlock.Kind.RUTS, settings());
    public static final PathWearBlock FOOTPRINTS = new PathWearBlock(PathWearBlock.Kind.FOOTPRINTS, settings());

    private PathWear() {}

    private static AbstractBlock.Settings settings() {
        return AbstractBlock.Settings.create()
                .mapColor(MapColor.DIRT_BROWN)
                .noCollision()
                .breakInstantly()
                .replaceable()
                .nonOpaque()
                .dropsNothing()
                .ticksRandomly()
                .sounds(BlockSoundGroup.ROOTED_DIRT)
                .pistonBehavior(PistonBehavior.DESTROY);
    }

    public static void register() {
        Registry.register(Registries.BLOCK, RiversAndRoots.id("wagon_ruts"), RUTS);
        Registry.register(Registries.BLOCK, RiversAndRoots.id("footprints"), FOOTPRINTS);
    }

    public static boolean enabled() {
        return RiversAndRoots.CONFIG == null || RiversAndRoots.CONFIG.pathWear;
    }

    /** Whether marks can lie on this block: wearable ground with a full, flat top. */
    public static boolean supports(WorldView world, BlockPos ground) {
        BlockState state = world.getBlockState(ground);
        return state.isIn(WEARS) && state.isSideSolidFullSquare(world, ground, Direction.UP);
    }

    /** Open air, or short grass that a wheel or a foot flattens. Flowers, crops, snow and carpets are left be. */
    static boolean open(BlockState state) {
        return state.isAir() || state.isOf(Blocks.SHORT_GRASS) || state.isOf(Blocks.FERN);
    }

    /** A wheel or foot crossing into this block. Returns whether the ground changed. */
    public static boolean pass(ServerWorld world, BlockPos cell, PathWearRules.Trend trend, PathWearBlock.Kind kind) {
        return pass(world, cell, trend, kind, world.random.nextFloat());
    }

    /** As {@link #pass}, with the chance roll given: below a chance the pass counts. */
    public static boolean pass(
            ServerWorld world, BlockPos cell, PathWearRules.Trend trend, PathWearBlock.Kind kind, float roll) {
        if (!enabled() || !world.isChunkLoaded(cell) || !world.isChunkLoaded(cell.down())) return false;
        boolean ruts = kind == PathWearBlock.Kind.RUTS;
        BlockState state = world.getBlockState(cell);
        if (state.getBlock() instanceof PathWearBlock worn) {
            if (roll >= (ruts ? PathWearRules.RUT_DEEPEN : PathWearRules.FOOT_DEEPEN)) return false;
            int packed = PathWearBlock.packed(state);
            // Wheels flatten footprints into ruts; feet only deepen ruts already there.
            BlockState next = ruts && worn.kind() != PathWearBlock.Kind.RUTS
                    ? RUTS.getDefaultState().with(PathWearBlock.TREND, state.get(PathWearBlock.TREND))
                    : state;
            if (PathWearRules.turns(packed, next.get(PathWearBlock.TREND), trend))
                next = next.with(PathWearBlock.TREND, trend);
            next = PathWearBlock.withPacked(next, PathWearRules.deepen(packed));
            if (next == state) return false;
            world.setBlockState(cell, next, Block.NOTIFY_LISTENERS);
            return true;
        }
        if (!open(state)
                || !supports(world, cell.down())
                || roll >= (ruts ? PathWearRules.RUT_START : PathWearRules.FOOT_START)) return false;
        world.setBlockState(
                cell, (ruts ? RUTS : FOOTPRINTS).getDefaultState().with(PathWearBlock.TREND, trend), Block.NOTIFY_ALL);
        return true;
    }

    /** One step of grass growing back; the faintest mark disappears. */
    static void regrow(ServerWorld world, BlockPos pos, BlockState state) {
        int packed = PathWearRules.regrow(PathWearBlock.packed(state));
        world.setBlockState(
                pos,
                packed == 0 ? Blocks.AIR.getDefaultState() : PathWearBlock.withPacked(state, packed),
                packed == 0 ? Block.NOTIFY_ALL : Block.NOTIFY_LISTENERS);
    }

    /**
     * Follows one traveller and reports each new block it crosses into, with the way it was heading. A jump of
     * more than a few blocks (a teleport, a hull reappearing from stowed travel) starts afresh rather than counting.
     */
    public static final class Tracker {
        private @Nullable BlockPos cell;
        private @Nullable Vec3d from;

        public void reset() {
            cell = null;
            from = null;
        }

        public void moved(ServerWorld world, Vec3d position, double footHeight, PathWearBlock.Kind kind) {
            BlockPos next = BlockPos.ofFloored(position.x, position.y + footHeight, position.z);
            if (next.equals(cell)) return;
            Vec3d last = from;
            cell = next;
            from = position;
            if (last == null) return;
            double dx = position.x - last.x, dz = position.z - last.z, run = dx * dx + dz * dz;
            if (run < 1e-4 || run > 9 || Math.abs(position.y - last.y) > 1.5) return;
            pass(world, next, PathWearRules.trend(dx, dz), kind);
        }
    }
}
