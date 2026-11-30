package dev.riversandroots.vole;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.*;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.registry.tag.FluidTags;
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
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldView;
import org.jetbrains.annotations.Nullable;

/** A small, hollow bank shelter. Animals never excavate a player's bank to make one. */
public final class WaterVoleBurrowBlock extends Block implements Waterloggable {
    public static final MapCodec<WaterVoleBurrowBlock> CODEC = createCodec(WaterVoleBurrowBlock::new);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    private static final VoxelShape[] SHAPES = shapes();

    public WaterVoleBurrowBlock(Settings settings) {
        super(settings);
        setDefaultState(
                stateManager.getDefaultState().with(FACING, Direction.NORTH).with(WATERLOGGED, false));
    }

    @Override
    public MapCodec<WaterVoleBurrowBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, WATERLOGGED);
    }

    @Override
    public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        FluidState fluid = context.getWorld().getFluidState(context.getBlockPos());
        if (!fluid.isEmpty() && (!fluid.isIn(FluidTags.WATER) || !fluid.isStill())) return null;
        return getDefaultState()
                .with(FACING, context.getHorizontalPlayerFacing().getOpposite())
                .with(WATERLOGGED, fluid.isIn(FluidTags.WATER));
    }

    @Override
    protected boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        return WaterVoleHabitat.readable(world, pos.down())
                && world.getBlockState(pos.down()).isSideSolidFullSquare(world, pos.down(), Direction.UP);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES[state.get(FACING).getHorizontal()];
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES[state.get(FACING).getHorizontal()];
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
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
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighbor,
            WorldAccess world,
            BlockPos pos,
            BlockPos neighborPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return direction == Direction.DOWN && !state.canPlaceAt(world, pos) ? Blocks.AIR.getDefaultState() : state;
    }

    public static boolean usable(BlockState state) {
        return state.getBlock() instanceof WaterVoleBurrowBlock && !state.get(WATERLOGGED);
    }

    public static BlockPos entrance(BlockState state, BlockPos pos) {
        return pos.offset(state.get(FACING));
    }

    private static VoxelShape[] shapes() {
        VoxelShape north = VoxelShapes.union(
                createCuboidShape(1, 0, 1, 4, 10, 15),
                createCuboidShape(12, 0, 1, 15, 10, 15),
                createCuboidShape(1, 0, 13, 15, 10, 15),
                createCuboidShape(1, 8, 1, 15, 12, 15));
        VoxelShape[] result = new VoxelShape[4];
        for (Direction facing : Direction.Type.HORIZONTAL) {
            int turns =
                    switch (facing) {
                        case EAST -> 1;
                        case SOUTH -> 2;
                        case WEST -> 3;
                        default -> 0;
                    };
            VoxelShape shape = VoxelShapes.empty();
            for (var box : north.getBoundingBoxes()) {
                double minX = box.minX, minZ = box.minZ, maxX = box.maxX, maxZ = box.maxZ;
                for (int n = 0; n < turns; n++) {
                    double a = 1 - maxZ, b = 1 - minZ;
                    minZ = minX;
                    maxZ = maxX;
                    minX = a;
                    maxX = b;
                }
                shape = VoxelShapes.union(shape, VoxelShapes.cuboid(minX, box.minY, minZ, maxX, box.maxY, maxZ));
            }
            result[facing.getHorizontal()] = shape.simplify();
        }
        return result;
    }
}
