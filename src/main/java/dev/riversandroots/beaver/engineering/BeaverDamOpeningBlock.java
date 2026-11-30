package dev.riversandroots.beaver.engineering;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.Waterloggable;
import net.minecraft.entity.ai.pathing.NavigationType;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.IntProperty;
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

/** One cell of a continuous underwater aperture: only its outer perimeter receives timber. */
public final class BeaverDamOpeningBlock extends Block implements Waterloggable {
    public static final MapCodec<BeaverDamOpeningBlock> CODEC = createCodec(BeaverDamOpeningBlock::new);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    public static final IntProperty RIM = IntProperty.of("rim", 0, 15);
    public static final int LEFT = 1, RIGHT = 2, BOTTOM = 4, TOP = 8;
    private static final VoxelShape[][] SHAPES = shapes();

    public BeaverDamOpeningBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager
                .getDefaultState()
                .with(FACING, Direction.NORTH)
                .with(WATERLOGGED, false)
                .with(RIM, LEFT | RIGHT | BOTTOM | TOP));
    }

    @Override
    public MapCodec<BeaverDamOpeningBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, WATERLOGGED, RIM);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        return getDefaultState()
                .with(FACING, context.getHorizontalPlayerFacing().getOpposite())
                .with(
                        WATERLOGGED,
                        context.getWorld().getFluidState(context.getBlockPos()).isOf(Fluids.WATER));
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES[state.get(FACING).getHorizontal()][state.get(RIM)];
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        VoxelShape frame = getCollisionShape(state, world, pos, context);
        // An unframed interior cell remains selectable without adding any physical obstacle.
        return frame.isEmpty() ? createCuboidShape(0, 0, 0, 16, .5, 16) : frame;
    }

    @Override
    protected VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
    }

    @Override
    protected boolean canPathfindThrough(BlockState state, NavigationType type) {
        return type == NavigationType.LAND || type == NavigationType.WATER && state.get(WATERLOGGED);
    }

    @Override
    protected BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, BlockMirror mirror) {
        if (mirror == BlockMirror.NONE) return state;
        int rim = state.get(RIM);
        int mirroredRim = (rim & (BOTTOM | TOP)) | ((rim & LEFT) << 1) | ((rim & RIGHT) >> 1);
        return state.rotate(mirror.getRotation(state.get(FACING))).with(RIM, mirroredRim);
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
        return super.getStateForNeighborUpdate(state, direction, neighbour, world, pos, neighbourPos);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState replacement, boolean moved) {
        if (!replacement.isOf(this)
                && !(replacement.getBlock() instanceof BeaverDamBlock)
                && world instanceof ServerWorld server) BeaverEngineering.damRemoved(server, pos);
        super.onStateReplaced(state, world, pos, replacement, moved);
    }

    private static VoxelShape[][] shapes() {
        VoxelShape[][] result = new VoxelShape[4][16];
        for (Direction facing : Direction.Type.HORIZONTAL) {
            for (int rim = 0; rim < 16; rim++) {
                VoxelShape shape = VoxelShapes.empty();
                // NORTH's left is X=0 / WEST; rotate that convention with the opening.
                if ((rim & LEFT) != 0) shape = VoxelShapes.union(shape, side(facing.rotateYCounterclockwise()));
                if ((rim & RIGHT) != 0) shape = VoxelShapes.union(shape, side(facing.rotateYClockwise()));
                if ((rim & BOTTOM) != 0) shape = VoxelShapes.union(shape, createCuboidShape(0, 0, 0, 16, 2, 16));
                if ((rim & TOP) != 0) shape = VoxelShapes.union(shape, createCuboidShape(0, 14, 0, 16, 16, 16));
                result[facing.getHorizontal()][rim] = shape;
            }
        }
        return result;
    }

    private static VoxelShape side(Direction direction) {
        return switch (direction) {
            case WEST -> createCuboidShape(0, 0, 0, 2, 16, 16);
            case EAST -> createCuboidShape(14, 0, 0, 16, 16, 16);
            case NORTH -> createCuboidShape(0, 0, 0, 16, 16, 2);
            case SOUTH -> createCuboidShape(0, 0, 14, 16, 16, 16);
            default -> throw new IllegalArgumentException("A dam opening has only horizontal sides");
        };
    }
}
