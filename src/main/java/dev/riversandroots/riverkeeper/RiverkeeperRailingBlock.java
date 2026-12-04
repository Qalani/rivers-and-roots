package dev.riversandroots.riverkeeper;

import com.mojang.serialization.MapCodec;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.Waterloggable;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

/**
 * The footbridge's rail on its own: three quarters of a block tall, standing on a walkway along one edge of the block.
 * One block holds a rail on any of its four edges, so a corner of a path can be railed on both sides. Like a fence,
 * it cannot be jumped over.
 */
public final class RiverkeeperRailingBlock extends Block implements Waterloggable {
    public static final MapCodec<RiverkeeperRailingBlock> CODEC = createCodec(RiverkeeperRailingBlock::new);
    public static final BooleanProperty NORTH = Properties.NORTH,
            EAST = Properties.EAST,
            SOUTH = Properties.SOUTH,
            WEST = Properties.WEST,
            WATERLOGGED = Properties.WATERLOGGED;
    private static final Map<Direction, BooleanProperty> SIDES = new EnumMap<>(Map.of(
            Direction.NORTH, NORTH,
            Direction.EAST, EAST,
            Direction.SOUTH, SOUTH,
            Direction.WEST, WEST));
    /** A click this far in from every edge picks the edge the player faces rather than the nearest one. */
    private static final double MIDDLE = .3;

    private static final Map<Direction, VoxelShape> OUTLINE = new EnumMap<>(Direction.class),
            COLLISION = new EnumMap<>(Direction.class);

    static {
        for (Direction side : SIDES.keySet()) {
            OUTLINE.put(side, strip(side, 12));
            COLLISION.put(side, strip(side, 24));
        }
    }

