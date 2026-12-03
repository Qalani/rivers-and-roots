package dev.riversandroots.fishery;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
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

/**
 * A small timber hut whose back is set against a chest, a fishery, a Delivery Landing, a Wagon Depot or their
 * storage. Its door faces the
 * ground where its Coglings wait; a footpath from that doorstep to another hut's is their whole route.
 */
public final class CarrierHutBlock extends BlockWithEntity {
    public static final MapCodec<CarrierHutBlock> CODEC = createCodec(CarrierHutBlock::new);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    /** Walls inset a pixel under eaves that cover the whole block; the same from every side. */
    static final VoxelShape SHAPE =
            VoxelShapes.union(createCuboidShape(1, 0, 1, 15, 11, 15), createCuboidShape(0, 11, 0, 16, 15.5, 16));

    public CarrierHutBlock(Settings settings) {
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

    /**
     * Placed against storage, the hut turns its back to it: first the block the player clicked, then any other
     * eligible neighbour. With none, the door faces the player.
     */
    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        Direction towardPlayer = context.getHorizontalPlayerFacing().getOpposite();
        Direction clicked = context.getSide().getAxis().isHorizontal() ? context.getSide() : towardPlayer;
        for (Direction door : new Direction[] {
            clicked,
            towardPlayer,
            towardPlayer.rotateYClockwise(),
            towardPlayer.rotateYCounterclockwise(),
            towardPlayer.getOpposite()
        })
            if (CarrierStorage.resolve(context.getWorld(), context.getBlockPos(), door) != null)
                return getDefaultState().with(FACING, door);
        return getDefaultState().with(FACING, towardPlayer);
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
    protected BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.rotate(mirror.getRotation(state.get(FACING)));
    }

    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new CarrierHutBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            World world, BlockState state, BlockEntityType<T> type) {
        return world.isClient ? null : validateTicker(type, CarrierContent.HUT_ENTITY, CarrierHutBlockEntity::tick);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (world.isClient || !(world.getBlockEntity(pos) instanceof CarrierHutBlockEntity hut)) return;
        if (stack.contains(DataComponentTypes.CUSTOM_NAME))
            hut.setName(stack.getName().getString());
        if (placer instanceof PlayerEntity player)
            player.sendMessage(Text.literal(placedMessage(world, pos, state)), true);
    }

    static String placedMessage(World world, BlockPos pos, BlockState state) {
        Direction facing = state.get(FACING);
        var storage = CarrierStorage.resolve(world, pos, facing);
        if (storage == null)
            return "Set a Carrier's Hut with its back against a chest, fishery, Catch Store, Delivery Landing, Wagon Depot or Cargo Store.";
        String door = LandRoutes.problem(world, pos.offset(facing));
        return door == null
                ? "Carrier's Hut serving " + storage.kind().description() + ". Its door faces " + facing.asString()
                        + "; hire Coglings by right-clicking it with one."
                : "Attached to " + storage.kind().description() + ", but Coglings cannot stand at the door: " + door
                        + ".";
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
        // A Cogling in hand is handled by the item itself, which hires it here.
        if (stack.getItem() instanceof RiverCrewItem) return ItemActionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return ItemActionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!world.isClient && world.getBlockEntity(pos) instanceof CarrierHutBlockEntity hut)
            player.openHandledScreen(hut);
        return ActionResult.success(world.isClient);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (!state.isOf(next.getBlock())) {
            if (world.getBlockEntity(pos) instanceof CarrierHutBlockEntity hut) hut.decommission();
            super.onStateReplaced(state, world, pos, next, moved);
        }
    }
}
