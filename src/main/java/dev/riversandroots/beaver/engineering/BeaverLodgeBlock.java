package dev.riversandroots.beaver.engineering;

import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.block.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.pathing.NavigationType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.event.GameEvent;
import org.jetbrains.annotations.Nullable;

/** A dry, hollow sleeping chamber: real side walls and a vaulted, camera-transparent entrance. */
public final class BeaverLodgeBlock extends Block {
    public static final MapCodec<BeaverLodgeBlock> CODEC = createCodec(BeaverLodgeBlock::new);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final IntProperty PART = IntProperty.of("part", 0, BeaverLodgeGeometry.PART_COUNT - 1);
    public static final BooleanProperty ASSEMBLED = BooleanProperty.of("assembled");
    private static final int STRUCTURE_FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final Map<ServerWorld, Set<Long>> CHANGING = new WeakHashMap<>();
    private static boolean migrationRegistered;
    private static final double[] ROOF_X = {0, 1, 4, 8, 12, 15, 16},
            ROOF_HEIGHT = {12.5, 13.4, 15, 16.6, 14.8, 13.4, 12.5};
    private static final double[] ROOF_Z = {0, 4, 10, 15, 16}, ROOF_OFFSET = {0, .1, -.15, -.25, -.4};
    private static final VoxelShape[] SHAPES = shapes();

    public BeaverLodgeBlock(Settings settings) {
        super(settings);
        setDefaultState(stateManager
                .getDefaultState()
                .with(FACING, Direction.NORTH)
                .with(PART, 0)
                .with(ASSEMBLED, false));
    }