    public RiverkeeperRailingBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager
                .getDefaultState()
                .with(NORTH, false)
                .with(EAST, false)
                .with(SOUTH, false)
                .with(WEST, false)
                .with(WATERLOGGED, false));
    }

    private static VoxelShape strip(Direction side, double height) {
        return switch (side) {
            case NORTH -> Block.createCuboidShape(0, 0, 0, 16, height, 1);
            case SOUTH -> Block.createCuboidShape(0, 0, 15, 16, height, 16);
            case WEST -> Block.createCuboidShape(0, 0, 0, 1, height, 16);
            default -> Block.createCuboidShape(15, 0, 0, 16, height, 16);
        };
    }

    public static BooleanProperty property(Direction side) {
        return SIDES.get(side);
    }

    public static int sides(BlockState state) {
        int count = 0;
        for (BooleanProperty property : SIDES.values()) if (state.get(property)) count++;
        return count;
    }

    @Override
    protected MapCodec<RiverkeeperRailingBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, WATERLOGGED);
    }

    /**
     * The edge a placement at {@code pos} means. Building on from the end of another railing carries its line on.
     * Otherwise it is the edge nearest the aimed point among those still free or, aiming at the middle of the block,
     * the edge the player faces. Null when every edge already has a rail.
     */
    static @Nullable Direction side(ItemPlacementContext context, BlockPos pos, BlockState existing) {
        Vec3d hit = context.getHitPos().subtract(pos.getX(), pos.getY(), pos.getZ());
        double x = Math.clamp(hit.x, 0, 1), z = Math.clamp(hit.z, 0, 1);
        Direction clicked = context.getSide();
        if (onBoundary(hit, clicked)) {
            BlockState from = context.getWorld().getBlockState(pos.offset(clicked.getOpposite()));
            if (from.getBlock() instanceof RiverkeeperRailingBlock) {
                Direction line = nearest(
                        existing, x, z, null, side -> side.getAxis() != clicked.getAxis() && from.get(property(side)));
                if (line != null) return line;
            }
        }
        Direction facing = context.getHorizontalPlayerFacing();
        boolean middle = Math.min(Math.min(x, 1 - x), Math.min(z, 1 - z)) >= MIDDLE;
        if (middle && free(existing, facing)) return facing;
        return nearest(existing, x, z, facing, side -> true);
    }

    /** Whether the aimed point lies on this block's face toward the clicked side: the click came from next door. */
    private static boolean onBoundary(Vec3d hit, Direction clicked) {
        if (!clicked.getAxis().isHorizontal()) return false;
        double along = clicked.getAxis() == Direction.Axis.X ? hit.x : hit.z;
        return clicked.getDirection() == Direction.AxisDirection.POSITIVE ? along < 1e-4 : along > 1 - 1e-4;
    }

    private static @Nullable Direction nearest(
            BlockState existing,
            double x,
            double z,
            @Nullable Direction preferred,
            java.util.function.Predicate<Direction> allowed) {
        Direction best = null;
        double nearest = Double.MAX_VALUE;
        for (Direction side : SIDES.keySet()) {
            if (!free(existing, side) || !allowed.test(side)) continue;
            double distance =
                    switch (side) {
                        case NORTH -> z;
                        case SOUTH -> 1 - z;
                        case WEST -> x;
                        default -> 1 - x;
                    };
            if (side == preferred) distance -= 1e-4; // Break ties toward the edge the player faces.
            if (distance < nearest) {
                nearest = distance;
                best = side;
            }
        }
        return best;
    }

    private static boolean free(BlockState state, Direction side) {
        return !(state.getBlock() instanceof RiverkeeperRailingBlock) || !state.get(property(side));
    }

    @Override
    public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        BlockPos pos = context.getBlockPos();
        BlockState existing = context.getWorld().getBlockState(pos);
        Direction side = side(context, pos, existing);
        if (side == null) return null;
        BlockState base = existing.isOf(this)
                ? existing
                : getDefaultState()
                        .with(WATERLOGGED, context.getWorld().getFluidState(pos).getFluid() == Fluids.WATER);
        return base.with(property(side), true);
    }

    /**
     * Holding a railing, aiming inside a railing block adds a rail to another of its edges. Aiming at its outer face
     * places into the block beyond instead, as building a railing on along a path expects.
     */
    @Override
    protected boolean canReplace(BlockState state, ItemPlacementContext context) {
        if (context.shouldCancelInteraction() || !context.getStack().isOf(asItem()) || sides(state) == 4) return false;
        // Asked while the context is still being built, its position is the block beyond the one clicked.
        BlockPos pos = context.getWorld().getBlockState(context.getBlockPos()) == state
                ? context.getBlockPos()
                : context.getBlockPos().offset(context.getSide().getOpposite());
        Vec3d hit = context.getHitPos().subtract(pos.getX(), pos.getY(), pos.getZ());
        if (context.getSide().getAxis().isHorizontal()) {
            double along = context.getSide().getAxis() == Direction.Axis.X ? hit.x : hit.z;
            if (along < 1e-4 || along > 1 - 1e-4) return false;
        }
        return side(context, pos, state) != null;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return shape(state, OUTLINE);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return shape(state, COLLISION);
    }

    private static VoxelShape shape(BlockState state, Map<Direction, VoxelShape> shapes) {
        VoxelShape result = VoxelShapes.empty();
        for (var side : SIDES.entrySet())
            if (state.get(side.getValue())) result = VoxelShapes.union(result, shapes.get(side.getKey()));
        return result;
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
            BlockPos other) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return state;
    }

    @Override
    protected BlockState rotate(BlockState state, BlockRotation rotation) {
        BlockState result = state;
        for (Direction side : SIDES.keySet())
            result = result.with(property(rotation.rotate(side)), state.get(property(side)));
        return result;
    }

    @Override
    protected BlockState mirror(BlockState state, BlockMirror mirror) {
        BlockState result = state;
        for (Direction side : SIDES.keySet())
            result = result.with(property(mirror.apply(side)), state.get(property(side)));
        return result;
    }
}
