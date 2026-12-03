package dev.riversandroots.entity;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.RiversAndRoots;
import java.util.*;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/**
 * Four resident birds per chunk and a few per stretch of river, with bounded searches along connected, loaded
 * freshwater. Births and natural spawns stop when the river around is full, and the birds that arrived last move on
 * when it is crowded, so numbers level off instead of growing without end.
 */
public final class HeronPopulation {
    public static final int MAX_PER_CHUNK = 4;
    public static final int SEARCH_RADIUS = 64;
    /** How far around a bird counts as its stretch of river, horizontally. */
    public static final int NEIGHBOURHOOD = 24;

    private static final int MAX_VISITED = 4096;

    private HeronPopulation() {}

    public static List<HeronEntity> inChunk(ServerWorld world, BlockPos pos) {
        int x = (pos.getX() >> 4) << 4, z = (pos.getZ() >> 4) << 4;
        return world.getEntitiesByClass(
                HeronEntity.class,
                new Box(x, world.getBottomY(), z, x + 16, world.getTopY(), z + 16),
                bird -> bird.isAlive()
                        && bird.getBlockX() >> 4 == pos.getX() >> 4
                        && bird.getBlockZ() >> 4 == pos.getZ() >> 4);
    }

    public static int nearby(ServerWorld world, BlockPos pos) {
        return around(world, pos).size();
    }

    private static List<HeronEntity> around(ServerWorld world, BlockPos pos) {
        return world.getEntitiesByClass(
                HeronEntity.class, new Box(pos).expand(NEIGHBOURHOOD, 16, NEIGHBOURHOOD), HeronEntity::isAlive);
    }

    /** The most herons one stretch of river holds; set by {@code maxNearbyNestingHerons}. */
    public static int neighbourhoodCap() {
        return RiversAndRoots.CONFIG == null ? MAX_PER_CHUNK : RiversAndRoots.CONFIG.maxNearbyNestingHerons;
    }

    /**
     * Whether a heron may be born, hatched or spawned here: the chunk has room and so does the river around it.
     * Checked immediately before every natural spawn, clutch and hatch; simultaneous hatches recheck each bird.
     */
    public static boolean canAdd(ServerWorld world, BlockPos pos) {
        return WetlandSpawnRules.readable(world, pos)
                && inChunk(world, pos).size() < MAX_PER_CHUNK
                && nearby(world, pos) < neighbourhoodCap();
    }

    /**
     * Whether a player may place a heron here. A full stretch of river still takes one more while a free chunk lies
     * along the water, because the bird that arrived last can move on to it.
     */
    public static boolean canPlace(ServerWorld world, BlockPos pos) {
        if (canAdd(world, pos)) return true;
        return WetlandSpawnRules.readable(world, pos)
                && inChunk(world, pos).size() < MAX_PER_CHUNK
                && findRoute(world, pos, null) != null;
    }

    /**
     * Whether this bird is one too many for its stretch of river. Anchored birds keep their place first, then those
     * that settled earliest; the rest are surplus. Birds already migrating are on their way out and do not count.
     */
    public static boolean surplus(HeronEntity bird) {
        if (!(bird.getWorld() instanceof ServerWorld world) || bird.isMigrating()) return false;
        int cap = neighbourhoodCap();
        List<HeronEntity> birds = new ArrayList<>(around(world, bird.getBlockPos()));
        birds.removeIf(other -> other != bird && other.isMigrating());
        if (birds.size() <= cap) return false;
        Map<HeronEntity, Boolean> anchored = new HashMap<>();
        for (HeronEntity other : birds) anchored.put(other, other.anchored());
        if (anchored.get(bird)) return false;
        birds.sort(Comparator.comparing((HeronEntity other) -> !anchored.get(other))
                .thenComparingLong(HeronEntity::populationArrival)
                .thenComparing(other -> other.getUuid().toString()));
        return birds.indexOf(bird) >= cap;
    }

    public static boolean needsMigration(HeronEntity bird, boolean newcomer) {
        if (!(bird.getWorld() instanceof ServerWorld world)) return false;
        List<HeronEntity> residents = inChunk(world, bird.getBlockPos());
        if (residents.size() > MAX_PER_CHUNK) {
            // Existing adults keep their home; the youngest/newest birds depart first.
            residents.sort(Comparator.comparing(HeronEntity::isBaby)
                    .thenComparingLong(HeronEntity::populationArrival)
                    .thenComparing(b -> b.getUuid().toString()));
            return residents.indexOf(bird) >= MAX_PER_CHUNK;
        }
        return newcomer && nearby(world, bird.getBlockPos()) > MAX_PER_CHUNK;
    }

    public static boolean freeDestination(ServerWorld world, BlockPos pos, @Nullable HeronEntity migrant) {
        if (!WetlandSpawnRules.readable(world, pos)) return false;
        if (!world.getEntitiesByClass(
                        HeronEntity.class,
                        new Box(pos).expand(12, 16, 12),
                        bird -> bird != migrant && bird.isAlive() && !bird.isMigrating())
                .isEmpty()) return false;
        for (HeronEntity bird : world.getEntitiesByClass(
                HeronEntity.class,
                new Box(pos).expand(SEARCH_RADIUS + 16, 64, SEARCH_RADIUS + 16),
                HeronEntity::isAlive)) {
            if (bird == migrant) continue;
            BlockPos reserved = bird.getMigrationTarget();
            if (reserved != null
                    && (reserved.getX() >> 4) == (pos.getX() >> 4)
                    && (reserved.getZ() >> 4) == (pos.getZ() >> 4)) return false;
        }
        // The stretch of river around must have room too, or a migrant would only crowd it and move on again.
        return inChunk(world, pos).stream().noneMatch(bird -> bird != migrant)
                && around(world, pos).stream().filter(bird -> bird != migrant).count() < neighbourhoodCap();
    }

