package dev.riversandroots.block;

import com.mojang.serialization.MapCodec;
import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.watershed.WatershedManager;
import net.minecraft.block.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldView;
import org.jetbrains.annotations.Nullable;

/**
 * An emergent, two-block plant. Only the lower half can be waterlogged.
 * Collision is deliberately dynamic: boats are stopped, living creatures wade through.
 */
public final class ReedBedBlock extends TallPlantBlock implements Waterloggable {
    public static final MapCodec<ReedBedBlock> CODEC = createCodec(ReedBedBlock::new);
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    public static final TagKey<Block> SUBSTRATES = TagKey.of(RegistryKeys.BLOCK,
            RiversAndRoots.id("reed_substrates"));

    private static final VoxelShape OUTLINE = VoxelShapes.union(
            Block.createCuboidShape(2, 0, 2, 6, 16, 6),
            Block.createCuboidShape(9, 0, 3, 13, 16, 7),
            Block.createCuboidShape(5, 0, 9, 10, 16, 14));

    public ReedBedBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState()
                .with(HALF, DoubleBlockHalf.LOWER).with(WATERLOGGED, false));
    }

    @Override
    public MapCodec<ReedBedBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(WATERLOGGED);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos,
                                         ShapeContext context) {
        return OUTLINE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos,
                                           ShapeContext context) {
        // ChestBoatEntity also extends BoatEntity. The empty fallback is important for
        // living-entity movement and vanilla's source-water fishing check.
        return context instanceof EntityShapeContext entityContext
                && entityContext.getEntity() instanceof BoatEntity
                ? VoxelShapes.fullCube() : VoxelShapes.empty();
    }

    @Override
    protected void onEntityCollision(BlockState state, World world, BlockPos pos, Entity entity) {
        if (!world.isClient && entity instanceof LivingEntity living
                &&!dev.riversandroots.content.RiverkeeperEquipment.reedProtection(living)) {
            StatusEffectInstance existing = living.getStatusEffect(StatusEffects.SLOWNESS);
            // Apply on first contact, including a player crossing the block in
            // fewer than ten ticks. Refresh by remaining duration instead of an
            // entity-age modulo, and preserve stronger or infinite potion effects.
            if (existing == null || (existing.getAmplifier() == 0 && existing.isDurationBelow(10))) {
                living.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS,
                        25, 0, false, false, true));
            }
        }
    }

    @Override
    public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        World world = context.getWorld();
        BlockPos pos = context.getBlockPos();
        FluidState fluid = world.getFluidState(pos);
        if (pos.getY() >= world.getTopY() - 1
                || !world.getBlockState(pos.up()).canReplace(context)
                || !world.getFluidState(pos.up()).isEmpty()
                || (!fluid.isEmpty() && !(fluid.isIn(FluidTags.WATER) && fluid.isStill()))) {
            return null;
        }
        BlockState state = getDefaultState().with(WATERLOGGED, fluid.isIn(FluidTags.WATER));
        return state.canPlaceAt(world, pos) ? state : null;
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer,
                         ItemStack itemStack) {
        world.setBlockState(pos.up(), getDefaultState().with(HALF, DoubleBlockHalf.UPPER),
                Block.NOTIFY_ALL);
        requestHabitatUpdate(world, pos);
    }

    @Override
    protected boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        if (state.get(HALF) == DoubleBlockHalf.UPPER) {
            BlockState below = world.getBlockState(pos.down());
            return below.isOf(this) && below.get(HALF) == DoubleBlockHalf.LOWER;
        }
        return world.getBlockState(pos.down()).isIn(SUBSTRATES)
                && (state.get(WATERLOGGED) || hasWaterContact(world, pos));
    }

    public static boolean hasWaterContact(WorldView world, BlockPos pos) {
        if (world.getFluidState(pos).isIn(FluidTags.WATER)) return true;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            // Supports both an immersed base and reeds on the adjacent bank.
            if (world.getFluidState(pos.offset(direction)).isIn(FluidTags.WATER)
                    || world.getFluidState(pos.down().offset(direction)).isIn(FluidTags.WATER)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected BlockState getStateForNeighborUpdate(BlockState state, Direction direction,
            BlockState neighborState, WorldAccess world, BlockPos pos, BlockPos neighborPos) {
        if (state.get(WATERLOGGED)) {
            world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        }
        boolean lower = state.get(HALF) == DoubleBlockHalf.LOWER;
        if (direction == (lower ? Direction.UP : Direction.DOWN)
                && (!neighborState.isOf(this) || neighborState.get(HALF) == state.get(HALF))) {
            return destroyedState();
        }
        if (!state.canPlaceAt(world, pos)) return destroyedState();
        return state;
    }

    private static BlockState destroyedState() {
        // AIR is vanilla's neighbor-update destruction sentinel. Block.replace
        // then calls breakBlock, which both drops the lower-half item and restores
        // this state's contained water. Returning WATER directly would skip drops.
        return Blocks.AIR.getDefaultState();
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    public boolean canFillWithFluid(@Nullable PlayerEntity player, BlockView world, BlockPos pos,
                                    BlockState state, Fluid fluid) {
        return state.get(HALF) == DoubleBlockHalf.LOWER
                && Waterloggable.super.canFillWithFluid(player, world, pos, state, fluid);
    }

    @Override
    public boolean tryFillWithFluid(WorldAccess world, BlockPos pos, BlockState state,
                                    FluidState fluidState) {
        return state.get(HALF) == DoubleBlockHalf.LOWER
                && Waterloggable.super.tryFillWithFluid(world, pos, state, fluidState);
    }

    @Override
    public ItemStack tryDrainFluid(@Nullable PlayerEntity player, WorldAccess world, BlockPos pos,
                                   BlockState state) {
        if (state.get(HALF) != DoubleBlockHalf.LOWER || !state.get(WATERLOGGED)) {
            return ItemStack.EMPTY;
        }
        BlockState drained = state.with(WATERLOGGED, false);
        world.setBlockState(pos, drained, Block.NOTIFY_ALL);
        // The Waterloggable default tests the OLD state after draining. This
        // plant's survival rule uses WATERLOGGED, so test the drained state.
        if (!drained.canPlaceAt(world, pos)) world.breakBlock(pos, true);
        return new ItemStack(Items.WATER_BUCKET);
    }

    @Override
    protected void randomTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        // Bank water can sit diagonally below the plant, so drying it does not
        // always deliver a direct neighbor update to the reed itself.
        if (!state.canPlaceAt(world, pos)) world.breakBlock(pos, true);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos,
                                   BlockState newState, boolean moved) {
        super.onStateReplaced(state, world, pos, newState, moved);
        if (!newState.isOf(this)) requestHabitatUpdate(world, pos);
    }

    private static void requestHabitatUpdate(World world, BlockPos pos) {
        if (world instanceof ServerWorld serverWorld) {
            WatershedManager.requestRescan(serverWorld, pos);
        }
    }
}
