package dev.riversandroots.fishery;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.*;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;

/** A one-block waterlogged cargo deck. Its front must face an open surface-water column. */
public final class RiverDeliveryLandingBlock extends BlockWithEntity implements Waterloggable {
    public static final MapCodec<RiverDeliveryLandingBlock> CODEC = createCodec(RiverDeliveryLandingBlock::new);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    private static final VoxelShape SHAPE = VoxelShapes.union(
            createCuboidShape(0, 16, 0, 16, 18, 16),
            createCuboidShape(.5, 0, .5, 2.2, 23.2, 2.2),
            createCuboidShape(13.8, 0, .5, 15.5, 23.2, 2.2),
            createCuboidShape(.5, 0, 13.8, 2.2, 23.2, 15.5),
            createCuboidShape(13.8, 0, 13.8, 15.5, 23.2, 15.5));

    public RiverDeliveryLandingBlock(Settings settings) {
        super(settings);
        setDefaultState(
                stateManager.getDefaultState().with(FACING, Direction.NORTH).with(WATERLOGGED, false));
    }

    @Override
    protected MapCodec<? extends BlockWithEntity> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, WATERLOGGED);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        Direction front = context.getHorizontalPlayerFacing();
        // A player standing on the bank looks towards the berth, rather than back at the bank.
        for (Direction candidate :
                new Direction[] {front, front.rotateYClockwise(), front.rotateYCounterclockwise(), front.getOpposite()
                }) {
            if (clearLaunch(context.getWorld(), context.getBlockPos().offset(candidate))) {
                front = candidate;
                break;
            }
        }
        return getDefaultState()
                .with(FACING, front)
                .with(
                        WATERLOGGED,
                        context.getWorld().getFluidState(context.getBlockPos()).getFluid() == Fluids.WATER);
    }
    /** Bounded placement hint shared by client prediction and server placement; never obtains missing chunks. */
    private static boolean clearLaunch(World world, BlockPos pos) {
        if (!FisheryUpgrades.loaded(world, pos)) return false;
        BlockState state = world.getBlockState(pos);
        return (state.isOf(Blocks.WATER)
                        || state.getBlock() instanceof dev.riversandroots.beaver.engineering.BeaverPoolWaterBlock)
                && state.getFluidState().isIn(FluidTags.WATER)
                && state.getCollisionShape(world, pos).isEmpty()
                && world.getBlockState(pos.up()).isAir()
                && world.getBlockState(pos.up(2))
                        .getCollisionShape(world, pos.up(2))
                        .isEmpty();
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (!world.isClient && placer instanceof PlayerEntity player) {
            String direction = state.get(FACING).asString();
            player.sendMessage(
                    Text.literal(
                            clearLaunch(world, pos.offset(state.get(FACING)))
                                    ? "Landing ready: the copper arrow and teal edge face " + direction
                                            + ", towards the skiff berth."
                                    : "The copper arrow points " + direction
                                            + ". Its teal front edge needs open surface water for skiffs."),
                    true);
        }
    }

    @Override
    protected BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPE;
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
        return super.getStateForNeighborUpdate(state, direction, neighbor, world, pos, neighborPos);
    }

    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new RiverDeliveryLandingBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            World world, BlockState state, BlockEntityType<T> type) {
        return world.isClient
                ? null
                : validateTicker(type, RiverDeliveryContent.LANDING_ENTITY, RiverDeliveryLandingBlockEntity::tick);
    }

    @Override
    protected ItemActionResult onUseWithItem(
            ItemStack stack,
            BlockState state,
            World world,
            BlockPos pos,
            PlayerEntity player,
            Hand hand,
            BlockHitResult hit) {
        if (stack.isOf(RiverDeliveryContent.WAYBILL) || stack.getItem() instanceof RiverCrewItem)
            return ItemActionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (stack.getItem() instanceof net.minecraft.item.BlockItem item
                && (item.getBlock() instanceof DeliveryUpgradeBlock || item.getBlock() == FisheryContent.DOCK))
            return ItemActionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (player.isSneaking() && !stack.isEmpty()) {
            if (!player.canModifyAt(world, pos)) return ItemActionResult.FAIL;
            if (!world.isClient && world.getBlockEntity(pos) instanceof RiverDeliveryLandingBlockEntity landing) {
                landing.setFilter(stack);
                player.sendMessage(Text.literal("Delivery filter: ").append(stack.getName()), true);
            }
            return ItemActionResult.success(world.isClient);
        }
        return ItemActionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!world.isClient && world.getBlockEntity(pos) instanceof RiverDeliveryLandingBlockEntity landing) {
            if (player.isSneaking()) {
                if (!player.canModifyAt(world, pos)) return ActionResult.FAIL;
                landing.setFilter(ItemStack.EMPTY);
                player.sendMessage(Text.literal("Delivery filter cleared: any cargo."), true);
            } else player.openHandledScreen(landing);
        }
        return ActionResult.success(world.isClient);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (!state.isOf(next.getBlock())) {
            if (world.getBlockEntity(pos) instanceof RiverDeliveryLandingBlockEntity landing) {
                landing.decommission();
                ItemScatterer.spawn(world, pos, landing);
                world.updateComparators(pos, this);
            }
            super.onStateReplaced(state, world, pos, next, moved);
        }
    }

    @Override
    protected boolean hasComparatorOutput(BlockState state) {
        return true;
    }

    @Override
    protected int getComparatorOutput(BlockState state, World world, BlockPos pos) {
        return ScreenHandler.calculateComparatorOutput(world.getBlockEntity(pos));
    }
}
