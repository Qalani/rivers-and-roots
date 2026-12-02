package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

/** The natural delivery line: shaped grid routes, and the smooth curve a hull follows along them. */
final class TransportRouteShapingTest {
    private static final int Y = 62;

    /** A water map with an ordinary first-found breadth-first search, as the route planner runs it. */
    private static final class Water implements TransportRouteShaper.Graph {
        final Set<Long> cells = new HashSet<>();
        final Map<Long, Integer> distances = new HashMap<>();
        final Map<Long, BlockPos> parents = new HashMap<>();

        Water fill(int x0, int z0, int x1, int z1) {
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) cells.add(BlockPos.asLong(x, Y, z));
            return this;
        }

        Water clear(int x0, int z0, int x1, int z1) {
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) cells.remove(BlockPos.asLong(x, Y, z));
            return this;
        }

        boolean contains(int x, int z) {
            return cells.contains(BlockPos.asLong(x, Y, z));
        }

        /** The unshaped route: the search's own first-found parents. */
        List<BlockPos> search(BlockPos from, BlockPos to) {
            distances.clear();
            parents.clear();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            distances.put(from.asLong(), 0);
            queue.add(from);
            while (!queue.isEmpty()) {
                BlockPos at = queue.poll();
                if (at.equals(to)) break;
                for (Direction direction : Direction.Type.HORIZONTAL) {
                    BlockPos next = at.offset(direction);
                    if (!cells.contains(next.asLong()) || distances.containsKey(next.asLong())) continue;
                    distances.put(next.asLong(), distances.get(at.asLong()) + 1);
                    parents.put(next.asLong(), at);
                    queue.add(next);
                }
            }
            List<BlockPos> path = new ArrayList<>();
            for (BlockPos at = to; at != null; at = parents.get(at.asLong())) path.add(at);
            return List.copyOf(path.reversed());
        }

        List<BlockPos> shaped(BlockPos from, BlockPos to) {
            search(from, to);
            var shaper = new TransportRouteShaper(this, from, to);
            for (int n = 0; n < 1_000_000 && !shaper.done(); n++) shaper.step(1);
            assertTrue(shaper.done());
            return shaper.result();
        }

        TransportRouteChart chart(List<BlockPos> route) {
            return TransportRouteChart.survey(route, p -> cells.contains(p.asLong()));
        }

        @Override
        public int distance(BlockPos pos) {
            return distances.getOrDefault(pos.asLong(), -1);
        }

        @Override
        public BlockPos parent(BlockPos pos) {
            return parents.get(pos.asLong());
        }

        @Override
        public boolean water(BlockPos pos) {
            return cells.contains(pos.asLong());
        }
    }

    private static BlockPos at(int x, int z) {
        return new BlockPos(x, Y, z);
    }

    private static void assertRoute(Water water, List<BlockPos> route, BlockPos from, BlockPos to, int steps) {
        assertEquals(from, route.getFirst());
        assertEquals(to, route.getLast());
        assertEquals(steps, route.size() - 1, "Shaping never lengthens a shortest route");
        for (int i = 0; i < route.size(); i++) {
            assertTrue(water.contains(route.get(i).getX(), route.get(i).getZ()), "Every route cell is water");
            if (i > 0) assertEquals(1, route.get(i).getManhattanDistance(route.get(i - 1)), "Routes stay contiguous");
        }
    }

    /** Samples the whole line, checking the .90 hull's corners as the moving hull does. */
    private static void assertHullOverWater(Water water, List<TransportCurve.Cubic> cubics) {
        for (var cubic : cubics)
            for (int n = 0; n <= 400; n++) {
                Vec3d p = cubic.at(n / 400.0);
                for (int sx = -1; sx <= 1; sx += 2)
                    for (int sz = -1; sz <= 1; sz += 2)
                        assertTrue(
                                water.contains((int) Math.floor(p.x + sx * .45), (int) Math.floor(p.z + sz * .45)),
                                "The hull's corner stays over water at " + p);
            }
    }

    private static double offChord(BlockPos p, BlockPos from, BlockPos to) {
        double cx = to.getX() - from.getX(), cz = to.getZ() - from.getZ();
        return Math.abs((p.getX() - from.getX()) * cz - (p.getZ() - from.getZ()) * cx) / Math.hypot(cx, cz);
    }

    @Test
    void openWaterRoutesRunStraightInsteadOfTurningASquareCorner() {
        Water water = new Water().fill(-10, -10, 40, 40);
        BlockPos from = at(0, 0), to = at(24, 16);
        var plain = water.search(from, to);
        assertTrue(
                plain.stream().mapToDouble(p -> offChord(p, from, to)).max().orElse(0) > 6,
                "The unshaped search takes the right-angle corner this change replaces");
        var shaped = water.shaped(from, to);
        assertRoute(water, shaped, from, to, 40);
        for (BlockPos p : shaped) assertTrue(offChord(p, from, to) < .8, "The shaped route follows the direct line");
        var cubics = TransportCurve.plan(shaped, water.chart(shaped));
        assertHullOverWater(water, cubics);
        // Clear of the moorings, the line is straight: no ripple from the staircase of cells beneath it.
        Vec3d a = TransportCurve.centre(from),
                b = TransportCurve.centre(to),
                line = b.subtract(a).normalize();
        for (var cubic : cubics.subList(6, cubics.size() - 6))
            for (int n = 0; n <= 10; n++) {
                Vec3d off = cubic.at(n / 10.0).subtract(a);
                assertTrue(
                        Math.abs(off.x * line.z - off.z * line.x) < .2,
                        "Open water is crossed in one straight sweep: " + cubic.at(n / 10.0));
            }
        assertTrue(sharpestTurn(cubics) < 4, "The heading never jumps on a staircase: " + sharpestTurn(cubics));
    }

    /** The largest heading change between samples a twentieth of a block apart, in degrees. */
    private static double sharpestTurn(List<TransportCurve.Cubic> cubics) {
        double sharpest = 0;
        Vec3d previous = null;
        for (var cubic : cubics)
            for (int n = 0; n <= 20; n++) {
                Vec3d tangent = cubic.tangent(n / 20.0);
                if (previous != null)
                    sharpest = Math.max(
                            sharpest, Math.toDegrees(Math.acos(Math.clamp(tangent.dotProduct(previous), -1, 1))));
                previous = tangent;
            }
        return sharpest;
    }

    @Test
    void curvesStartAndEndExactlyAtTheMooringCells() {
        Water water = new Water().fill(-10, -10, 40, 40);
        var route = water.shaped(at(0, 0), at(20, 7));
        var cubics = TransportCurve.plan(route, water.chart(route));
        assertEquals(TransportCurve.centre(route.getFirst()), cubics.getFirst().a());
        assertEquals(TransportCurve.centre(route.getLast()), cubics.getLast().d());
    }

    @Test
    void aBendInAWideRiverIsOneRoundedTurnKeptOffTheBanks() {
        // A seven-wide river running east, then north.
        Water water = new Water().fill(0, 0, 30, 6).fill(24, -30, 30, 6);
        BlockPos from = at(1, 3), to = at(27, -28);
        var route = water.shaped(from, to);
        assertRoute(water, route, from, to, water.search(from, to).size() - 1);
        int banked = 0;
        for (BlockPos p : route.subList(2, route.size() - 2))
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    if (!water.contains(p.getX() + dx, p.getZ() + dz)) {
                        banked++;
                        dx = dz = 2;
                    }
        assertEquals(0, banked, "Away from its moorings the route keeps a cell of water to either side");
        var cubics = TransportCurve.plan(route, water.chart(route));
        assertHullOverWater(water, cubics);
        double sharpest = sharpestTurn(cubics);
        assertTrue(sharpest < 8, "The heading turns gradually, never square to the grid: " + sharpest);
    }

    @Test
    void oneBlockCanalsKeepTheWholeHullInsideTheirCells() {
        // A one-wide canal with right-angle corners: nothing beside it is water.
        Water water = new Water()
                .fill(0, 0, 12, 0)
                .fill(12, 0, 12, 9)
                .fill(4, 9, 12, 9)
                .fill(4, 9, 4, 16);
        BlockPos from = at(0, 0), to = at(4, 16);
        var route = water.shaped(from, to);
        assertRoute(water, route, from, to, 12 + 9 + 8 + 7);
        assertHullOverWater(water, TransportCurve.plan(route, water.chart(route)));
    }

    @Test
    void narrowDiagonalChannelsAreFollowedStepByStep() {
        // Two cells wide on the diagonal: a straight diagonal line would put the hull's corner on the bank.
        Water water = new Water();
        for (int i = 0; i < 20; i++) water.fill(i, i, i + 1, i);
        BlockPos from = at(0, 0), to = at(19, 19);
        var route = water.shaped(from, to);
        assertRoute(water, route, from, to, 38);
        assertHullOverWater(water, TransportCurve.plan(route, water.chart(route)));
    }

    @Test
    void randomWaterNeverPutsTheHullAground() {
        Random random = new Random(91);
        for (int trial = 0; trial < 60; trial++) {
            Water water = new Water().fill(0, 0, 47, 47);
            for (int n = 0; n < 14; n++) {
                int x = random.nextInt(48), z = random.nextInt(48);
                water.clear(x, z, x + random.nextInt(7), z + random.nextInt(7));
            }
            BlockPos from = at(random.nextInt(48), random.nextInt(48)), to = at(random.nextInt(48), random.nextInt(48));
            if (!water.contains(from.getX(), from.getZ()) || !water.contains(to.getX(), to.getZ()) || from.equals(to))
                continue;
            var plain = water.search(from, to);
            if (!plain.getFirst().equals(from)) continue;
            var route = water.shaped(from, to);
            assertRoute(water, route, from, to, plain.size() - 1);
            assertHullOverWater(water, TransportCurve.plan(route, water.chart(route)));
            // A chart that knows only the route's own cells, like a voyage into terrain nobody has loaded.
            var blind = new Water();
            route.forEach(p -> blind.cells.add(p.asLong()));
            assertHullOverWater(blind, TransportCurve.plan(route, blind.chart(route)));
        }
    }

    @Test
    void shapingRespectsItsWorkBudget() {
        Water water = new Water().fill(-10, -10, 60, 60);
        BlockPos from = at(0, 0), to = at(50, 35);
        water.search(from, to);
        var shaper = new TransportRouteShaper(water, from, to);
        int calls = 0;
        while (!shaper.done()) {
            assertTrue(shaper.step(3) <= 3, "A slice never exceeds the work it was given");
            assertTrue(++calls < 100_000);
        }
        assertRoute(water, shaper.result(), from, to, 85);
    }

    @Test
    void rastersAreExactlyAsLongAsTheirManhattanDistance() {
        for (int dx = -9; dx <= 9; dx++)
            for (int dz = -9; dz <= 9; dz++) {
                var line = TransportRouteShaper.raster(at(3, 4), at(3 + dx, 4 + dz));
                assertEquals(Math.abs(dx) + Math.abs(dz) + 1, line.size());
                assertEquals(at(3 + dx, 4 + dz), line.getLast());
                for (int i = 1; i < line.size(); i++)
                    assertEquals(1, line.get(i).getManhattanDistance(line.get(i - 1)));
            }
    }

    @Test
    void chartsRoundTripAndRejectAnotherRoute() {
        Water water = new Water().fill(0, 0, 9, 9).clear(5, 5, 5, 5);
        var route = water.shaped(at(0, 0), at(9, 9));
        var chart = water.chart(route);
        assertEquals(chart, TransportRouteChart.fromBytes(chart.toBytes(), route.size()));
        assertNull(TransportRouteChart.fromBytes(chart.toBytes(), route.size() + 1));
    }
}
