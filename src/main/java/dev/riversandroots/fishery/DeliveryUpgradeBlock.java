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
import net.minecraft.util.*;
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

/** Physical transport attachments. A carried or misplaced module grants no capability. */
public final class DeliveryUpgradeBlock extends BlockWithEntity implements Waterloggable {
    public enum Kind {
        RANGE,
        STORAGE,
        CRANE
    }

    public static final MapCodec<DeliveryUpgradeBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                    Codec.STRING.xmap(Kind::valueOf, Kind::name).fieldOf("kind").forGetter(DeliveryUpgradeBlock::kind),
                    createSettingsCodec())
            .apply(i, DeliveryUpgradeBlock::new));
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty CONNECTED = BooleanProperty.of("connected"),
            WATERLOGGED = Properties.WATERLOGGED;
    private static final VoxelShape RANGE_SHAPE = VoxelShapes.union(
            createCuboidShape(0, 14, 0, 16, 16, 16),
            createCuboidShape(.5, 0, .5, 2, 20, 2),
            createCuboidShape(14, 0, .5, 15.5, 20, 2),
            createCuboidShape(.5, 0, 14, 2, 20, 15.5),
            createCuboidShape(14, 0, 14, 15.5, 20, 15.5));
    private static final VoxelShape STORE_SHAPE = createCuboidShape(.5, 0, .5, 15.5, 16, 15.5);
    private static final VoxelShape CRANE_SHAPE =
            VoxelShapes.union(createCuboidShape(5, 0, 5, 11, 20, 11), createCuboidShape(1, 17, 1, 15, 21, 15));
    private final Kind kind;

    public DeliveryUpgradeBlock(Kind kind, Settings settings) {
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
    protected void appendProperties(StateManager.Builder<Block, BlockState> b) {
        b.add(FACING, CONNECTED, WATERLOGGED);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext c) {
        BlockState state = getDefaultState()
                .with(FACING, c.getHorizontalPlayerFacing().getOpposite())
                .with(WATERLOGGED, c.getWorld().getFluidState(c.getBlockPos()).getFluid() == Fluids.WATER);
        for (Direction f :
                new Direction[] {state.get(FACING), Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            BlockState candidate = state.with(FACING, f);
            if (DeliveryUpgrades.owner(c.getWorld(), c.getBlockPos(), candidate) != null)
                return candidate.with(CONNECTED, true);
        }
        return state;
    }

    @Override
    protected BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState s, BlockView w, BlockPos p, ShapeContext c) {
        return switch (kind) {
            case RANGE -> RANGE_SHAPE;
            case STORAGE -> STORE_SHAPE;
            case CRANE -> CRANE_SHAPE;
        };
    }

    @Override
    protected BlockState rotate(BlockState s, BlockRotation r) {
        return s.with(FACING, r.rotate(s.get(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState s, BlockMirror m) {
        return s.rotate(m.getRotation(s.get(FACING)));
    }

    @Override
    protected FluidState getFluidState(BlockState s) {
        return s.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(s);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState s, Direction d, BlockState n, WorldAccess w, BlockPos p, BlockPos np) {
        if (s.get(WATERLOGGED)) w.scheduleFluidTick(p, Fluids.WATER, Fluids.WATER.getTickRate(w));
        w.scheduleBlockTick(p, this, 1);
        return w instanceof World actual ? s.with(CONNECTED, DeliveryUpgrades.owner(actual, p, s) != null) : s;
    }

    private static void invalidateOwner(World world, BlockPos pos, BlockState state) {
        BlockPos owner = DeliveryUpgrades.owner(world, pos, state);
        if (owner != null && world.getBlockEntity(owner) instanceof RiverDeliveryLandingBlockEntity landing)
            landing.invalidateLayout();
    }

    @Override
    protected void onBlockAdded(BlockState s, World w, BlockPos p, BlockState old, boolean notify) {
        super.onBlockAdded(s, w, p, old, notify);
        invalidateOwner(w, p, s);
        if (!w.isClient) w.scheduleBlockTick(p, this, 1);
    }

    @Override
    protected void scheduledTick(BlockState s, ServerWorld w, BlockPos p, Random random) {
        boolean connected = DeliveryUpgrades.owner(w, p, s) != null;
        if (s.get(CONNECTED) != connected) w.setBlockState(p, s.with(CONNECTED, connected), Block.NOTIFY_ALL);
        w.scheduleBlockTick(p, this, 40);
    }

    @Override
    public void onPlaced(World w, BlockPos p, BlockState s, LivingEntity entity, ItemStack stack) {
        super.onPlaced(w, p, s, entity, stack);
        if (!w.isClient && entity instanceof PlayerEntity player)
            player.sendMessage(
                    Text.literal(DeliveryUpgrades.owner(w, p, s) == null ? placementText() : connectedText()), true);
    }

    private String placementText() {
        return switch (kind) {
            case RANGE -> "Place this turret roof directly above a Delivery Landing or Wagon Depot.";
            case STORAGE -> "Place the cargo store directly behind a Delivery Landing or Wagon Depot.";
            case CRANE -> "Place the loading crane above the attached rear cargo store.";
        };
    }

    private String connectedText() {
        return switch (kind) {
            case RANGE -> "Range tower connected: outgoing routes may follow up to " + RiverDeliveryRoute.MAX_STEPS
                    + " route steps.";
            case STORAGE -> "Cargo store connected: 27 additional real cargo slots.";
            case CRANE -> "Loading crane connected: faster pickup and storage handling.";
        };
    }

    @Override
    protected ActionResult onUse(BlockState s, World w, BlockPos p, PlayerEntity player, BlockHitResult hit) {
        if (!w.isClient) {
            if (kind == Kind.STORAGE && w.getBlockEntity(p) instanceof DeliveryCargoStoreBlockEntity store)
                player.openHandledScreen(store);
            player.sendMessage(
                    Text.literal(DeliveryUpgrades.owner(w, p, s) == null ? placementText() : connectedText()), true);
        }
        return ActionResult.success(w.isClient);
    }

    @Nullable
    @Override
    public BlockEntity createBlockEntity(BlockPos p, BlockState s) {
        return kind == Kind.STORAGE ? new DeliveryCargoStoreBlockEntity(p, s) : null;
    }

    @Override
    protected void onStateReplaced(BlockState s, World w, BlockPos p, BlockState next, boolean moved) {
        if (!s.isOf(next.getBlock())) {
            invalidateOwner(w, p, s);
            if (w.getBlockEntity(p) instanceof DeliveryCargoStoreBlockEntity store) {
                ItemScatterer.spawn(w, p, store);
                w.updateComparators(p, this);
            }
            super.onStateReplaced(s, w, p, next, moved);
        }
    }

    @Override
    protected boolean hasComparatorOutput(BlockState s) {
        return kind == Kind.STORAGE;
    }

    @Override
    protected int getComparatorOutput(BlockState s, World w, BlockPos p) {
        return kind == Kind.STORAGE ? ScreenHandler.calculateComparatorOutput(w.getBlockEntity(p)) : 0;
    }
}
