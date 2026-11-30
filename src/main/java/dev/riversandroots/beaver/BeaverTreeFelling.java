package dev.riversandroots.beaver;

import dev.riversandroots.beaver.engineering.BeaverEngineering;
import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import org.jetbrains.annotations.Nullable;

/** Collects one bounded rooted tree before replacing it with short-lived, save-safe falling parts. */
public final class BeaverTreeFelling {
    public static final int MAX_LOGS = 64, MAX_LEAVES = 128, MAX_RADIUS = 9, MAX_HEIGHT = 24, MAX_ACTIVE_PARTS = 384;
    private static final int LOG_RADIUS = 6;
    private static final List<Direction> FALL_DIRECTIONS =
            List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);

    private BeaverTreeFelling() {}

    private record Part(BlockPos pos, BlockState state) {}

    private record LeafStep(BlockPos pos, int distance) {}

    /** Read-only construction preflight; the same finite tree and permission rules as the fifth gnaw. */
    public static boolean clearableTreeCell(ServerWorld world, BlockPos pos) {
        return rootForWorkCell(world, pos) != null;
    }

    /** Distinguishes a supported living tree from isolated deadwood in an otherwise clear interior. */
    public static boolean hasLivingCanopy(ServerWorld world, BlockPos root) {
        if (!loaded(world, root)) return false;
        GnawedLogBlock.Wood wood = woodOf(world.getBlockState(root));
        if (wood == null) return false;
        for (int y = 1; y <= MAX_HEIGHT; y++)
            for (int x = -2; x <= 2; x++)
                for (int z = -2; z <= 2; z++) {
                    BlockPos p = root.add(x, y, z);
                    if (loaded(world, p) && sameLeaves(world.getBlockState(p), wood)) return true;
                }
        return false;
    }

    /** Find the rooted cut belonging to this exact log/canopy cell, never an unrelated nearby tree. */
    public static @Nullable BlockPos rootForWorkCell(ServerWorld world, BlockPos pos) {
        if (!loaded(world, pos)) return null;
        BlockState target = world.getBlockState(pos);
        if (!target.isIn(BlockTags.LOGS) && !target.isIn(BlockTags.LEAVES)) return null;
        if (!BeaverEngineering.canFellTreePart(world, pos)) return null;
        List<BlockPos> seeds = new ArrayList<>();
        if (target.isIn(BlockTags.LOGS)) seeds.add(pos.toImmutable());
        else seeds.addAll(leafTrunks(world, pos));
        seeds.sort(Comparator.comparingInt(p -> p.getManhattanDistance(pos)));
        Set<BlockPos> checked = new HashSet<>();
        for (BlockPos seed : seeds) {
            GnawedLogBlock.Wood wood = woodOf(world.getBlockState(seed));
            if (wood == null) continue;
            // Walk the bounded connected trunk downwards, including diagonal natural branches.
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            Set<BlockPos> seen = new HashSet<>();
            queue.add(seed);
            seen.add(seed);
            while (!queue.isEmpty() && seen.size() <= MAX_LOGS * 4) {
                BlockPos p = queue.removeFirst();
                if (checked.add(p) && GnawedLogBlock.eligible(world, p)) {
                    BlockPos root = p;
                    while (loaded(world, root.down())
                            && sameWood(world.getBlockState(root.down()), wood)
                            && root.getY() - seed.getY() > -MAX_HEIGHT) root = root.down();
                    if (!GnawedLogBlock.eligible(world, root)) continue;
                    LinkedHashMap<BlockPos, BlockState> logs = collectLogs(world, root, wood);
                    if (logs == null || logs.isEmpty()) continue;
                    if (logs.containsKey(pos)) return root.toImmutable();
                    // Vanilla canopies extend six leaf links from wood. The visual
                    // fall cap must not turn their outer leaves into an unbuildable site.
                    if (target.isIn(BlockTags.LEAVES)
                            && sameLeaves(target, wood)
                            && seeds.stream().anyMatch(logs::containsKey)) return root.toImmutable();
                }
                for (int dx = -1; dx <= 1; dx++)
                    for (int dy = -1; dy <= 0; dy++)
                        for (int dz = -1; dz <= 1; dz++) {
                            if (dx == 0 && dy == 0 && dz == 0) continue;
                            BlockPos next = p.add(dx, dy, dz);
                            if (Math.abs(next.getX() - seed.getX()) > LOG_RADIUS
                                    || Math.abs(next.getZ() - seed.getZ()) > LOG_RADIUS
                                    || seed.getY() - next.getY() > MAX_HEIGHT
                                    || !loaded(world, next)
                                    || !sameWood(world.getBlockState(next), wood)
                                    || !seen.add(next)) continue;
                            queue.add(next);
                        }
            }
        }
        return null;
    }

    private static @Nullable GnawedLogBlock.Wood woodOf(BlockState state) {
        if (state.isOf(BeaverContent.GNAWED_LOG)) return state.get(GnawedLogBlock.WOOD);
        String id = Registries.BLOCK.getId(state.getBlock()).toString();
        for (GnawedLogBlock.Wood wood : GnawedLogBlock.Wood.values())
            if (id.equals("minecraft:" + wood.asString() + "_log")) return wood;
        return null;
    }
    /** Detached natural leaf litter is ordinary vegetation, not an unfellable imaginary tree. */
    public static boolean attachedToAnyLog(ServerWorld world, BlockPos leaf) {
        return !leafTrunks(world, leaf).isEmpty();
    }

    private static List<BlockPos> leafTrunks(ServerWorld world, BlockPos leaf) {
        List<BlockPos> trunks = new ArrayList<>();
        ArrayDeque<LeafStep> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        queue.add(new LeafStep(leaf.toImmutable(), 0));
        seen.add(leaf.toImmutable());
        while (!queue.isEmpty() && seen.size() <= 1024) {
            LeafStep step = queue.removeFirst();
            if (step.distance >= 6) continue;
            for (Direction d : Direction.values()) {
                BlockPos p = step.pos.offset(d);
                if (!seen.add(p) || !loaded(world, p)) continue;
                BlockState state = world.getBlockState(p);
                if (state.isIn(BlockTags.LOGS)) trunks.add(p);
                else if (state.isIn(BlockTags.LEAVES)) queue.add(new LeafStep(p, step.distance + 1));
            }
        }
        return trunks;
    }

    public static boolean fell(ServerWorld world, BlockPos cut) {
        if (!GnawedLogBlock.eligibleFresh(world, cut)) return false;
        BlockState trunk = world.getBlockState(cut);
        if (!trunk.isOf(BeaverContent.GNAWED_LOG) || trunk.get(GnawedLogBlock.STAGE) != 4) return false;
        GnawedLogBlock.Wood wood = trunk.get(GnawedLogBlock.WOOD);
        LinkedHashMap<BlockPos, BlockState> logs = collectLogs(world, cut, wood);
        if (logs == null || logs.isEmpty()) return false;
        List<Part> parts = new ArrayList<>();
        logs.forEach((p, s) -> parts.add(new Part(p, s)));
        parts.addAll(collectLeaves(world, cut, wood, logs));
        List<FallingTimberEntity> active = new ArrayList<>();
        world.collectEntitiesByType(
                TypeFilter.instanceOf(FallingTimberEntity.class), e -> e.isAlive(), active, MAX_ACTIVE_PARTS);
        if (active.size() + parts.size() > MAX_ACTIVE_PARTS) return false;
        Direction direction = chooseDirection(world, cut, parts);
        if (direction == null) return false;
        // A hook, player or a leaf update can invalidate a collected part. Every
        // original state and permission is checked before any tree block changes.
        for (Part part : parts)
            if (!world.getBlockState(part.pos).equals(part.state)
                    || !BeaverEngineering.canFellTreePartFresh(world, part.pos)) return false;
        List<FallingTimberEntity> falling = new ArrayList<>();
        for (Part part : parts) {
            FallingTimberEntity entity = BeaverContent.FALLING_TIMBER.create(world);
            if (entity == null) {
                falling.forEach(FallingTimberEntity::discard);
                return false;
            }
            List<ItemStack> drops = world.getGameRules().getBoolean(GameRules.DO_TILE_DROPS)
                    ? Block.getDroppedStacks(part.state, world, part.pos, null)
                    : List.of();
            entity.configure(cut, part.pos, part.state, direction, drops);
            if (!world.spawnEntity(entity)) {
                entity.discard();
                falling.forEach(FallingTimberEntity::discard);
                return false;
            }
            falling.add(entity);
        }
        List<Part> removed = new ArrayList<>();
        // Delay neighbour notifications until the transaction is committed. That
        // prevents cascading leaf drops or redstone while rollback is still possible.
        for (Part part : parts) {
            if (!world.setBlockState(part.pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS)) {
                for (Part restore : removed) world.setBlockState(restore.pos, restore.state, Block.NOTIFY_LISTENERS);
                falling.forEach(FallingTimberEntity::discard);
                return false;
            }
            removed.add(part);
        }
        falling.forEach(FallingTimberEntity::commit);
        for (Part part : removed) {
            BeaverEngineering.recordBeaverRemoval(world, part.pos);
            world.updateNeighbors(part.pos, part.state.getBlock());
        }
        world.playSound(null, cut, SoundEvents.BLOCK_WOOD_BREAK, SoundCategory.NEUTRAL, 1f, .65f);
        return true;
    }

    private static @Nullable LinkedHashMap<BlockPos, BlockState> collectLogs(
            ServerWorld world, BlockPos cut, GnawedLogBlock.Wood wood) {
        Set<BlockPos> roots = rootColumns(world, cut, wood);
        LinkedHashMap<BlockPos, BlockState> logs = new LinkedHashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        queue.add(cut);
        seen.add(cut);
        while (!queue.isEmpty()) {
            BlockPos p = queue.removeFirst();
            if (!loaded(world, p)) return null;
            BlockState state = world.getBlockState(p);
            if (!sameWood(state, wood)) continue;
            if (Math.abs(p.getX() - cut.getX()) > LOG_RADIUS
                    || Math.abs(p.getZ() - cut.getZ()) > LOG_RADIUS
                    || p.getY() - cut.getY() > MAX_HEIGHT) return null;
            if (!BeaverEngineering.canFellTreePart(world, p) || isIndependentRoot(world, p, cut, wood, roots))
                return null;
            logs.put(p, state);
            if (logs.size() > MAX_LOGS) return null;
            // Diagonal branches occur naturally in acacia and large oak trees.
            // A connected second rooted trunk invalidates the plan below, rather
            // than turning touching woodland into a chain-felling operation.
            for (int dx = -1; dx <= 1; dx++)
                for (int dy = -1; dy <= 1; dy++)
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos next = p.add(dx, dy, dz);
                        if (next.getY() < cut.getY() || !seen.add(next)) continue;
                        if (!loaded(world, next)) return null;
                        if (sameWood(world.getBlockState(next), wood)) queue.add(next);
                    }
        }
        return logs;
    }

    /** Only known vanilla 2x2 trunk species may share the four roots of the selected tree. */
    private static Set<BlockPos> rootColumns(ServerWorld world, BlockPos cut, GnawedLogBlock.Wood wood) {
        Set<BlockPos> roots = new HashSet<>();
        roots.add(new BlockPos(cut.getX(), 0, cut.getZ()));
        if (wood != GnawedLogBlock.Wood.DARK_OAK
                && wood != GnawedLogBlock.Wood.JUNGLE
                && wood != GnawedLogBlock.Wood.SPRUCE) return roots;
        BlockPos base = cut;
        if (loaded(world, base.down()) && sameWood(world.getBlockState(base.down()), wood)) base = base.down();
        for (int dx = -1; dx <= 0; dx++)
            for (int dz = -1; dz <= 0; dz++) {
                List<BlockPos> four = new ArrayList<>();
                boolean square = true;
                for (int x = 0; x < 2; x++)
                    for (int z = 0; z < 2; z++) {
                        BlockPos p = base.add(dx + x, 0, dz + z);
                        if (!loaded(world, p)
                                || !loaded(world, p.down())
                                || !sameWood(world.getBlockState(p), wood)
                                || !BeaverEngineering.isNaturalSubstrate(world.getBlockState(p.down()))) square = false;
                        four.add(new BlockPos(p.getX(), 0, p.getZ()));
                    }
                if (square) {
                    roots.addAll(four);
                    return roots;
                }
            }
        return roots;
    }

    private static boolean isIndependentRoot(
            ServerWorld world, BlockPos p, BlockPos cut, GnawedLogBlock.Wood wood, Set<BlockPos> roots) {
        if (roots.contains(new BlockPos(p.getX(), 0, p.getZ()))) return false;
        BlockPos base = p;
        for (int n = 0; n <= MAX_HEIGHT + 1; n++) {
            BlockPos below = base.down();
            if (!loaded(world, below)) return true;
            BlockState state = world.getBlockState(below);
            if (sameWood(state, wood)) {
                base = below;
                continue;
            }
            return BeaverEngineering.isNaturalSubstrate(state);
        }
        return true;
    }

    private static List<Part> collectLeaves(
            ServerWorld world, BlockPos cut, GnawedLogBlock.Wood wood, Map<BlockPos, BlockState> logs) {
        ArrayDeque<LeafStep> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>(logs.keySet());
        for (BlockPos p : logs.keySet()) queue.add(new LeafStep(p, 0));
        List<Part> leaves = new ArrayList<>();
        while (!queue.isEmpty() && leaves.size() < MAX_LEAVES) {
            LeafStep step = queue.removeFirst();
            if (step.distance >= 3) continue;
            for (Direction direction : Direction.values()) {
                BlockPos p = step.pos.offset(direction);
                if (!seen.add(p)
                        || p.getY() < cut.getY()
                        || p.getY() - cut.getY() > MAX_HEIGHT + 3
                        || Math.abs(p.getX() - cut.getX()) > MAX_RADIUS
                        || Math.abs(p.getZ() - cut.getZ()) > MAX_RADIUS
                        || !loaded(world, p)) continue;
                BlockState state = world.getBlockState(p);
                if (!sameLeaves(state, wood)
                        || !BeaverEngineering.canFellTreePart(world, p)
                        || closerForeignLog(world, p, logs, step.distance + 1)) continue;
                leaves.add(new Part(p, state));
                queue.add(new LeafStep(p, step.distance + 1));
                if (leaves.size() >= MAX_LEAVES) break;
            }
        }
        return leaves;
    }

    private static boolean closerForeignLog(
            ServerWorld world, BlockPos leaf, Map<BlockPos, BlockState> logs, int distance) {
        int nearest = distance;
        for (BlockPos p : logs.keySet())
            nearest = Math.min(
                    nearest,
                    Math.abs(p.getX() - leaf.getX())
                            + Math.abs(p.getY() - leaf.getY())
                            + Math.abs(p.getZ() - leaf.getZ()));
        for (int dx = -nearest; dx <= nearest; dx++)
            for (int dy = -nearest; dy <= nearest; dy++)
                for (int dz = -nearest; dz <= nearest; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > nearest) continue;
                    BlockPos p = leaf.add(dx, dy, dz);
                    if (!loaded(world, p)) return true;
                    if (!logs.containsKey(p) && world.getBlockState(p).isIn(BlockTags.LOGS)) return true;
                }
        return false;
    }

    private static @Nullable Direction chooseDirection(ServerWorld world, BlockPos pivot, List<Part> parts) {
        Direction best = null;
        int bestScore = Integer.MAX_VALUE;
        int start = Math.floorMod(pivot.getX() * 31 + pivot.getZ(), 4);
        for (int n = 0; n < 4; n++) {
            Direction direction = FALL_DIRECTIONS.get((n + start) % 4);
            int score = 0;
            boolean available = true;
            // The effect never changes destination terrain; prefer a clear arc and
            // insist all possible drop columns are already loaded and within border.
            for (Part part : parts) {
                double dx = part.pos.getX() - pivot.getX(),
                        dy = part.pos.getY() - pivot.getY(),
                        dz = part.pos.getZ() - pivot.getZ();
                double parallel = dx * direction.getOffsetX() + dz * direction.getOffsetZ();
                Vec3d end = new Vec3d(
                        pivot.getX() + .5 + dx + direction.getOffsetX() * (dy - parallel),
                        pivot.getY() + .5 - parallel,
                        pivot.getZ() + .5 + dz + direction.getOffsetZ() * (dy - parallel));
                BlockPos landing = BlockPos.ofFloored(end);
                if (!loaded(world, landing) || !world.getWorldBorder().contains(landing)) {
                    available = false;
                    break;
                }
                BlockState there = world.getBlockState(landing);
                if (!there.isAir() && !there.getFluidState().isIn(net.minecraft.registry.tag.FluidTags.WATER)) score++;
            }
            if (available && score < bestScore) {
                best = direction;
                bestScore = score;
            }
        }
        return best;
    }

    private static boolean loaded(ServerWorld world, BlockPos pos) {
        return world.isInBuildLimit(pos)
                && world.isChunkLoaded(pos)
                && world.getWorldBorder().contains(pos);
    }

    private static boolean sameWood(BlockState state, GnawedLogBlock.Wood wood) {
        return state.isOf(BeaverContent.GNAWED_LOG)
                ? state.get(GnawedLogBlock.WOOD) == wood
                : Registries.BLOCK.getId(state.getBlock()).toString().equals("minecraft:" + wood.asString() + "_log");
    }

    private static boolean sameLeaves(BlockState state, GnawedLogBlock.Wood wood) {
        return state.isIn(BlockTags.LEAVES)
                && Registries.BLOCK
                        .getId(state.getBlock())
                        .toString()
                        .equals("minecraft:" + wood.asString() + "_leaves");
    }
}
