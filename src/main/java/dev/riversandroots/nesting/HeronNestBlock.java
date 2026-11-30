package dev.riversandroots.nesting;

import com.mojang.serialization.MapCodec;
import dev.riversandroots.entity.HeronEntity;
import net.minecraft.block.*;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.BatEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldEvents;
import net.minecraft.world.WorldView;
import net.minecraft.world.event.GameEvent;

/** Low dry nest; eggs remain world state and never copy into the dropped item. */
public final class HeronNestBlock extends BlockWithEntity {
    public static final MapCodec<HeronNestBlock> CODEC = createCodec(HeronNestBlock::new);
    public static final IntProperty EGGS = IntProperty.of("eggs", 0, 2);
    public static final IntProperty HATCH = IntProperty.of("hatch", 0, 2);
    private static final VoxelShape BASE = Block.createCuboidShape(1, 0, 1, 15, 3, 15);
    private static final VoxelShape WITH_EGGS = Block.createCuboidShape(1, 0, 1, 15, 8, 15);

    public HeronNestBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager.getDefaultState().with(EGGS, 0).with(HATCH, 0));
    }

    @Override
    public MapCodec<HeronNestBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(EGGS, HATCH);
    }

    @Override
    protected BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new HeronNestBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            World world, BlockState state, BlockEntityType<T> type) {
        return world.isClient ? null : validateTicker(type, Nesting.NEST_ENTITY, HeronNestBlockEntity::tick);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return state.get(EGGS) == 0 ? BASE : WITH_EGGS;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return BASE;
    }

    @Override
    protected boolean canPlaceAt(BlockState state, WorldView world, BlockPos pos) {
        return world.getFluidState(pos).isEmpty()
                && world.getBlockState(pos.down()).isSideSolidFullSquare(world, pos.down(), Direction.UP);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighborState,
            WorldAccess world,
            BlockPos pos,
            BlockPos neighborPos) {
        return direction == Direction.DOWN && !state.canPlaceAt(world, pos)
                ? Blocks.AIR.getDefaultState()
                : super.getStateForNeighborUpdate(state, direction, neighborState, world, pos, neighborPos);
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!world.isClient && world.getBlockEntity(pos) instanceof HeronNestBlockEntity nest) {
            String description = state.get(EGGS) == 0
                    ? "Empty heron nest. Feed two nearby adult herons raw cod or salmon."
                    : state.get(EGGS) + " heron egg(s) · " + nest.getIncubationPercent()
                            + "% incubated. Parents must stay nearby.";
            if (!Nesting.nearWater(world, pos)) description += " Move this nest within four blocks of water.";
            player.sendMessage(Text.literal(description), true);
        }
        return ActionResult.success(world.isClient);
    }

    @Override
    public void onSteppedOn(World world, BlockPos pos, BlockState state, Entity entity) {
        if (!entity.bypassesSteppingEffects()) tryTrample(world, pos, state, entity, 100);
        super.onSteppedOn(world, pos, state, entity);
    }

    @Override
    public void onLandedUpon(World world, BlockState state, BlockPos pos, Entity entity, float fallDistance) {
        // Vanilla turtle eggs use a 1/3 landing chance and exempt zombies here;
        // ordinary footsteps have a 1/100 chance. Sneaking protects footsteps.
        if (!(entity instanceof ZombieEntity)) tryTrample(world, pos, state, entity, 3);
        super.onLandedUpon(world, state, pos, entity, fallDistance);
    }

    @Override
    public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
        Nesting.alertParents(world, pos, player);
        return super.onBreak(world, pos, state, player);
    }

    private void tryTrample(World world, BlockPos pos, BlockState state, Entity entity, int chance) {
        if (world.isClient
                || state.get(EGGS) == 0
                || !(entity instanceof LivingEntity)
                || entity instanceof HeronEntity
                || entity instanceof BatEntity
                || !(entity instanceof PlayerEntity) && !world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)
                || world.random.nextInt(chance) != 0) return;
        if (entity instanceof PlayerEntity player) Nesting.alertParents(world, pos, player);
        int remaining = state.get(EGGS) - 1;
        world.setBlockState(
                pos, state.with(EGGS, remaining).with(HATCH, remaining == 0 ? 0 : state.get(HATCH)), Block.NOTIFY_ALL);
        world.playSound(null, pos, SoundEvents.ENTITY_TURTLE_EGG_BREAK, SoundCategory.BLOCKS, .7F, 1.05F);
        world.syncWorldEvent(WorldEvents.BLOCK_BROKEN, pos, Block.getRawIdFromState(state));
        world.emitGameEvent(entity, GameEvent.BLOCK_CHANGE, pos);
    }
}