    /** The crowded home chunk may be exited; a migrant never enters a neighbouring full chunk. */
    public static boolean canTraverse(ServerWorld world, BlockPos pos, BlockPos origin, @Nullable HeronEntity migrant) {
        return !differentChunk(pos, origin)
                || inChunk(world, pos).stream().filter(bird -> bird != migrant).count() < MAX_PER_CHUNK;
    }

    public record Route(List<BlockPos> water, BlockPos landing) {}

    @Nullable
    public static Route findRoute(ServerWorld world, BlockPos origin, @Nullable HeronEntity migrant) {
        BlockPos start = nearestWater(world, origin);
        if (start == null) return null;
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Map<BlockPos, BlockPos> parent = new HashMap<>();
        queue.add(start);
        parent.put(start, null);
        Set<Long> occupiedChunks = new HashSet<>();
        Map<Long, Boolean> passableChunks = new HashMap<>();
        // Reverse direction order per bird and per attempt; either river direction can win.
        Direction[] directions = Direction.Type.HORIZONTAL.stream().toArray(Direction[]::new);
        int offset =
                migrant == null ? world.random.nextInt(4) : migrant.getRandom().nextInt(4);
        int examined = 0;
        while (!queue.isEmpty() && examined++ < MAX_VISITED) {
            BlockPos current = queue.removeFirst();
            if (current.getSquaredDistance(origin) >= 16 * 16 && differentChunk(current, origin)) {
                long chunk = chunkKey(current);
                if (!occupiedChunks.contains(chunk)) {
                    BlockPos landing = landingNear(world, current);
                    if (landing != null) {
                        if (freeDestination(world, landing, migrant)) {
                            List<BlockPos> route = new ArrayList<>();
                            for (BlockPos step = current; step != null; step = parent.get(step)) route.add(step);
                            Collections.reverse(route);
                            return new Route(List.copyOf(route), landing.toImmutable());
                        }
                        occupiedChunks.add(chunk);
                    }
                }
            }
            for (int n = 0; n < 4; n++) {
                BlockPos nextColumn = current.offset(directions[(n + offset) & 3]);
                if (Math.abs(nextColumn.getX() - origin.getX()) > SEARCH_RADIUS
                        || Math.abs(nextColumn.getZ() - origin.getZ()) > SEARCH_RADIUS
                        || !passableChunks.computeIfAbsent(
                                chunkKey(nextColumn), ignored -> canTraverse(world, nextColumn, origin, migrant)))
                    continue;
                for (int dy : new int[] {0, 1, -1}) {
                    BlockPos next = nextColumn.up(dy);
                    if (parent.containsKey(next) || !surface(world, next)) continue;
                    parent.put(next, current);
                    queue.addLast(next);
                    break;
                }
            }
        }
        return null;
    }

    private static boolean differentChunk(BlockPos a, BlockPos b) {
        return (a.getX() >> 4) != (b.getX() >> 4) || (a.getZ() >> 4) != (b.getZ() >> 4);
    }

    private static long chunkKey(BlockPos pos) {
        return column(pos.getX() >> 4, pos.getZ() >> 4);
    }

    @Nullable
    private static BlockPos nearestWater(ServerWorld world, BlockPos origin) {
        for (int radius = 0; radius <= 5; radius++)
            for (int dx = -radius; dx <= radius; dx++)
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy : new int[] {0, -1, 1, -2, 2, -3, -4}) {
                        BlockPos p = origin.add(dx, dy, dz);
                        if (surface(world, p)) return p.toImmutable();
                    }
                }
        return null;
    }

    private static boolean surface(ServerWorld world, BlockPos pos) {
        return WetlandSpawnRules.readable(world, pos)
                && HeronHabitat.isWater(world, pos)
                && !HeronHabitat.isWater(world, pos.up())
                && !world.getBiome(pos).isIn(BiomeTags.IS_OCEAN)
                && world.getBlockState(pos.up())
                        .getCollisionShape(world, pos.up())
                        .isEmpty()
                && world.getBlockState(pos.up(2))
                        .getCollisionShape(world, pos.up(2))
                        .isEmpty();
    }

    @Nullable
    private static BlockPos landingNear(ServerWorld world, BlockPos water) {
        if (safeLanding(world, water)) return water;
        for (Direction side : Direction.Type.HORIZONTAL)
            for (int dy : new int[] {0, 1}) {
                BlockPos bank = water.offset(side).up(dy);
                if (safeLanding(world, bank)) return bank;
            }
        return null;
    }

    private static boolean safeLanding(ServerWorld world, BlockPos pos) {
        for (Direction side : Direction.Type.HORIZONTAL)
            if (!WetlandSpawnRules.readable(world, pos.offset(side))) return false;
        if (!HeronHabitat.isWadingCell(world, pos)) return false;
        return world.isSpaceEmpty(
                null,
                new Box(
                        pos.getX() + .175,
                        pos.getY() + .025,
                        pos.getZ() + .175,
                        pos.getX() + .825,
                        pos.getY() + 1.625,
                        pos.getZ() + .825));
    }
}
