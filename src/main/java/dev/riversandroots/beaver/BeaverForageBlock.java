package dev.riversandroots.beaver;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.*;
import net.minecraft.block.entity.*;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.*;
import org.jetbrains.annotations.Nullable;

/** A placed restoration reward. Its spent state survives collection and reloads. */
public final class BeaverForageBlock extends BlockWithEntity {
    public static final MapCodec<BeaverForageBlock> CODEC = createCodec(BeaverForageBlock::new);
    public static final BooleanProperty SPENT = BooleanProperty.of("spent");
    private static final VoxelShape SHAPE = Block.createCuboidShape(2, 0, 2, 14, 6, 14);

    public BeaverForageBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager.getDefaultState().with(SPENT, false));
    }

    @Override
    public MapCodec<BeaverForageBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(SPENT);
    }

    @Override
    protected BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new BeaverForageBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            World world, BlockState state, BlockEntityType<T> type) {
        return world.isClient ? null : validateTicker(type, BeaverContent.FORAGE_ENTITY, BeaverForageBlockEntity::tick);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState s, BlockView w, BlockPos p, ShapeContext c) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState s, BlockView w, BlockPos p, ShapeContext c) {
        return SHAPE;
    }

    @Override
    protected boolean canPlaceAt(BlockState s, WorldView w, BlockPos p) {
        return w.getFluidState(p).isEmpty()
                && w.getBlockState(p.down()).isSideSolidFullSquare(w, p.down(), Direction.UP);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (placer instanceof PlayerEntity player && world.getBlockEntity(pos) instanceof BeaverForageBlockEntity cache)
            cache.setOwner(player.getUuid());
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!world.isClient && world.getBlockEntity(pos) instanceof BeaverForageBlockEntity cache) {
            String message = cache.interact(player);
            player.sendMessage(Text.literal(message), !cache.planningStopped());
        }
        return ActionResult.success(world.isClient);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState s, Direction d, BlockState other, WorldAccess w, BlockPos p, BlockPos n) {
        return d == Direction.DOWN && !s.canPlaceAt(w, p)
                ? Blocks.AIR.getDefaultState()
                : super.getStateForNeighborUpdate(s, d, other, w, p, n);
    }
}
