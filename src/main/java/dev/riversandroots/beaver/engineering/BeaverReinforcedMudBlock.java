package dev.riversandroots.beaver.engineering;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;

/** A low mud bank with whole timbers threaded through it; projecting ends are visual, not pathfinding hooks. */
public final class BeaverReinforcedMudBlock extends Block {
    public static final MapCodec<BeaverReinforcedMudBlock> CODEC = createCodec(BeaverReinforcedMudBlock::new);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty CAPPED = BooleanProperty.of("capped");
    private static final VoxelShape BODY = createCuboidShape(0, 0, 0, 16, 14, 16);

    public BeaverReinforcedMudBlock(Settings settings) {
        super(settings);
        setDefaultState(
                stateManager.getDefaultState().with(FACING, Direction.NORTH).with(CAPPED, false));
    }

    @Override
    public MapCodec<BeaverReinforcedMudBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, CAPPED);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        return withCover(
                getDefaultState()
                        .with(FACING, context.getHorizontalPlayerFacing().getOpposite()),
                context.getWorld(),
                context.getBlockPos());
    }
    /** Water alone is not a placed cover; every real block (including a waterlogged one) closes the seam. */
    public static boolean covers(BlockState above) {
        return !above.isAir()
                && !(above.getBlock() instanceof FluidBlock)
                && !(above.getBlock() instanceof BeaverPoolWaterBlock);
    }

    public static BlockState withCover(BlockState state, BlockView world, BlockPos pos) {
        return state.with(CAPPED, covers(world.getBlockState(pos.up())));
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighbour,
            WorldAccess world,
            BlockPos pos,
            BlockPos neighbourPos) {
        return direction == Direction.UP
                ? state.with(CAPPED, covers(neighbour))
                : super.getStateForNeighborUpdate(state, direction, neighbour, world, pos, neighbourPos);
    }

    @Override
    protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        super.onBlockAdded(state, world, pos, oldState, notify);
        if (!world.isClient) {
            BlockState corrected = withCover(state, world, pos);
            if (corrected != state) world.setBlockState(pos, corrected, Block.NOTIFY_ALL);
        }
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return state.get(CAPPED) ? VoxelShapes.fullCube() : BODY;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return state.get(CAPPED) ? VoxelShapes.fullCube() : BODY;
    }

    @Override
    protected BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.rotate(mirror.getRotation(state.get(FACING)));
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState replacement, boolean moved) {
        if (!replacement.isOf(this) && world instanceof ServerWorld server)
            BeaverEngineering.retainingBlockChanged(server, pos);
        super.onStateReplaced(state, world, pos, replacement, moved);
    }
}
