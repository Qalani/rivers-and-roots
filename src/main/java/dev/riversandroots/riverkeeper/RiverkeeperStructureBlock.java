package dev.riversandroots.riverkeeper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.block.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

/** Atomic, water-preserving structures. Ownership is recoverable from saved block states. */
public abstract class RiverkeeperStructureBlock extends Block implements Waterloggable {
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final Map<World, Set<Long>> CHANGING = new WeakHashMap<>();
    private static boolean recoveryRegistered;

    protected RiverkeeperStructureBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager
                .getDefaultState()
                .with(FACING, Direction.NORTH)
                .with(partProperty(), 0)
                .with(WATERLOGGED, false));
    }

    public abstract IntProperty partProperty();

    public abstract RiverkeeperStructureGeometry.Layout layout();
    /** Empty doorway/room cells may be required for use without becoming owned blocks. */
    protected boolean hasClearInterior(World world, BlockPos core, Direction facing) {
        return true;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, partProperty(), WATERLOGGED);
    }

    /** Where the core goes for a structure placed at {@code clicked}; by default the clicked cell itself. */
    public BlockPos placementCore(BlockPos clicked, Direction facing) {
        return clicked;
    }

    @Override
    public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        Direction facing = context.getHorizontalPlayerFacing().getOpposite();
        BlockPos core = placementCore(context.getBlockPos(), facing);
        return canPlaceStructure(context.getWorld(), core, facing, context.getPlayer())
                ? partState(0, facing, context.getWorld().getBlockState(core))
                : null;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return layout().shape(state.get(partProperty()), state.get(FACING));
    }

    @Override
    protected VoxelShape getCameraCollisionShape(
            BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return getOutlineShape(state, world, pos, context);
    }

    @Override
    protected VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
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

    public final BlockPos corePos(BlockState state, BlockPos pos) {
        return pos.subtract(layout().offset(state.get(partProperty()), state.get(FACING)));
    }

    public final boolean matches(BlockState state, int part, Direction facing) {
        return state.isOf(this) && state.get(partProperty()) == part && state.get(FACING) == facing;
    }

    /** Checks all cells before any write, including entity bodies and protected build limits. */
    public final boolean canPlaceStructure(
            World world, BlockPos core, Direction facing, @Nullable PlayerEntity player) {
        for (int part = 0; part < layout().size(); part++) {
            BlockPos pos = core.add(layout().offset(part, facing));
            if (!loaded(world, pos)
                    || !world.isInBuildLimit(pos)
                    || !world.getWorldBorder().contains(pos)) return false;
        }
        if (!hasClearInterior(world, core, facing)) return false;
        for (int part = 0; part < layout().size(); part++) {
            BlockPos pos = core.add(layout().offset(part, facing));
            BlockState previous = world.getBlockState(pos);
            // Never clear a plant, inventory, another structure or a player's block.
            if (!previous.isAir()
                    && !(previous.isOf(Blocks.WATER) && previous.getFluidState().isStill())) return false;
            if (player != null && !world.canPlayerModifyAt(player, pos)) return false;
            if (!world.canPlace(partState(part, facing, previous), pos, ShapeContext.absent())) return false;
        }
        return isCarried(world, core, facing, player);
    }

    /** Whether the structure would stand where it is put; checked last, so it may tell the player why not. */
    protected boolean isCarried(World world, BlockPos core, Direction facing, @Nullable PlayerEntity player) {
        return true;
    }

    /** Called by the BlockItem, so a failed footprint does not consume an item or leave a core. */
    public final boolean placeStructure(World world, BlockPos core, Direction facing, @Nullable PlayerEntity player) {
        if (!canPlaceStructure(world, core, facing, player)) return false;
        Set<Long> changing = CHANGING.computeIfAbsent(world, w -> new HashSet<>());
        if (!changing.add(core.asLong())) return false;
        List<BlockPos> written = new ArrayList<>();
        List<BlockState> originals = new ArrayList<>();
        try {
            // The complete ownership footprint is loaded and replaceable. Keep exact
            // source states for rollback should a world implementation reject a write.
            for (int part = 0; part < layout().size(); part++) {
                BlockPos pos = core.add(layout().offset(part, facing));
                BlockState previous = world.getBlockState(pos);
                if (!world.setBlockState(pos, partState(part, facing, previous), FLAGS)) {
                    for (int n = written.size() - 1; n >= 0; n--)
                        world.setBlockState(written.get(n), originals.get(n), FLAGS);
                    return false;
                }
                written.add(pos);
                originals.add(previous);
            }
            if (world instanceof ServerWorld server) {
                RiverkeeperStructureState data = RiverkeeperStructureState.get(server);
                if (data.pending.remove(core.asLong()) != null) data.markDirty();
            }
            for (int n = 0; n < written.size(); n++) notifyLoadedNeighbors(world, written.get(n), originals.get(n));
            return true;
        } finally {
            release(world, core, changing);
        }
    }

    private BlockState partState(int part, Direction facing, BlockState previous) {
        return getDefaultState()
                .with(partProperty(), part)
                .with(FACING, facing)
                .with(WATERLOGGED, previous.isOf(Blocks.WATER));
    }

    static boolean loaded(World world, BlockPos pos) {
        return world instanceof ServerWorld server
                ? server.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null
                : world.isChunkLoaded(pos);
    }

    private static void notifyLoadedNeighbors(World world, BlockPos pos, BlockState old) {
        BlockState current = world.getBlockState(pos);
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.offset(direction);
            if (!loaded(world, neighbor)) continue;
            world.updateNeighbor(world.getBlockState(neighbor), neighbor, old.getBlock(), pos, false);
            world.replaceWithStateForNeighborUpdate(direction.getOpposite(), current, neighbor, pos, FLAGS, 512);
        }
    }

    private static boolean replaceLoaded(ServerWorld world, BlockPos pos, BlockState state) {
        if (!loaded(world, pos)) return false;
        BlockState previous = world.getBlockState(pos);
        if (!world.setBlockState(pos, state, FLAGS)) return false;
        notifyLoadedNeighbors(world, pos, previous);
        return true;
    }

    private static void release(World world, BlockPos core, Set<Long> changing) {
        changing.remove(core.asLong());
        if (changing.isEmpty()) CHANGING.remove(world);
    }

    @Override
    protected List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder context) {
        return state.get(partProperty()) == 0 ? super.getDroppedStacks(state, context) : List.of();
    }

    @Override
    public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
        if (world instanceof ServerWorld server && state.get(partProperty()) != 0)
            dismantle(server, corePos(state, pos), state.get(FACING), pos, !player.isCreative(), player);
        return super.onBreak(world, pos, state, player);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (world instanceof ServerWorld server
                && (!next.isOf(this)
                        || state.get(partProperty()) != next.get(partProperty())
                        || state.get(FACING) != next.get(FACING)))
            dismantle(server, corePos(state, pos), state.get(FACING), pos, state.get(partProperty()) != 0, null);
        super.onStateReplaced(state, world, pos, next, moved);
    }

    private void dismantle(
            ServerWorld world,
            BlockPos core,
            Direction facing,
            @Nullable BlockPos removed,
            boolean drop,
            @Nullable Entity cause) {
        Set<Long> changing = CHANGING.computeIfAbsent(world, w -> new HashSet<>());
        if (!changing.add(core.asLong())) return;
        try {
            if (!loaded(world, core)) {
                var data = RiverkeeperStructureState.get(world);
                var request = new RiverkeeperStructureState.Dismantle(
                        Registries.BLOCK.getId(this).getPath(), facing, drop);
                if (data.pending.putIfAbsent(core.asLong(), request) == null) data.markDirty();
            } else if (!core.equals(removed)) {
                BlockState original = world.getBlockState(core);
                if (matches(original, 0, facing)
                        && replaceLoaded(world, core, original.getFluidState().getBlockState())
                        && drop) Block.dropStacks(original, world, core, null, cause, ItemStack.EMPTY);
            }
            for (int part = 1; part < layout().size(); part++) {
                BlockPos pos = core.add(layout().offset(part, facing));
                if (pos.equals(removed) || !loaded(world, pos)) continue;
                BlockState state = world.getBlockState(pos);
                if (matches(state, part, facing))
                    replaceLoaded(world, pos, state.getFluidState().getBlockState());
            }
        } finally {
            release(world, core, changing);
        }
    }

    @Override
    protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        super.onBlockAdded(state, world, pos, old, notify);
        if (!world.isClient) world.scheduleBlockTick(pos, this, 2);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighbor,
            WorldAccess world,
            BlockPos pos,
            BlockPos other) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        if (!world.isClient()) world.scheduleBlockTick(pos, this, 2);
        return state;
    }

    @Override
    protected void scheduledTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        validateLoadedStructure(world, pos, state);
    }

    /** Also used after chunk loading. Never pulls an absent core or companion into memory. */
    final void validateLoadedStructure(ServerWorld world, BlockPos pos, BlockState state) {
        if (!state.isOf(this) || !loaded(world, pos)) return;
        BlockPos core = corePos(state, pos);
        Direction facing = state.get(FACING);
        if (!loaded(world, core)) return;
        var data = RiverkeeperStructureState.get(world);
        var pending = data.pending.get(core.asLong());
        if (pending != null) {
            if (pending.block().equals(Registries.BLOCK.getId(this).getPath())
                    && matches(world.getBlockState(core), 0, pending.facing())) {
                dismantle(world, core, pending.facing(), null, pending.drop(), null);
                if (matches(world.getBlockState(core), 0, pending.facing())) world.scheduleBlockTick(core, this, 100);
                else {
                    data.pending.remove(core.asLong());
                    data.markDirty();
                }
                return;
            }
            data.pending.remove(core.asLong());
            data.markDirty();
        }
        if (!matches(world.getBlockState(core), 0, facing)) {
            // A replacement belongs to somebody else. Clear only this orphan.
            Set<Long> changing = CHANGING.computeIfAbsent(world, w -> new HashSet<>());
            changing.add(core.asLong());
            try {
                replaceLoaded(world, pos, state.getFluidState().getBlockState());
            } finally {
                release(world, core, changing);
            }
            return;
        }
        if (state.get(partProperty()) != 0) {
            world.scheduleBlockTick(core, this, 2);
            return;
        }
        for (int part = 1; part < layout().size(); part++) {
            BlockPos companion = core.add(layout().offset(part, facing));
            if (loaded(world, companion) && !matches(world.getBlockState(companion), part, facing)) {
                dismantle(world, core, facing, null, true, null);
                return;
            }
        }
    }

    static void registerRecovery() {
        if (recoveryRegistered) return;
        recoveryRegistered = true;
        ServerChunkEvents.CHUNK_LOAD.register(
                (world, chunk) -> world.getServer().execute(() -> {
                    if (world.getChunkManager().getWorldChunk(chunk.getPos().x, chunk.getPos().z) != chunk) return;
                    var sections = chunk.getSectionArray();
                    for (int section = 0; section < sections.length; section++) {
                        var contents = sections[section];
                        if (contents.isEmpty()
                                || !contents.hasAny(state -> state.getBlock() instanceof RiverkeeperStructureBlock))
                            continue;
                        int bottom = world.getBottomY() + section * 16;
                        for (int x = 0; x < 16; x++)
                            for (int y = 0; y < 16; y++)
                                for (int z = 0; z < 16; z++) {
                                    BlockState state = contents.getBlockState(x, y, z);
                                    if (state.getBlock() instanceof RiverkeeperStructureBlock block)
                                        world.scheduleBlockTick(
                                                new BlockPos(
                                                        chunk.getPos().getStartX() + x,
                                                        bottom + y,
                                                        chunk.getPos().getStartZ() + z),
                                                block,
                                                2);
                                }
                    }
                }));
    }
}
