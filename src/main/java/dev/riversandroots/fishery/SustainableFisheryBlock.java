package dev.riversandroots.fishery;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.ItemActionResult;
import net.minecraft.util.ItemScatterer;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldView;

/** A dry bank station. Its collectors travel along surveyed water, never through land. */
public final class SustainableFisheryBlock extends BlockWithEntity {
    public static final MapCodec<SustainableFisheryBlock> CODEC =
            RecordCodecBuilder.mapCodec(instance -> instance.group(
                            com.mojang.serialization.Codec.intRange(1, 4)
                                    .fieldOf("tier")
                                    .forGetter(SustainableFisheryBlock::tier),
                            createSettingsCodec())
                    .apply(instance, SustainableFisheryBlock::new));
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    private static final VoxelShape SHAPE = VoxelShapes.union(
            Block.createCuboidShape(0, 0, 0, 16, 3, 16),
            Block.createCuboidShape(3, 3, 3, 13, 14, 13),
            Block.createCuboidShape(1, 3, 1, 3, 16, 3),
            Block.createCuboidShape(13, 3, 1, 15, 16, 3),
            Block.createCuboidShape(1, 3, 13, 3, 16, 15),
            Block.createCuboidShape(13, 3, 13, 15, 16, 15));
    private final int tier;

    public SustainableFisheryBlock(int tier, Settings settings) {
        super(settings);
        this.tier = Math.clamp(tier, 1, 4);
        setDefaultState(stateManager.getDefaultState().with(FACING, Direction.NORTH));
    }

    public int tier() {
        return tier;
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
    protected boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        return world.getFluidState(pos).isEmpty()
                && !world.getBlockState(pos.down())
                        .getCollisionShape(world, pos.down())
                        .isEmpty();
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
        return new SustainableFisheryBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            World world, BlockState state, BlockEntityType<T> type) {
        return world.isClient
                ? null
                : validateTicker(type, FisheryContent.BLOCK_ENTITY, SustainableFisheryBlockEntity::tick);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (!world.isClient && world.getBlockEntity(pos) instanceof SustainableFisheryBlockEntity fishery)
            fishery.requestRebind();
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
        if (stack.isOf(FisheryContent.CREW_ITEM)) {
            if (!world.isClient && world.getBlockEntity(pos) instanceof SustainableFisheryBlockEntity fishery)
                fishery.installCrew(player, hand);
            return ItemActionResult.success(world.isClient);
        }
        return super.onUseWithItem(stack, state, world, pos, player, hand, hit);
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!world.isClient && world.getBlockEntity(pos) instanceof SustainableFisheryBlockEntity fishery) {
            if (player.isSneaking()) {
                fishery.requestRebind();
                player.sendMessage(Text.literal("Reconnecting this fishery to a nearby River Survey Table."), true);
            } else {
                player.openHandledScreen(fishery);
                if (!fishery.active()) player.sendMessage(Text.literal(fishery.status()), true);
            }
        }
        return ActionResult.success(world.isClient);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (!state.isOf(next.getBlock())) {
            if (world.getBlockEntity(pos) instanceof SustainableFisheryBlockEntity fishery) {
                ItemScatterer.spawn(world, pos, fishery);
                world.updateComparators(pos, this);
                FisheryManager.forget(world, pos);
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
