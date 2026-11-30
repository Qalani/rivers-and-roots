package dev.riversandroots.beaver.engineering;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.*;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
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

/** Solid timber-and-mud construction. The old submerged sill is retained only for saved legacy dams. */
public final class BeaverDamBlock extends Block implements Waterloggable {
    public static final MapCodec<BeaverDamBlock> CODEC = createCodec(BeaverDamBlock::new);
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    /** False is deliberately the saved-state default: existing ponds are migrated around a prepared opening. */
    public static final BooleanProperty SOLID = BooleanProperty.of("solid");

    public static final BooleanProperty BORDER = BooleanProperty.of("border");
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    private static final VoxelShape PASSAGE = createCuboidShape(0, 0, 0, 16, 2, 16);

    public BeaverDamBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager
                .getDefaultState()
                .with(WATERLOGGED, false)
                .with(SOLID, false)
                .with(BORDER, false)
                .with(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<BeaverDamBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(WATERLOGGED, SOLID, BORDER, FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        return besideOpening(
                getDefaultState()
                        .with(SOLID, true)
                        .with(FACING, context.getHorizontalPlayerFacing().getOpposite())
                        .with(
                                WATERLOGGED,
                                context.getWorld()
                                        .getFluidState(context.getBlockPos())
                                        .isOf(Fluids.WATER)),
                context.getWorld(),
                context.getBlockPos());
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return state.get(WATERLOGGED) && !state.get(SOLID) ? PASSAGE : VoxelShapes.fullCube();
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return getCollisionShape(state, world, pos, context);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighbour,
            WorldAccess world,
            BlockPos pos,
            BlockPos neighbourPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return besideOpening(
                super.getStateForNeighborUpdate(state, direction, neighbour, world, pos, neighbourPos), world, pos);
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
        if (!replacement.isOf(this)
                && !(replacement.getBlock() instanceof BeaverDamOpeningBlock)
                && world instanceof ServerWorld server) BeaverEngineering.damRemoved(server, pos);
        super.onStateReplaced(state, world, pos, replacement, moved);
    }

    private static BlockState besideOpening(BlockState state, BlockView world, BlockPos pos) {
        if (!state.get(SOLID)) return state.with(BORDER, false);
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockState neighbour = world.getBlockState(pos.offset(direction));
            if (neighbour.getBlock() instanceof BeaverDamOpeningBlock) {
                Direction flow = neighbour.get(BeaverDamOpeningBlock.FACING);
                if (flow.getAxis() != direction.getAxis())
                    return state.with(BORDER, true).with(FACING, flow);
            }
        }
        return state.with(BORDER, false);
    }
}
