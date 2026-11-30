package dev.riversandroots.fishery;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.ItemActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/** Opens the real world-camera planner while the player's body stays beside the chart desk. */
public final class TransportHubBlock extends BlockWithEntity {
    public static final MapCodec<TransportHubBlock> CODEC = createCodec(TransportHubBlock::new);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    private static final VoxelShape SHAPE = VoxelShapes.union(
            createCuboidShape(0, 12, 0, 16, 16, 16),
            createCuboidShape(1, 0, 1, 4, 12, 4),
            createCuboidShape(12, 0, 1, 15, 12, 4),
            createCuboidShape(1, 0, 12, 4, 12, 15),
            createCuboidShape(12, 0, 12, 15, 12, 15));

    public TransportHubBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager.getDefaultState().with(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BlockWithEntity> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        return getDefaultState()
                .with(FACING, context.getHorizontalPlayerFacing().getOpposite());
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
        return SHAPE;
    }

    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new TransportHubBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            World world, BlockState state, BlockEntityType<T> type) {
        return world.isClient
                ? null
                : validateTicker(type, RiverDeliveryContent.HUB_ENTITY, TransportHubBlockEntity::tick);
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
        if (player.isSneaking() && stack.isOf(RiverDeliveryContent.WAYBILL)) {
            return recoverWaybill(stack, world, pos, player)
                    ? ItemActionResult.success(world.isClient)
                    : ItemActionResult.FAIL;
        }
        return ItemActionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    static boolean recoverWaybill(ItemStack stack, World world, BlockPos pos, PlayerEntity player) {
        if (!stack.isOf(RiverDeliveryContent.WAYBILL)
                || !world.getBlockState(pos).isOf(RiverDeliveryContent.HUB)
                || !player.canModifyAt(world, pos)) return false;
        if (!world.isClient) {
            if (!player.getAbilities().creativeMode) {
                stack.decrement(1);
                player.getInventory().offerOrDrop(new ItemStack(Items.PAPER, 2));
                player.getInventory().offerOrDrop(new ItemStack(Items.STRING));
            }
            player.sendMessage(Text.literal("Waybill retired. Plan routes at the Transport Hub."), true);
        }
        return true;
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (player instanceof ServerPlayerEntity server) TransportHubManager.open(server, pos);
        return ActionResult.success(world.isClient);
    }
}
