package dev.riversandroots.content;

import com.mojang.serialization.MapCodec;
import dev.riversandroots.block.ReedBedBlock;
import dev.riversandroots.watershed.WatershedManager;
import net.minecraft.block.*;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.*;
import org.jetbrains.annotations.Nullable;

/** Small emergent plants that survive in shallows or on a moist bank. */
public final class WetlandPlantBlock extends PlantBlock implements Waterloggable, Fertilizable {
    public static final MapCodec<WetlandPlantBlock> CODEC = createCodec(WetlandPlantBlock::new);
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    private static final VoxelShape OUTLINE = Block.createCuboidShape(2, 0, 2, 14, 15, 14);

    public WetlandPlantBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState().with(WATERLOGGED, false));
    }

    @Override
    public MapCodec<WetlandPlantBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(WATERLOGGED);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return OUTLINE;
    }

    @Override
    public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        FluidState fluid = context.getWorld().getFluidState(context.getBlockPos());
        if (!fluid.isEmpty() && !(fluid.isIn(FluidTags.WATER) && fluid.isStill())) return null;
        BlockState state = getDefaultState().with(WATERLOGGED, fluid.isIn(FluidTags.WATER));
        return state.canPlaceAt(context.getWorld(), context.getBlockPos()) ? state : null;
    }

    @Override
    protected boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        return world.getBlockState(pos.down()).isIn(ReedBedBlock.SUBSTRATES)
                && world.getFluidState(pos.up()).isEmpty()
                && (state.get(WATERLOGGED) || ReedBedBlock.hasWaterContact(world, pos));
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
        // AIR is the destruction sentinel: vanilla breaks and drops the plant,
        // preserving contained water instead of silently replacing the block.
        return state.canPlaceAt(world, pos) ? state : Blocks.AIR.getDefaultState();
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    public ItemStack tryDrainFluid(@Nullable PlayerEntity player, WorldAccess world, BlockPos pos, BlockState state) {
        if (!state.get(WATERLOGGED)) return ItemStack.EMPTY;
        BlockState drained = state.with(WATERLOGGED, false);
        world.setBlockState(pos, drained, Block.NOTIFY_ALL);
        if (!drained.canPlaceAt(world, pos)) world.breakBlock(pos, true);
        return new ItemStack(Items.WATER_BUCKET);
    }

    @Override
    protected void randomTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        if (!state.canPlaceAt(world, pos)) world.breakBlock(pos, true);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (world instanceof ServerWorld server) WatershedManager.requestRescan(server, pos);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        super.onStateReplaced(state, world, pos, next, moved);
        if (!next.isOf(this) && world instanceof ServerWorld server) WatershedManager.requestRescan(server, pos);
    }

    @Override
    public boolean isFertilizable(WorldView world, BlockPos pos, BlockState state) {
        return state.canPlaceAt(world, pos);
    }

    @Override
    public boolean canGrow(World world, Random random, BlockPos pos, BlockState state) {
        return true;
    }

    @Override
    public void grow(ServerWorld world, Random random, BlockPos pos, BlockState state) {
        if (state.canPlaceAt(world, pos)) Block.dropStack(world, pos, new ItemStack(this));
    }
}
