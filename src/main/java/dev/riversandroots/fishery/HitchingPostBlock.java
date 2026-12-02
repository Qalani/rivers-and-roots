package dev.riversandroots.fishery;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.block.*;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

/**
 * A side wagon bay for a Wagon Depot: a deck at the depot's height with two front hitching posts and a rear rail.
 * Up to two on each side add one berth each, just as Fishery Docks do beside a Delivery Landing. A post that is
 * not connected to a depot gives nothing.
 */
public final class HitchingPostBlock extends Block {
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty CONNECTED = BooleanProperty.of("connected");
    private static final Map<Direction, VoxelShape> SHAPES = new EnumMap<>(Direction.class);

    static {
        for (Direction facing : Direction.Type.HORIZONTAL)
            SHAPES.put(
                    facing,
                    VoxelShapes.union(
                            box(facing, 0, 0, 0, 16, 10, 16),
                            box(facing, 1, 10, 1, 3, 16, 3),
                            box(facing, 13, 10, 1, 15, 16, 3),
                            box(facing, 1, 10, 13, 3, 15, 15),
                            box(facing, 13, 10, 13, 15, 15, 15),
                            box(facing, 1, 12.5, 13.5, 15, 14, 14.5)));
    }

    public HitchingPostBlock(Settings settings) {
        super(settings);
        setDefaultState(
                stateManager.getDefaultState().with(FACING, Direction.NORTH).with(CONNECTED, false));
    }

    /** A north-facing box turned to face the given way, matching the blockstate's model rotation. */
    static VoxelShape box(Direction facing, double x1, double y1, double z1, double x2, double y2, double z2) {
        double ax = x1, az = z1, bx = x2, bz = z2;
        switch (facing) {
            case EAST -> {
                ax = 16 - z2;
                bx = 16 - z1;
                az = x1;
                bz = x2;
            }
            case SOUTH -> {
                ax = 16 - x2;
                bx = 16 - x1;
                az = 16 - z2;
                bz = 16 - z1;
            }
            case WEST -> {
                ax = z1;
                bx = z2;
                az = 16 - x2;
                bz = 16 - x1;
            }
            default -> {}
        }
        return createCuboidShape(ax, y1, az, bx, y2, bz);
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, CONNECTED);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        BlockState state = getDefaultState().with(FACING, context.getHorizontalPlayerFacing());
        for (Direction facing :
                new Direction[] {state.get(FACING), Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            BlockState candidate = state.with(FACING, facing);
            if (owner(context.getWorld(), context.getBlockPos(), candidate) != null)
                return candidate.with(CONNECTED, true);
        }
        return state;
    }

    /**
     * The depot this bay belongs to. A bay next to a depot belongs to it before a second bay further along; a bay
     * two blocks out needs the inner bay to connect first. One bay never serves two depots.
     */
    @Nullable
    public static BlockPos owner(World world, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof HitchingPostBlock)) return null;
        Direction facing = state.get(FACING);
        for (int distance = 1; distance <= 2; distance++)
            for (Direction side : new Direction[] {facing.rotateYClockwise(), facing.rotateYCounterclockwise()}) {
                BlockPos core = pos.offset(side, distance);
                if (!FisheryUpgrades.loaded(world, core)) continue;
                BlockState depot = world.getBlockState(core);
                if (!(depot.getBlock() instanceof WagonDepotBlock)
                        || depot.get(RiverDeliveryLandingBlock.FACING) != facing) continue;
                if (distance == 2) {
                    BlockPos middle = pos.offset(side);
                    if (!FisheryUpgrades.loaded(world, middle)) continue;
                    BlockState inner = world.getBlockState(middle);
                    if (!(inner.getBlock() instanceof HitchingPostBlock)
                            || inner.get(FACING) != facing
                            || !core.equals(owner(world, middle, inner))) continue;
                }
                return core.toImmutable();
            }
        return null;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES.get(state.get(FACING));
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
            BlockState state, Direction direction, BlockState neighbor, WorldAccess world, BlockPos pos, BlockPos at) {
        world.scheduleBlockTick(pos, this, 1);
        return world instanceof World actual ? state.with(CONNECTED, owner(actual, pos, state) != null) : state;
    }

    private static void invalidateOwner(World world, BlockPos pos, BlockState state) {
        BlockPos owner = owner(world, pos, state);
        if (owner != null && world.getBlockEntity(owner) instanceof RiverDeliveryLandingBlockEntity depot)
            depot.invalidateLayout();
    }

    @Override
    protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        super.onBlockAdded(state, world, pos, old, notify);
        invalidateOwner(world, pos, state);
        if (!world.isClient) world.scheduleBlockTick(pos, this, 1);
    }

    @Override
    protected void scheduledTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        boolean connected = owner(world, pos, state) != null;
        if (state.get(CONNECTED) != connected)
            world.setBlockState(pos, state.with(CONNECTED, connected), Block.NOTIFY_ALL);
        world.scheduleBlockTick(pos, this, 40);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (!state.isOf(next.getBlock())) invalidateOwner(world, pos, state);
        super.onStateReplaced(state, world, pos, next, moved);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (!world.isClient && placer instanceof PlayerEntity player)
            player.sendMessage(Text.literal(message(world, pos, state)), true);
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!world.isClient) player.sendMessage(Text.literal(message(world, pos, state)), true);
        return ActionResult.success(world.isClient);
    }

    private static String message(World world, BlockPos pos, BlockState state) {
        if (owner(world, pos, state) == null)
            return "Place Hitching Posts beside a Wagon Depot, facing the same way: up to two on each side.";
        String problem = LandRoutes.problem(world, pos.offset(state.get(FACING)));
        return problem == null
                ? "Hitching Post connected: one more wagon bay for this depot."
                : "Hitching Post connected, but a wagon cannot park in front of it: " + problem + ".";
    }
}
