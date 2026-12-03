package dev.riversandroots.vole;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.entity.WetlandSpawnRules;
import dev.riversandroots.performance.AiDiagnostics;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.WorldView;
import org.jetbrains.annotations.Nullable;

/** Live, bounded physical bank evidence. No retained world cache or chunk-loading lookup. */
public final class WaterVoleHabitat {
    public static final TagKey<Block> COVER = TagKey.of(RegistryKeys.BLOCK, RiversAndRoots.id("water_vole_cover"));
    public static final TagKey<Block> FORAGE = TagKey.of(RegistryKeys.BLOCK, RiversAndRoots.id("water_vole_forage"));
    public static final int REQUIRED_CONNECTED_COVER = 4, MAX_CONNECTED_SCAN = 16, POPULATION_RADIUS = 32;

    private WaterVoleHabitat() {}

    public static boolean readable(WorldView world, BlockPos pos) {
        return pos.getY() >= world.getBottomY()
                && pos.getY() < world.getTopY()
                && WetlandSpawnRules.readable(world, pos);
    }

    public static boolean naturalBank(BlockState state) {
        return state.isIn(BlockTags.DIRT) || state.isOf(Blocks.MUD) || state.isOf(Blocks.CLAY);
    }

    public static boolean isDryBank(WorldView world, BlockPos feet) {
        if (!readable(world, feet) || !readable(world, feet.down())) return false;
        BlockState state = world.getBlockState(feet);
        if (WaterVoleBurrowBlock.usable(state)) return state.canPlaceAt(world, feet);
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(world, feet).isEmpty()
                && naturalBank(world.getBlockState(feet.down()))
                && world.getBlockState(feet.down()).isSideSolidFullSquare(world, feet.down(), Direction.UP);
    }

    public static boolean isCover(WorldView world, BlockPos pos) {
        return readable(world, pos) && world.getBlockState(pos).isIn(COVER);
    }

    public static boolean hasCover(WorldView world, BlockPos feet) {
        if (!readable(world, feet)) return false;
        if (WaterVoleBurrowBlock.usable(world.getBlockState(feet)) || isCover(world, feet) || isCover(world, feet.up()))
            return true;
        for (Direction d : Direction.Type.HORIZONTAL)
            if (isCover(world, feet.offset(d)) || isCover(world, feet.offset(d).up())) return true;
        return false;
    }

    public static boolean isSurfaceWater(WorldView world, BlockPos water) {
        return readable(world, water)
                && readable(world, water.up())
                && world.getFluidState(water).isIn(FluidTags.WATER)
                && world.getBlockState(water).getCollisionShape(world, water).isEmpty()
                && world.getFluidState(water.up()).isEmpty()
                && world.getBlockState(water.up())
                        .getCollisionShape(world, water.up())
                        .isEmpty();
    }

    public static boolean hasWater(WorldView world, BlockPos feet) {
        for (Direction d : Direction.Type.HORIZONTAL)
            for (int distance = 1; distance <= 3; distance++) {
                BlockPos candidate = feet.offset(d, distance);
                // Level with the water, a step above it, or on a bank a whole block higher than the surface.
                if (isSurfaceWater(world, candidate)
                        || isSurfaceWater(world, candidate.down())
                        || isSurfaceWater(world, candidate.down(2))) return true;
            }
        return false;
    }

