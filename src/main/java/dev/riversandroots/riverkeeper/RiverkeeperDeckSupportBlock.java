package dev.riversandroots.riverkeeper;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.Waterloggable;
import net.minecraft.entity.ai.pathing.NavigationType;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldView;

/**
 * A leg, lattice or arch rib under a Riverkeeper deck. Decks place and clear these themselves (see
 * {@link DeckSupports}); they have no item, cost nothing and drop nothing, but are solid where their timbers are.
 */
public final class RiverkeeperDeckSupportBlock extends Block implements Waterloggable {
    public static final MapCodec<RiverkeeperDeckSupportBlock> CODEC = createCodec(RiverkeeperDeckSupportBlock::new);
    public static final IntProperty SHAPE = IntProperty.of("shape", 0, DeckSpan.shapes() - 1);
    public static final EnumProperty<Direction.Axis> AXIS = Properties.HORIZONTAL_AXIS;
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    private static final VoxelShape[][] SHAPES = new VoxelShape[DeckSpan.shapes()][2];

    public RiverkeeperDeckSupportBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager
                .getDefaultState()
                .with(SHAPE, DeckSpan.LEG)
                .with(AXIS, Direction.Axis.X)
                .with(WATERLOGGED, false));
    }

    @Override
    protected MapCodec<RiverkeeperDeckSupportBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(SHAPE, AXIS, WATERLOGGED);
    }

    /** Piles at the deck's own pile positions, standing on the rib where there is one. */
    static VoxelShape shape(int shape, Direction.Axis axis) {
        VoxelShape cached = SHAPES[shape][axis == Direction.Axis.X ? 0 : 1];
        if (cached != null) return cached;
        int[] chord = DeckSpan.chord(shape);
        VoxelShape result = VoxelShapes.empty();
        int[][] piles = {{1, 3}, {13, 15}};
        for (int[] along : piles)
            for (int[] across : piles) {
                double floor = chord == null ? 0 : Math.max(top(chord, along[0]), top(chord, along[1]));
                if (floor < 16)
                    result = VoxelShapes.union(result, box(axis, along[0], floor, across[0], along[1], 16, across[1]));
            }
        if (chord != null)
            for (int x = 0; x < 16; x += 4) {
                double top = Math.min(16, top(chord, x + 2)), bottom = Math.max(0, top - DeckSpan.RIB);
                if (top - bottom < 1e-6) continue;
                for (int[] across : piles)
                    result = VoxelShapes.union(result, box(axis, x, bottom, across[0], x + 4, top, across[1]));
            }
        result = result.simplify();
        SHAPES[shape][axis == Direction.Axis.X ? 0 : 1] = result;
        return result;
    }

    private static double top(int[] chord, double x) {
        return chord[0] + (chord[1] - chord[0]) * x / 16;
    }

    /** A box given along and across the span; spans along Z swap the two. */
    private static VoxelShape box(
            Direction.Axis axis, double along0, double y0, double across0, double along1, double y1, double across1) {
        return axis == Direction.Axis.X
                ? Block.createCuboidShape(along0, y0, across0, along1, y1, across1)
                : Block.createCuboidShape(across0, y0, along0, across1, y1, along1);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return shape(state.get(SHAPE), state.get(AXIS));
    }

    @Override
    protected VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighbor,
            WorldAccess world,
            BlockPos pos,
            BlockPos neighborPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return state;
    }

    /** A turned arch keeps its line: along the other axis, and reversed where the turn flips its ends. */
    @Override
    protected BlockState rotate(BlockState state, BlockRotation rotation) {
        Direction.Axis axis = state.get(AXIS);
        Direction start = axis == Direction.Axis.X ? Direction.WEST : Direction.NORTH;
        Direction turned = rotation.rotate(start);
        int shape = state.get(SHAPE);
        if (turned.getDirection() == Direction.AxisDirection.POSITIVE) shape = DeckSpan.reversed(shape);
        return state.with(AXIS, turned.getAxis()).with(SHAPE, shape);
    }

    @Override
    protected BlockState mirror(BlockState state, BlockMirror mirror) {
        Direction start = state.get(AXIS) == Direction.Axis.X ? Direction.WEST : Direction.NORTH;
        return mirror.apply(start) == start ? state : state.with(SHAPE, DeckSpan.reversed(state.get(SHAPE)));
    }

    @Override
    public ItemStack getPickStack(WorldView world, BlockPos pos, BlockState state) {
        return new ItemStack(RiverkeeperBuildings.BOARDWALK);
    }

    @Override
    protected boolean canPathfindThrough(BlockState state, NavigationType type) {
        return false;
    }
}
