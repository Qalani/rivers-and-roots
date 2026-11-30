package dev.riversandroots.fishery;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.ItemScatterer;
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

/** Real placeable dock, roof and storage blocks; only exact connected slots grant benefits. */
public final class FisheryUpgradeBlock extends BlockWithEntity implements Waterloggable {
    public enum Kind {
        LANDING,
        DOCK,
        SCANNER,
        STORAGE
    }

    public static final MapCodec<FisheryUpgradeBlock> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                    Codec.STRING.xmap(Kind::valueOf, Kind::name).fieldOf("kind").forGetter(FisheryUpgradeBlock::kind),
                    createSettingsCodec())
            .apply(instance, FisheryUpgradeBlock::new));
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty CONNECTED = BooleanProperty.of("connected");
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    private static final VoxelShape DOCK_SHAPE = VoxelShapes.union(
            createCuboidShape(0, 15.4, 0, 16, 18, 16),
            createCuboidShape(1, 0, 1, 3, 23.2, 3),
            createCuboidShape(13, 0, 1, 15, 23.2, 3),
            createCuboidShape(1, 0, 13, 3, 15.4, 15),
            createCuboidShape(13, 0, 13, 15, 15.4, 15));
    private static final VoxelShape LANDING_SHAPE =
            VoxelShapes.union(DOCK_SHAPE, createCuboidShape(3.2, 18, 11.8, 12.8, 19, 16));
    private static final VoxelShape ROOF_SHAPE = VoxelShapes.union(
            createCuboidShape(0, 7, 0, 16, 12, 16),
            createCuboidShape(1, 0, 1, 3, 7, 3),
            createCuboidShape(13, 0, 1, 15, 7, 3),
            createCuboidShape(1, 0, 13, 3, 7, 15),
            createCuboidShape(13, 0, 13, 15, 7, 15));
    private static final VoxelShape STORE_SHAPE = createCuboidShape(0, 0, 0, 16, 15, 16);
    private static final VoxelShape[] DOCK_SHAPES = {
        DOCK_SHAPE, turn(DOCK_SHAPE), turn(turn(DOCK_SHAPE)), turn(turn(turn(DOCK_SHAPE)))
    };
    private static final VoxelShape[] LANDING_SHAPES = {
        LANDING_SHAPE, turn(LANDING_SHAPE), turn(turn(LANDING_SHAPE)), turn(turn(turn(LANDING_SHAPE)))
    };

    private static VoxelShape turn(VoxelShape input) {
        VoxelShape[] result = {VoxelShapes.empty()};
        input.forEachBox((minX, minY, minZ, maxX, maxY, maxZ) -> result[0] =
                VoxelShapes.union(result[0], VoxelShapes.cuboid(1 - maxZ, minY, minX, 1 - minZ, maxY, maxX)));
        return result[0];
    }

    private final Kind kind;

    public FisheryUpgradeBlock(Kind kind, Settings settings) {
        super(settings);
        this.kind = kind;
        setDefaultState(stateManager
                .getDefaultState()
                .with(FACING, Direction.NORTH)
                .with(CONNECTED, false)
                .with(WATERLOGGED, false));
    }

    public Kind kind() {
        return kind;
    }

    @Override
    protected MapCodec<? extends BlockWithEntity> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, CONNECTED, WATERLOGGED);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        World world = context.getWorld();
        BlockPos pos = context.getBlockPos();
        BlockState state = getDefaultState()
                .with(FACING, context.getHorizontalPlayerFacing().getOpposite())
                .with(WATERLOGGED, world.getFluidState(pos).getFluid() == Fluids.WATER);
        for (Direction facing :
                new Direction[] {state.get(FACING), Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            BlockState candidate = state.with(FACING, facing);
            if (FisheryUpgrades.owner(world, pos, candidate) != null) return candidate.with(CONNECTED, true);
        }
        return state;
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
    protected BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return switch (kind) {
            case LANDING, DOCK -> (kind == Kind.LANDING ? LANDING_SHAPES : DOCK_SHAPES)
                    [
                    switch (state.get(FACING)) {
                        case EAST -> 1;
                        case SOUTH -> 2;
                        case WEST -> 3;
                        default -> 0;
                    }];
            case SCANNER -> ROOF_SHAPE;
            case STORAGE -> STORE_SHAPE;
        };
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
        world.scheduleBlockTick(pos, this, 1);
        if (world instanceof World actualWorld)
            return state.with(CONNECTED, FisheryUpgrades.owner(actualWorld, pos, state) != null);
        return super.getStateForNeighborUpdate(state, direction, neighbor, world, pos, neighborPos);
    }

    @Override
    protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        super.onBlockAdded(state, world, pos, old, notify);
        invalidateDeliveryOwner(world, pos, state);
        if (!world.isClient) world.scheduleBlockTick(pos, this, 1);
    }

    @Override
    protected void scheduledTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        boolean connected = FisheryUpgrades.owner(world, pos, state) != null;
        if (state.get(CONNECTED) != connected)
            world.setBlockState(pos, state.with(CONNECTED, connected), Block.NOTIFY_ALL);
        // Recheck after chunk reloads without depending on a neighbour update having fired.
        world.scheduleBlockTick(pos, this, 40);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (!world.isClient && placer instanceof PlayerEntity player)
            player.sendMessage(
                    Text.literal(FisheryUpgrades.owner(world, pos, state) != null ? connectedText() : placementText()),
                    true);
    }

    private String connectedText() {
        return switch (kind) {
            case LANDING -> "Landing connected in the water: one skiff berth is ready. Add up to two docks on each side.";
            case DOCK -> "Dock connected: another supplied skiff berth is ready (four side docks maximum).";
            case SCANNER -> "Scanner canopy connected: scouting several abundant fish patches and protecting landed catches.";
            case STORAGE -> "Catch store connected: fish are transferred here automatically.";
        };
    }

    private String placementText() {
        return switch (kind) {
            case LANDING -> "Place the landing in water, directly in front of the fishery and one block below it.";
            case DOCK -> "Place docks in water beside a fishery or Delivery Landing: up to two connected docks per side, at the landing's height.";
            case SCANNER -> "Place the scanner canopy directly on top of the fishery.";
            case STORAGE -> "Place the catch store directly behind the fishery, at the same height.";
        };
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!world.isClient) {
            if (kind == Kind.STORAGE && world.getBlockEntity(pos) instanceof FisheryCatchStoreBlockEntity store)
                player.openHandledScreen(store);
            BlockPos owner = FisheryUpgrades.owner(world, pos, state);
            if (owner != null && world.getBlockEntity(owner) instanceof SustainableFisheryBlockEntity fishery) {
                var layout = FisheryUpgrades.inspect(world, owner, fishery.getCachedState());
                player.sendMessage(
                        Text.literal((layout.landing() ? "Landing ready · " : "Landing needed · ") + "Docks "
                                + layout.docks() + "/4 · Quality " + fishery.quality() + "/100 · " + fishery.status()),
                        false);
            } else if (owner != null
                    && world.getBlockEntity(owner) instanceof RiverDeliveryLandingBlockEntity landing) {
                player.sendMessage(
                        Text.literal("Delivery berths "
                                + landing.berthPositions().size() + "/5 · Assigned skiffs "
                                + landing.assignedSkiffs().size() + " · Route range " + landing.maxRouteSteps()),
                        true);
            } else player.sendMessage(Text.literal(placementText()), true);
        }
        return ActionResult.success(world.isClient);
    }

    @Nullable
    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return kind == Kind.STORAGE ? new FisheryCatchStoreBlockEntity(pos, state) : null;
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (!state.isOf(next.getBlock())) {
            invalidateDeliveryOwner(world, pos, state);
            if (world.getBlockEntity(pos) instanceof FisheryCatchStoreBlockEntity store) {
                ItemScatterer.spawn(world, pos, store);
                world.updateComparators(pos, this);
            }
            super.onStateReplaced(state, world, pos, next, moved);
        }
    }

    private static void invalidateDeliveryOwner(World world, BlockPos pos, BlockState state) {
        BlockPos owner = FisheryUpgrades.owner(world, pos, state);
        if (owner != null && world.getBlockEntity(owner) instanceof RiverDeliveryLandingBlockEntity landing)
            landing.invalidateLayout();
    }

    @Override
    protected boolean hasComparatorOutput(BlockState state) {
        return kind == Kind.STORAGE;
    }

    @Override
    protected int getComparatorOutput(BlockState state, World world, BlockPos pos) {
        return kind == Kind.STORAGE ? ScreenHandler.calculateComparatorOutput(world.getBlockEntity(pos)) : 0;
    }
}