    public static boolean isCoveredBank(WorldView world, BlockPos feet) {
        return isDryBank(world, feet) && hasCover(world, feet) && hasWater(world, feet);
    }
    /** A bounded flood fill counts distinct living-cover blocks joined by usable bank cells.
     * One tuft cannot satisfy the threshold merely by covering several neighbouring squares. */
    public static int connectedCover(WorldView world, BlockPos feet, int requestedLimit) {
        int limit = Math.clamp(requestedLimit, 1, MAX_CONNECTED_SCAN);
        if (world instanceof ServerWorld server) AiDiagnostics.increment(server, "vole.habitat.scans");
        Map<BlockPos, Boolean> checked = new HashMap<>();
        if (!covered(world, feet, checked)) return 0;
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<BlockPos> found = new HashSet<>(), coverSources = new HashSet<>();
        pending.add(feet.toImmutable());
        found.add(feet.toImmutable());
        int inspected = 0;
        while (!pending.isEmpty() && coverSources.size() < limit && inspected++ < MAX_CONNECTED_SCAN) {
            BlockPos current = pending.removeFirst();
            addCoverSources(world, current, coverSources);
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos adjacent = current.offset(d);
                for (int dy : new int[] {0, 1, -1}) {
                    BlockPos next = adjacent.up(dy);
                    if (found.contains(next) || !covered(world, next, checked)) continue;
                    // A one-block bank step still needs clear headroom at its lower end.
                    BlockPos lower = dy > 0 ? current : next;
                    if (dy != 0
                            && (!readable(world, lower.up())
                                    || !world.getBlockState(lower.up())
                                            .getCollisionShape(world, lower.up())
                                            .isEmpty())) continue;
                    if (found.size() < MAX_CONNECTED_SCAN) {
                        found.add(next);
                        pending.add(next);
                    }
                    break;
                }
            }
        }
        return Math.min(limit, coverSources.size());
    }

    private static void addCoverSources(WorldView world, BlockPos feet, Set<BlockPos> sources) {
        // A shelter connects a route, but several shelters cannot replace living bank cover.
        for (BlockPos pos : new BlockPos[] {
            feet,
            feet.up(),
            feet.north(),
            feet.north().up(),
            feet.south(),
            feet.south().up(),
            feet.east(),
            feet.east().up(),
            feet.west(),
            feet.west().up()
        }) if (isCover(world, pos)) sources.add(pos);
    }

    private static boolean covered(WorldView world, BlockPos pos, Map<BlockPos, Boolean> checked) {
        return checked.computeIfAbsent(pos.toImmutable(), p -> isCoveredBank(world, p));
    }

    public static boolean canSupportPopulation(ServerWorld world, BlockPos feet) {
        int cap = RiversAndRoots.CONFIG == null ? 6 : RiversAndRoots.CONFIG.waterVoleLocalPopulationCap;
        return cap > 0
                && world.getEntitiesByClass(
                                        WaterVoleEntity.class,
                                        new Box(feet).expand(POPULATION_RADIUS, 8, POPULATION_RADIUS),
                                        WaterVoleEntity::isAlive)
                                .size()
                        < cap
                && connectedCover(world, feet, REQUIRED_CONNECTED_COVER) >= REQUIRED_CONNECTED_COVER;
    }
    /** Sample at most 24 columns × five local heights. No heightmap or chunk requests. */
    public static @Nullable BlockPos findCoveredBank(ServerWorld world, BlockPos center, int radius, Random random) {
        int r = Math.clamp(radius, 1, 12);
        if (isCoveredBank(world, center)) return center.toImmutable();
        for (int n = 0; n < 24; n++) {
            int x = random.nextInt(r * 2 + 1) - r, z = random.nextInt(r * 2 + 1) - r;
            for (int dy : new int[] {0, 1, -1, 2, -2}) {
                BlockPos feet = center.add(x, dy, z);
                if (isCoveredBank(world, feet)) return feet;
            }
        }
        return null;
    }

    /**
     * Firm, dry footing a vole can stand on, natural bank or not: no fluid or collision where it stands, and a solid
     * top beneath it.
     */
    public static boolean canStand(WorldView world, BlockPos feet) {
        if (!readable(world, feet) || !readable(world, feet.down())) return false;
        BlockState state = world.getBlockState(feet);
        if (WaterVoleBurrowBlock.usable(state)) return false;
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(world, feet).isEmpty()
                && world.getBlockState(feet.down()).isSideSolidFullSquare(world, feet.down(), Direction.UP);
    }

    /** How many bearings, and how many blocks along each, a swimming vole looks for the nearest way out. */
    public static final int EXIT_BEARINGS = 16, EXIT_REACH = 12;

    /**
     * The nearest place a vole floating in {@code water} can climb out: looking along {@link #EXIT_BEARINGS} bearings
     * across the surface, at most {@link #EXIT_REACH} blocks each, for the first shore that is either level with the
     * water or one block above it. A covered bank is preferred to bare soil, and bare soil to stone, by a couple of
     * blocks' swim each; {@code skip} rules out places that already failed. At most a couple of hundred cells, no
     * chunk requests.
     */
    public static @Nullable BlockPos findExit(WorldView world, Vec3d from, BlockPos water, Predicate<BlockPos> skip) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int bearing = 0; bearing < EXIT_BEARINGS; bearing++) {
            double angle = bearing * Math.PI * 2 / EXIT_BEARINGS, dx = Math.cos(angle), dz = Math.sin(angle);
            BlockPos last = water;
            for (double distance = .5; distance <= EXIT_REACH; distance += .5) {
                BlockPos cell = BlockPos.ofFloored(from.x + dx * distance, water.getY(), from.z + dz * distance);
                if (cell.equals(last)) continue;
                if (!readable(world, cell)) break;
                if (isSurfaceWater(world, cell)) {
                    last = cell;
                    continue;
                }
                BlockPos exit = exitAbove(world, last, cell);
                if (exit != null && !skip.test(exit)) {
                    double score = distance + (isCoveredBank(world, exit) ? 0 : isDryBank(world, exit) ? 2 : 4);
                    if (score < bestScore) {
                        bestScore = score;
                        best = exit;
                    }
                }
                break;
            }
        }
        return best;
    }

    /**
     * True when a vole floating at {@code from} in {@code water} can swim straight across open surface water to the
     * foot of {@code exit}, a shore level with the water or one block above it, within {@link #EXIT_REACH}.
     */
    public static boolean straightSwim(WorldView world, Vec3d from, BlockPos water, BlockPos exit) {
        int rise = exit.getY() - water.getY();
        if (rise < 1 || rise > 2) return false;
        double dx = exit.getX() + .5 - from.x, dz = exit.getZ() + .5 - from.z, length = Math.hypot(dx, dz);
        if (length > EXIT_REACH) return false;
        BlockPos last = water;
        for (double along = 0; along < length; along += .25) {
            BlockPos cell =
                    BlockPos.ofFloored(from.x + dx * along / length, water.getY(), from.z + dz * along / length);
            if (cell.getX() == exit.getX() && cell.getZ() == exit.getZ()) return exitAbove(world, last, cell) != null;
            if (!isSurfaceWater(world, cell)) return false;
            last = cell;
        }
        return false;
    }

    /** Where a vole floating in {@code water} lands climbing onto {@code shore} beside it, or null if it cannot. */
    private static @Nullable BlockPos exitAbove(WorldView world, BlockPos water, BlockPos shore) {
        // Diagonal steps only round an open corner, never between two blocks.
        if (water.getX() != shore.getX() && water.getZ() != shore.getZ()) {
            BlockPos a = new BlockPos(shore.getX(), water.getY(), water.getZ());
            BlockPos b = new BlockPos(water.getX(), water.getY(), shore.getZ());
            if (!isSurfaceWater(world, a) && !isSurfaceWater(world, b)) return null;
        }
        if (canStand(world, shore.up())) return shore.up();
        // A bank a whole block above the surface needs room to jump up out of the water first.
        BlockPos high = shore.up(2);
        return readable(world, water.up(2))
                        && world.getBlockState(water.up(2))
                                .getCollisionShape(world, water.up(2))
                                .isEmpty()
                        && canStand(world, high)
                ? high
                : null;
    }

    public static @Nullable BlockPos findSurfaceWater(ServerWorld world, BlockPos center, int radius, Random random) {
        int r = Math.clamp(radius, 1, 6);
        for (int n = 0; n < 20; n++) {
            int x = random.nextInt(r * 2 + 1) - r, z = random.nextInt(r * 2 + 1) - r;
            for (int dy : new int[] {0, -1, 1, -2, 2}) {
                BlockPos water = center.add(x, dy, z);
                if (isSurfaceWater(world, water) && !world.getBiome(water).isIn(BiomeTags.IS_OCEAN)) return water;
            }
        }
        return null;
    }
}
