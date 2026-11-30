package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverForageBlockEntity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/** A small, diverse set of real channel positions; the full planner chooses among them. */
final class BeaverRiverSites {
    static final int MAX_ANCHORS = 8;
    private static final int[] DISTANCES = {3, 5, 7, 9, 12, 16};
    private static final int[] SIDES = {0, -1, 1, -3, 3, -6, 6};

    private record Ranked(BeaverEngineering.RiverSite site, int score) {}

    private BeaverRiverSites() {}

    static @Nullable BeaverEngineering.RiverSite first(ServerWorld world, BlockPos water, @Nullable BlockPos forage) {
        var choices = candidates(world, water, forage);
        return choices.isEmpty() ? null : choices.getFirst();
    }

    static List<BeaverEngineering.RiverSite> candidates(ServerWorld world, BlockPos water, @Nullable BlockPos forage) {
        List<Ranked> possible = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<Long, BlockPos> connected = connectedWater(world, water);
        if (connected.isEmpty()) return List.of();
        int ew = width(world, water, Direction.EAST), ns = width(world, water, Direction.NORTH);
        Direction preferred = ew <= ns ? Direction.NORTH : Direction.EAST;
        Direction[] directions = {
            preferred, preferred.getOpposite(), preferred.rotateYClockwise(), preferred.rotateYCounterclockwise()
        };
        for (Direction upstream : directions)
            for (int distance : DISTANCES)
                for (int side : SIDES) {
                    BlockPos column = water.offset(upstream, distance).offset(upstream.rotateYClockwise(), side);
                    BlockPos p = connected.get(ChunkPos.toLong(column.getX(), column.getZ()));
                    if (p == null) continue;
                    // Only this proposed cache has to be kept out of the pool. Other unused caches
                    // are ordinary protected cells, not a reason to reject an entire stretch.
                    int projection = forage == null
                            ? -distance
                            : (forage.getX() - p.getX()) * upstream.getOffsetX()
                                    + (forage.getZ() - p.getZ()) * upstream.getOffsetZ();
                    if (forage != null && projection > -2) continue;
                    int cross = width(world, p, upstream.rotateYClockwise()), along = width(world, p, upstream);
                    if (cross > BeaverEngineering.MAX_DAM_SPAN) continue;
                    String key = p.asLong() + ":" + upstream.getId();
                    if (!seen.add(key)) continue;
                    int score = cross * 3
                            + Math.max(0, cross - along) * 2
                            + distance
                            + Math.abs(side) * 2
                            + Math.abs(p.getY() - water.getY()) * 4;
                    possible.add(new Ranked(new BeaverEngineering.RiverSite(p.toImmutable(), upstream), score));
                }
        // Existing caches and older colonies can also use the local water directly.
        if (forage == null && BeaverForageBlockEntity.usableWater(world, water))
            for (Direction d : directions) {
                if (width(world, water, d.rotateYClockwise()) <= BeaverEngineering.MAX_DAM_SPAN)
                    possible.add(new Ranked(
                            new BeaverEngineering.RiverSite(water.toImmutable(), d),
                            width(world, water, d.rotateYClockwise()) * 3));
            }
        possible.sort(Comparator.comparingInt(Ranked::score)
                .thenComparingLong(r -> r.site.pos().asLong())
                .thenComparingInt(r -> r.site.upstream().getId()));
        List<BeaverEngineering.RiverSite> result = new ArrayList<>();
        // Give each flow direction a chance before filling the remaining slots with
        // spatial alternatives. A failure at one bend must not exhaust all eight slots.
        for (Direction d : directions)
            for (var r : possible)
                if (r.site.upstream() == d) {
                    result.add(r.site);
                    break;
                }
        for (var r : possible) {
            if (result.size() >= MAX_ANCHORS) break;
            boolean duplicate = false;
            for (var prior : result)
                if (prior.upstream() == r.site.upstream() && horizontal(prior.pos(), r.site.pos()) < 9) {
                    duplicate = true;
                    break;
                }
            if (!duplicate) result.add(r.site);
        }
        result.sort(Comparator.comparingInt(site -> possible.stream()
                .filter(r -> r.site.equals(site))
                .mapToInt(Ranked::score)
                .min()
                .orElse(0)));
        return List.copyOf(result);
    }

    private static @Nullable BlockPos surface(ServerWorld world, BlockPos p) {
        for (int dy : new int[] {0, 1, -1, 2, -2}) {
            BlockPos q = p.up(dy);
            if (BeaverForageBlockEntity.usableWater(world, q)) return q;
        }
        return null;
    }
    /** Candidates must use the healthy entrance's water body, not a nearby isolated pond. */
    private static Map<Long, BlockPos> connectedWater(ServerWorld world, BlockPos start) {
        Map<Long, BlockPos> result = new HashMap<>();
        if (!BeaverForageBlockEntity.usableWater(world, start)) return result;
        ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
        frontier.add(start);
        result.put(ChunkPos.toLong(start.getX(), start.getZ()), start);
        while (!frontier.isEmpty() && result.size() < 2048) {
            BlockPos from = frontier.removeFirst();
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos adjacent = from.offset(direction);
                long column = ChunkPos.toLong(adjacent.getX(), adjacent.getZ());
                if (result.containsKey(column) || horizontal(adjacent, start) > 24 * 24) continue;
                BlockPos to = surface(world, adjacent);
                if (to == null) continue;
                BlockPos high = from.getY() >= to.getY() ? from : to;
                boolean connected = true;
                for (int y = high.getY() - 1; y >= Math.min(from.getY(), to.getY()); y--) {
                    BlockPos q = new BlockPos(high.getX(), y, high.getZ());
                    var state = world.getBlockState(q);
                    if (!state.getFluidState().isIn(FluidTags.WATER)
                            || !state.getCollisionShape(world, q).isEmpty()) {
                        connected = false;
                        break;
                    }
                }
                if (connected) {
                    result.put(column, to);
                    frontier.addLast(to);
                }
            }
        }
        return result;
    }

    private static int width(ServerWorld world, BlockPos p, Direction axis) {
        int total = 1;
        for (Direction side : new Direction[] {axis, axis.getOpposite()})
            for (int i = 1; i <= 16; i++) {
                BlockPos q = p.offset(side, i);
                if (!BeaverEngineering.loaded(world, q)
                        || !world.getFluidState(q).isIn(FluidTags.WATER)) break;
                total++;
            }
        return total;
    }

    private static long horizontal(BlockPos a, BlockPos b) {
        long dx = (long) a.getX() - b.getX(), dz = (long) a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }
}
