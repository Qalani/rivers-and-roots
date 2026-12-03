package dev.riversandroots.fishery;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.ai.pathing.NavigationType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldView;

/**
 * Marks worn into the ground by regular traffic: a wafer-thin overlay lying on grass, dirt, sand or gravel, so the
 * block underneath stays as it was and shows through. Wagons leave two wheel ruts, Coglings leave footprints, and
 * both deepen through four stages into a worn track. They have no collision, drop nothing, give way to anything
 * placed there, and grow back slowly once the traffic stops.
 */
public final class PathWearBlock extends Block {
    public enum Kind implements StringIdentifiable {
        RUTS,
        FOOTPRINTS;
        public static final StringIdentifiable.EnumCodec<Kind> CODEC = StringIdentifiable.createCodec(Kind::values);

        @Override
        public String asString() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final MapCodec<PathWearBlock> CODEC = RecordCodecBuilder.mapCodec(
            instance -> instance.group(Kind.CODEC.fieldOf("kind").forGetter(PathWearBlock::kind), createSettingsCodec())
                    .apply(instance, PathWearBlock::new));
    public static final EnumProperty<PathWearRules.Trend> TREND = EnumProperty.of("trend", PathWearRules.Trend.class);
    public static final IntProperty WEAR = IntProperty.of("wear", 1, PathWearRules.STAGES);
    public static final IntProperty PROGRESS = IntProperty.of("progress", 0, PathWearRules.STEPS - 1);
    /** Thin enough to sit on the ground, thick enough to aim at and clear by hand. */
    private static final VoxelShape OUTLINE = createCuboidShape(0, 0, 0, 16, .5, 16);

    private final Kind kind;

    public PathWearBlock(Kind kind, Settings settings) {
        super(settings);
        this.kind = kind;
        setDefaultState(stateManager
                .getDefaultState()
                .with(TREND, PathWearRules.Trend.NORTH_SOUTH)
                .with(WEAR, 1)
                .with(PROGRESS, 0));
    }

    public Kind kind() {
        return kind;
    }

    @Override
    public MapCodec<PathWearBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(TREND, WEAR, PROGRESS);
    }

    /** Wear and progress as one number, see {@link PathWearRules#pack}. */
    public static int packed(BlockState state) {
        return PathWearRules.pack(state.get(WEAR), state.get(PROGRESS));
    }

    public static BlockState withPacked(BlockState state, int packed) {
        return state.with(WEAR, PathWearRules.stage(packed)).with(PROGRESS, PathWearRules.progress(packed));
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return OUTLINE;
    }

    @Override
    protected boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        return PathWear.supports(world, pos.down());
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighbor,
            WorldAccess world,
            BlockPos pos,
            BlockPos neighborPos) {
        return direction == Direction.DOWN && !canPlaceAt(state, world, pos)
                ? Blocks.AIR.getDefaultState()
                : super.getStateForNeighborUpdate(state, direction, neighbor, world, pos, neighborPos);
    }

    @Override
    protected void randomTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        if (random.nextFloat() < PathWearRules.REGROW) PathWear.regrow(world, pos, state);
    }

    @Override
    protected boolean canPathfindThrough(BlockState state, NavigationType type) {
        return type != NavigationType.WATER;
    }
}