    @Override
    public MapCodec<BeaverLodgeBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, ASSEMBLED);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        var state = getDefaultState()
                .with(FACING, context.getHorizontalPlayerFacing().getOpposite());
        return clearFootprint(context.getWorld(), context.getBlockPos(), state.get(FACING), null, false) ? state : null;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return state.get(ASSEMBLED)
                ? BeaverLodgeGeometry.shape(state.get(PART), state.get(FACING))
                : state.get(PART) == 0 ? SHAPES[state.get(FACING).getHorizontal()] : VoxelShapes.empty();
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return getCollisionShape(state, world, pos, context);
    }

    @Override
    protected VoxelShape getCameraCollisionShape(
            BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return getCollisionShape(state, world, pos, context);
    }

    @Override
    protected VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
    }

    @Override
    protected BlockRenderType getRenderType(BlockState state) {
        return state.get(PART) == 0 ? BlockRenderType.MODEL : BlockRenderType.INVISIBLE;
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
    protected boolean canPathfindThrough(BlockState state, NavigationType type) {
        return type == NavigationType.LAND;
    }

    public static boolean isCore(BlockState state) {
        return state.isOf(BeaverStructures.LODGE) && state.get(PART) == 0;
    }

    public static boolean hasNestFloor(BlockState state) {
        return state.isOf(BeaverStructures.LODGE)
                && (state.get(PART) == 0
                        || state.get(ASSEMBLED)
                                && BeaverLodgeGeometry.offset(state.get(PART), Direction.NORTH)
                                                .getY()
                                        == 0);
    }

    public static BlockPos corePos(BlockState state, BlockPos part) {
        return part.subtract(BeaverLodgeGeometry.offset(state.get(PART), state.get(FACING)));
    }

    /** Existing saved blocks keep their old safe room until a complete loaded footprint is available. */
    public static void registerMigration() {
        if (migrationRegistered) return;
        migrationRegistered = true;
        ServerChunkEvents.CHUNK_LOAD.register(
                (world, chunk) -> world.getServer().execute(() -> {
                    if (world.getChunkManager().getWorldChunk(chunk.getPos().x, chunk.getPos().z) != chunk) return;
                    var sections = chunk.getSectionArray();
                    for (int section = 0; section < sections.length; section++) {
                        var contents = sections[section];
                        if (contents.isEmpty() || !contents.hasAny(state -> state.isOf(BeaverStructures.LODGE)))
                            continue;
                        int bottom = world.getBottomY() + section * 16;
                        // The palette filter makes this bounded scan apply only to sections
                        // that actually contain lodges, never every generated terrain cell.
                        for (int x = 0; x < 16; x++)
                            for (int y = 0; y < 16; y++)
                                for (int z = 0; z < 16; z++)
                                    if (contents.getBlockState(x, y, z).isOf(BeaverStructures.LODGE))
                                        world.scheduleBlockTick(
                                                new BlockPos(
                                                        chunk.getPos().getStartX() + x,
                                                        bottom + y,
                                                        chunk.getPos().getStartZ() + z),
                                                BeaverStructures.LODGE,
                                                1);
                    }
                }));
    }

    @Override
    protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        super.onBlockAdded(state, world, pos, old, notify);
        if (!world.isClient) world.scheduleBlockTick(pos, this, 1);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (world instanceof ServerWorld server && state.get(PART) == 0) assemble(server, pos, null, false);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighbour,
            WorldAccess world,
            BlockPos pos,
            BlockPos other) {
        if (!world.isClient()) world.scheduleBlockTick(pos, this, 2);
        return super.getStateForNeighborUpdate(state, direction, neighbour, world, pos, other);
    }

    @Override
    protected void scheduledTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        BlockPos core = corePos(state, pos);
        if (!BeaverEngineering.loaded(world, core)) {
            world.scheduleBlockTick(pos, this, 100);
            return;
        }
        if (finishPendingDismantle(world, core)) return;
        BlockState root = world.getBlockState(core);
        if (state.get(PART) != 0) {
            if (!ownsParts(root, state.get(FACING))) removeOrphan(world, pos, core);
            return;
        }
        if (!assemble(world, core, BeaverEngineering.colonyAt(world, core), true))
            world.scheduleBlockTick(pos, this, 100);
    }

    public static boolean tryAssemble(ServerWorld world, BlockPos core, @Nullable UUID colony) {
        return assemble(world, core, colony, true);
    }

    public static boolean canAssembleAt(ServerWorld world, BlockPos core, Direction facing, @Nullable UUID colony) {
        return clearFootprint(world, core, facing, colony, true);
    }

    private static boolean assemble(ServerWorld world, BlockPos core, @Nullable UUID colony, boolean autonomous) {
        if (!BeaverEngineering.loaded(world, core)) return false;
        if (finishPendingDismantle(world, core)) return false;
        BlockState root = world.getBlockState(core);
        if (!isCore(root)) return false;
        if (autonomous && !world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) return false;
        Direction facing = root.get(FACING);
        if (!clearFootprint(world, core, facing, colony, autonomous)) return false;
        boolean complete = root.get(ASSEMBLED);
        for (int part = 1; complete && part < BeaverLodgeGeometry.PART_COUNT; part++)
            if (BeaverLodgeGeometry.hasPart(part))
                complete =
                        matches(world.getBlockState(core.add(BeaverLodgeGeometry.offset(part, facing))), part, facing);
        if (complete) return true;
        var bodies = world.getEntitiesByClass(LivingEntity.class, new Box(core).expand(1, 1, 1), LivingEntity::isAlive);
        for (var body : bodies) if (BeaverLodgeGeometry.intersects(core, facing, body.getBoundingBox())) return false;
        Set<Long> changing = CHANGING.computeIfAbsent(world, w -> new HashSet<>());
        if (!changing.add(core.asLong())) return false;
        var placed = new ArrayList<BlockPos>();
        try {
            for (int part = 1; part < BeaverLodgeGeometry.PART_COUNT; part++)
                if (BeaverLodgeGeometry.hasPart(part)) {
                    BlockPos pos = core.add(BeaverLodgeGeometry.offset(part, facing));
                    BlockState current = world.getBlockState(pos);
                    if (matches(current, part, facing)) continue;
                    BlockState piece = BeaverStructures.LODGE
                            .getDefaultState()
                            .with(FACING, facing)
                            .with(PART, part)
                            .with(ASSEMBLED, true);
                    if (!setStructureState(world, pos, piece)) {
                        rollback(world, core, facing, placed);
                        return false;
                    }
                    placed.add(pos);
                }
            // A rotated or partially restored assembled core already has this state.
            // Vanilla reports an unchanged write as false; successful part repair
            // must not interpret that as failure and remove the repaired footprint.
            if (root.get(ASSEMBLED) || setStructureState(world, core, root.with(ASSEMBLED, true))) return true;
            rollback(world, core, facing, placed);
            return false;
        } finally {
            changing.remove(core.asLong());
            if (changing.isEmpty()) CHANGING.remove(world);
        }
    }

    private static void rollback(ServerWorld world, BlockPos core, Direction facing, List<BlockPos> placed) {
        for (BlockPos pos : placed) {
            BlockState state = world.getBlockState(pos);
            if (state.isOf(BeaverStructures.LODGE)
                    && state.get(PART) != 0
                    && state.get(FACING) == facing
                    && corePos(state, pos).equals(core)) setStructureState(world, pos, Blocks.AIR.getDefaultState());
        }
    }
    /** Internal structure writes notify only already-loaded neighbors, never vanilla's unguarded six-cell lookup. */
    private static boolean setStructureState(ServerWorld world, BlockPos pos, BlockState next) {
        if (!BeaverEngineering.loaded(world, pos)) return false;
        BlockState previous = world.getBlockState(pos);
        if (!world.setBlockState(pos, next, STRUCTURE_FLAGS)) return false;
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.offset(direction);
            if (!BeaverEngineering.loaded(world, neighbor)) continue;
            BlockState state = world.getBlockState(neighbor);
            world.updateNeighbor(state, neighbor, previous.getBlock(), pos, false);
            world.replaceWithStateForNeighborUpdate(direction.getOpposite(), next, neighbor, pos, STRUCTURE_FLAGS, 512);
        }
        return true;
    }

    private static boolean breakCore(ServerWorld world, BlockPos core, boolean drops, @Nullable Entity cause) {
        if (!BeaverEngineering.loaded(world, core)) return false;
        BlockState original = world.getBlockState(core);
        if (!isCore(original) || !setStructureState(world, core, Blocks.AIR.getDefaultState())) return false;
        if (drops) Block.dropStacks(original, world, core, null, cause, ItemStack.EMPTY);
        world.syncWorldEvent(2001, core, Block.getRawIdFromState(original));
        world.emitGameEvent(GameEvent.BLOCK_DESTROY, core, GameEvent.Emitter.of(cause, original));
        return true;
    }

    private static boolean clearFootprint(
            World world, BlockPos core, Direction facing, @Nullable UUID colony, boolean autonomous) {
        for (int part = 0; part < BeaverLodgeGeometry.PART_COUNT; part++)
            if (BeaverLodgeGeometry.hasPart(part)) {
                BlockPos pos = core.add(BeaverLodgeGeometry.offset(part, facing));
                if (!world.isChunkLoaded(pos)
                        || !world.isInBuildLimit(pos)
                        || !world.getWorldBorder().contains(pos)) return false;
                if (world instanceof ServerWorld server
                        && autonomous
                        && !BeaverEngineering.ALLOW_CHANGE.invoker().allow(server, pos, colony)) return false;
                if (part == 0) continue;
                BlockState current = world.getBlockState(pos);
                if (!current.isAir() && !matches(current, part, facing)) return false;
            }
        return true;
    }

    private static boolean matches(BlockState state, int part, Direction facing) {
        return state.isOf(BeaverStructures.LODGE)
                && state.get(PART) == part
                && state.get(FACING) == facing
                && state.get(ASSEMBLED);
    }

    private static boolean ownsParts(BlockState state, Direction facing) {
        return isCore(state) && state.get(ASSEMBLED) && state.get(FACING) == facing;
    }

    @Override
    protected List<ItemStack> getDroppedStacks(BlockState state, LootContextParameterSet.Builder context) {
        return state.get(PART) == 0 ? super.getDroppedStacks(state, context) : List.of();
    }

    @Override
    public BlockState onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
        if (world instanceof ServerWorld server && state.get(PART) != 0) {
            BlockPos core = corePos(state, pos);
            if (!BeaverEngineering.loaded(server, core))
                queueDismantle(server, core, state.get(FACING), !player.isCreative());
            else if (ownsParts(world.getBlockState(core), state.get(FACING)))
                breakCore(server, core, !player.isCreative(), player);
        }
        return super.onBreak(world, pos, state, player);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (world instanceof ServerWorld server
                && (!next.isOf(this) || state.get(PART) != next.get(PART) || state.get(FACING) != next.get(FACING))) {
            BlockPos core = corePos(state, pos);
            Set<Long> changing = CHANGING.computeIfAbsent(server, w -> new HashSet<>());
            if (changing.add(core.asLong()))
                try {
                    if (state.get(PART) != 0) {
                        if (!BeaverEngineering.loaded(server, core))
                            queueDismantle(server, core, state.get(FACING), true);
                        else if (ownsParts(world.getBlockState(core), state.get(FACING)))
                            breakCore(server, core, true, null);
                    }
                    for (int part = 1; part < BeaverLodgeGeometry.PART_COUNT; part++) {
                        BlockPos companion = core.add(BeaverLodgeGeometry.offset(part, state.get(FACING)));
                        if (companion.equals(pos) || !BeaverEngineering.loaded(server, companion)) continue;
                        if (matches(world.getBlockState(companion), part, state.get(FACING)))
                            setStructureState(server, companion, Blocks.AIR.getDefaultState());
                    }
                } finally {
                    changing.remove(core.asLong());
                    if (changing.isEmpty()) CHANGING.remove(server);
                }
            if (isCore(next)) world.scheduleBlockTick(pos, this, 1);
        }
        super.onStateReplaced(state, world, pos, next, moved);
    }

    private static void removeOrphan(ServerWorld world, BlockPos pos, BlockPos core) {
        var changing = CHANGING.computeIfAbsent(world, w -> new HashSet<>());
        changing.add(core.asLong());
        try {
            setStructureState(world, pos, Blocks.AIR.getDefaultState());
        } finally {
            changing.remove(core.asLong());
            if (changing.isEmpty()) CHANGING.remove(world);
        }
    }

    private static void queueDismantle(ServerWorld world, BlockPos core, Direction facing, boolean drop) {
        var data = BeaverEngineering.state(world);
        if (data.pendingLodgeDismantles.putIfAbsent(
                        core.asLong(), new BeaverEngineeringState.LodgeDismantle(facing, drop))
                == null) data.markDirty();
    }

    private static boolean finishPendingDismantle(ServerWorld world, BlockPos core) {
        var data = BeaverEngineering.state(world);
        var pending = data.pendingLodgeDismantles.get(core.asLong());
        if (pending == null || !BeaverEngineering.loaded(world, core)) return false;
        if (ownsParts(world.getBlockState(core), pending.facing())) {
            if (!breakCore(world, core, pending.drop(), null)) {
                world.scheduleBlockTick(core, BeaverStructures.LODGE, 100);
                return true;
            }
            data.pendingLodgeDismantles.remove(core.asLong());
            data.markDirty();
            return true;
        }
        // An unrelated replacement or a differently oriented new lodge is never
        // evidence that it owns an old detached piece's dismantle request.
        data.pendingLodgeDismantles.remove(core.asLong());
        data.markDirty();
        return false;
    }

    private static VoxelShape[] shapes() {
        List<VoxelShape> parts = new ArrayList<>();
        parts.add(createCuboidShape(0, 0, 0, 16, 1, 16));
        parts.add(createCuboidShape(0, 1, 0, 1, 13, 16));
        parts.add(createCuboidShape(15, 1, 0, 16, 13, 16));
        // The back follows the arch; no hidden full-height cube occupies the nest.
        for (int x = 0; x < 16; x += 2)
            parts.add(createCuboidShape(x, 1, 15, x + 2, Math.ceil(Math.max(roof(x, 15), roof(x + 2, 15)) + .8), 16));
        // A small fixed voxel approximation follows the actual faceted mesh.
        // Horizontal bounds stay in this cell: vanilla skips diagonally remote
        // host blocks when querying collisions, so a 3x3 collision is unsafe.
        for (int x = 0; x < 16; x += 2)
            for (int z = 0; z < 16; z += 2) {
                double low =
                        Math.min(Math.min(roof(x, z), roof(x + 2, z)), Math.min(roof(x, z + 2), roof(x + 2, z + 2)));
                double high =
                        Math.max(Math.max(roof(x, z), roof(x + 2, z)), Math.max(roof(x, z + 2), roof(x + 2, z + 2)))
                                + .8;
                parts.add(createCuboidShape(x, Math.floor(low * 4) / 4, z, x + 2, Math.ceil(high * 4) / 4, z + 2));
            }
        VoxelShape north = VoxelShapes.union(
                        parts.getFirst(), parts.subList(1, parts.size()).toArray(VoxelShape[]::new))
                .simplify();
        VoxelShape[] result = new VoxelShape[4];
        result[Direction.NORTH.getHorizontal()] = north;
        for (Direction facing : Direction.Type.HORIZONTAL) {
            if (facing == Direction.NORTH) continue;
            VoxelShape rotated = VoxelShapes.empty();
            for (var box : north.getBoundingBoxes()) {
                double minX = box.minX, minZ = box.minZ, maxX = box.maxX, maxZ = box.maxZ;
                int turns =
                        switch (facing) {
                            case EAST -> 1;
                            case SOUTH -> 2;
                            case WEST -> 3;
                            default -> 0;
                        };
                for (int n = 0; n < turns; n++) {
                    double nextMinX = 1 - maxZ, nextMaxX = 1 - minZ;
                    minZ = minX;
                    maxZ = maxX;
                    minX = nextMinX;
                    maxX = nextMaxX;
                }
                rotated = VoxelShapes.union(rotated, VoxelShapes.cuboid(minX, box.minY, minZ, maxX, box.maxY, maxZ));
            }
            result[facing.getHorizontal()] = rotated.simplify();
        }
        return result;
    }

    private static double roof(double x, double z) {
        return interpolate(x, ROOF_X, ROOF_HEIGHT) + interpolate(z, ROOF_Z, ROOF_OFFSET);
    }

    private static double interpolate(double value, double[] positions, double[] heights) {
        for (int n = 0; n < positions.length - 1; n++)
            if (value <= positions[n + 1]) {
                double ratio = (value - positions[n]) / (positions[n + 1] - positions[n]);
                return heights[n] + ratio * (heights[n + 1] - heights[n]);
            }
        return heights[heights.length - 1];
    }
}
