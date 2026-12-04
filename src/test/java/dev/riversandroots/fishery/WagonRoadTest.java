package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import org.junit.jupiter.api.Test;

/** The road a Cargo Wagon drives: taut across open ground, never off it, never down a cliff. */
final class WagonRoadTest {
    /** The wheels' own check while driving: half the wagon's 0.90 width, less 0.02. */
    private static final double WHEELS = .43;

    /** Flat ground at y 64 over a square, with holes (ponds, trees) where nothing can drive. */
    private record Field(int size, Set<Long> holes, int[][] height) implements WagonRoad.Ground {
        static Field flat(int size) {
            int[][] height = new int[size][size];
            for (int[] row : height) java.util.Arrays.fill(row, 64);
            return new Field(size, new HashSet<>(), height);
        }

        Field hole(int x, int z) {
            holes.add(BlockPos.asLong(x, 0, z));
            return this;
        }

        @Override
        public double floor(BlockPos cell) {
            int x = cell.getX(), z = cell.getZ();
            if (x < 0 || z < 0 || x >= size || z >= size || holes.contains(BlockPos.asLong(x, 0, z))) return Double.NaN;
            return cell.getY() == height[x][z] ? height[x][z] : Double.NaN;
        }

        BlockPos cell(int x, int z) {
            return new BlockPos(x, height[x][z], z);
        }
    }

    /** East then south, one block at a time: the staircase an A* route makes across open ground. */
    private static List<BlockPos> staircase(Field field, int from, int to) {
        List<BlockPos> route = new ArrayList<>();
        int x = from, z = from;
        route.add(field.cell(x, z));
        while (x < to || z < to) {
            if (x <= z && x < to) x++;
            else z++;
            route.add(field.cell(x, z));
        }
        return route;
    }

    private static void assertDrivable(Field field, List<BlockPos> route, List<Integer> road) {
        var points = WagonRoad.trace(route, road, .05);
        double previous = Double.NaN;
        for (var p : points) {
            for (int sx = -1; sx <= 1; sx += 2)
                for (int sz = -1; sz <= 1; sz += 2) {
                    int x = MathHelper.floor(p.x() + sx * WHEELS), z = MathHelper.floor(p.z() + sz * WHEELS);
                    assertTrue(
                            x >= 0
                                    && z >= 0
                                    && x < field.size()
                                    && z < field.size()
                                    && !field.holes().contains(BlockPos.asLong(x, 0, z)),
                            "A wheel at " + p + " is off the drivable ground");
                }
            double ground = field.height()[MathHelper.floor(p.x())][MathHelper.floor(p.z())];
            if (!Double.isNaN(previous)) assertTrue(Math.abs(ground - previous) <= 1, "The road never drops a cliff");
            previous = ground;
        }
    }

    private static double maxTurnPerBlock(List<BlockPos> route, List<Integer> road) {
        var points = WagonRoad.trace(route, road, 1 / 16.0);
        double worst = 0;
        for (int i = 1; i < points.size(); i++) {
            var a = points.get(i - 1);
            var b = points.get(i);
            double dot = Math.clamp(a.dx() * b.dx() + a.dz() * b.dz(), -1, 1);
            double step = Math.hypot(b.x() - a.x(), b.z() - a.z());
            if (step > 1e-6) worst = Math.max(worst, Math.toDegrees(Math.acos(dot)) / step);
        }
        return worst;
    }

    @Test
    void anOpenFieldStaircaseBecomesAFewLongStraights() {
        var field = Field.flat(24);
        var route = staircase(field, 2, 18);
        var road = WagonRoad.plan(field, route);
        assertTrue(WagonRoad.valid(road, route.size()), "A road always starts and ends on the route's own cells");
        assertTrue(road.size() <= 6, "Thirty-odd staircase steps pull taut into a handful of corners: " + road.size());
        assertDrivable(field, route, road);
        // The old curve turned ninety degrees inside a tenth of a block, every block.
        assertTrue(maxTurnPerBlock(route, road) < 120, "No bend is tighter than a gentle curve");
        var points = WagonRoad.trace(route, road, 1 / 16.0);
        assertEquals(route.getFirst().getX() + .5, points.getFirst().x(), 1e-9);
        assertEquals(route.getLast().getZ() + .5, points.getLast().z(), 1e-9);
        double length = 0;
        for (int i = 1; i < points.size(); i++)
            length += Math.hypot(
                    points.get(i).x() - points.get(i - 1).x(),
                    points.get(i).z() - points.get(i - 1).z());
        assertTrue(length < (route.size() - 1) * .8, "Cutting across is much shorter than the staircase: " + length);
    }

    @Test
    void theRoadKeepsEveryWheelOffAPondInTheWay() {
        var field = Field.flat(24);
        // A pond right beside the staircase, on the side a straight diagonal would cut across.
        var route = staircase(field, 2, 18);
        for (int x = 6; x <= 12; x++) for (int z = x + 1; z <= x + 3; z++) field.hole(x, z);
        for (var cell : route) assertFalse(Double.isNaN(field.floor(cell)), "The test route itself is drivable");
        var road = WagonRoad.plan(field, route);
        assertTrue(WagonRoad.valid(road, route.size()));
        assertDrivable(field, route, road);
    }

    @Test
    void aNarrowLaneBetweenTreesStaysOnItsOwnCells() {
        var field = Field.flat(24);
        // Trees on both sides of every staircase cell except the route itself: no shortcut fits.
        var route = staircase(field, 2, 12);
        Set<Long> keep = new HashSet<>();
        for (var cell : route) keep.add(BlockPos.asLong(cell.getX(), 0, cell.getZ()));
        for (int x = 0; x < 24; x++)
            for (int z = 0; z < 24; z++) if (!keep.contains(BlockPos.asLong(x, 0, z))) field.hole(x, z);
        var road = WagonRoad.plan(field, route);
        assertTrue(WagonRoad.valid(road, route.size()));
        assertDrivable(field, route, road);
    }

    @Test
    void aTwoBlockCliffIsOnlyCrossedByItsRamp() {
        var field = Field.flat(24);
        // A high terrace from x 8, two blocks up, reached by a one-block ramp at z 12.
        for (int x = 8; x < 24; x++) for (int z = 0; z < 24; z++) field.height()[x][z] = 66;
        field.height()[8][12] = 65;
        field.height()[9][12] = 66;
        List<BlockPos> route = new ArrayList<>();
        for (int z = 4; z <= 12; z++) route.add(field.cell(2, z));
        for (int x = 3; x <= 12; x++) route.add(field.cell(x, 12));
        for (int z = 11; z >= 4; z--) route.add(field.cell(12, z));
        var road = WagonRoad.plan(field, route);
        assertTrue(WagonRoad.valid(road, route.size()));
        var points = WagonRoad.trace(route, road, .05);
        assertTrue(
                points.stream().anyMatch(p -> MathHelper.floor(p.x()) == 8 && MathHelper.floor(p.z()) == 12),
                "The road climbs by the ramp");
        // Never a two-block step anywhere along it, so it cannot have gone up the cliff face.
        assertDrivable(field, route, road);
    }

    @Test
    void cornersRoundTripThroughTheirSavedForm() {
        int corner = WagonRoad.corner(321, 1.8);
        assertEquals(321, WagonRoad.index(corner));
        assertEquals(1.75, WagonRoad.cut(corner), 1e-9, "Roundings are saved in sixteenths, never larger");
        assertTrue(WagonRoad.valid(List.of(0, WagonRoad.corner(3, .5), 9), 10));
        assertFalse(WagonRoad.valid(List.of(0, 9), 11), "A road belongs to a route of one length");
        assertFalse(WagonRoad.valid(List.of(0, 5, 4, 9), 10), "Corners run forward");
        assertFalse(WagonRoad.valid(List.of(1, 9), 10), "A road starts on the first cell");
        assertFalse(WagonRoad.valid(List.of(0), 10));
    }

    @Test
    void aWagonTripDrivesItsRoadAndIsTimedByIt() {
        var field = Field.flat(24);
        var route = staircase(field, 2, 18);
        var road = WagonRoad.plan(field, route);
        var paved = FisheryTrip.delivery(route, 7L, road);
        var plain = FisheryTrip.delivery(route, 7L);
        assertEquals(road, paved.road(), "The trip keeps its road");
        assertTrue(plain.road().isEmpty());
        assertTrue(
                paved.outwardTicks() < plain.outwardTicks() * .85,
                "Straight across is quicker than ninety turns: " + paved.outwardTicks() + " vs "
                        + plain.outwardTicks());
        assertTrue(
                new FisheryTrip(route, 1, 0, 200, 50, 0, 160, 200, List.of(0, 5))
                        .road()
                        .isEmpty(),
                "A road that does not fit its route is dropped");
        float previousYaw =
                FisheryAnimation.wagonPose(paved, paved.departure() + 90, 0).yaw();
        for (int t = paved.departure() + 91; t < paved.outwardEnd(); t++) {
            var pose = FisheryAnimation.wagonPose(paved, t, 0);
            float turn = Math.abs(MathHelper.wrapDegrees(pose.yaw() - previousYaw));
            assertTrue(turn < 12, "The wagon's heading changes gently, never a snap: " + turn + " at " + t);
            previousYaw = pose.yaw();
        }
        var end = FisheryAnimation.wagonPose(paved, paved.outwardEnd(), 0).position();
        assertEquals(route.getLast().getX() + .5, end.x, 1e-6, "It still arrives exactly at its berth");
        assertEquals(route.getLast().getZ() + .5, end.z, 1e-6);
    }

    /** Open water at y 62 over a square, with banks where a hull cannot float. */
    private record Lake(int size, Set<Long> banks) implements WagonRoad.Water {
        static Lake open(int size) {
            return new Lake(size, new HashSet<>());
        }

        Lake bank(int x, int z) {
            banks.add(BlockPos.asLong(x, 62, z));
            return this;
        }

        @Override
        public boolean open(BlockPos cell) {
            return cell.getY() == 62
                    && cell.getX() >= 0
                    && cell.getZ() >= 0
                    && cell.getX() < size
                    && cell.getZ() < size
                    && !banks.contains(cell.asLong());
        }
    }

    private static List<BlockPos> waterStaircase(int from, int to) {
        List<BlockPos> route = new ArrayList<>();
        int x = from, z = from;
        route.add(new BlockPos(x, 62, z));
        while (x < to || z < to) {
            if (x <= z && x < to) x++;
            else z++;
            route.add(new BlockPos(x, 62, z));
        }
        return route;
    }

    private static void assertAfloat(Lake lake, List<BlockPos> route, List<Integer> road, double half) {
        for (var p : WagonRoad.trace(route, road, .05))
            for (int sx = -1; sx <= 1; sx += 2)
                for (int sz = -1; sz <= 1; sz += 2)
                    assertTrue(
                            lake.open(new BlockPos(
                                    MathHelper.floor(p.x() + sx * half), 62, MathHelper.floor(p.z() + sz * half))),
                            "The hull stays over open water at " + p);
    }

    @Test
    void aRiverStaircaseIsRowedStraightAcrossOpenWater() {
        var lake = Lake.open(24);
        var route = waterStaircase(2, 18);
        var road = WagonRoad.planWater(lake, route, .47);
        assertTrue(WagonRoad.valid(road, route.size()));
        assertTrue(road.size() <= 6, "A cargo skiff crosses open water in a few straights: " + road.size());
        assertAfloat(lake, route, road, .47);
        assertTrue(maxTurnPerBlock(route, road) < 120, "No bend is tighter than a gentle curve");
        assertTrue(WagonRoad.shortcutCells(route, road, .3).size() > 0, "The straights cross water off the route");
    }

    @Test
    void aSkiffKeepsItsHullOffTheBankItRowsRound() {
        var lake = Lake.open(24);
        var route = waterStaircase(2, 18);
        // A spit of bank right beside the staircase, where a straight diagonal would cut across.
        for (int x = 6; x <= 12; x++) for (int z = x + 1; z <= x + 3; z++) lake.bank(x, z);
        var road = WagonRoad.planWater(lake, route, .32);
        assertTrue(WagonRoad.valid(road, route.size()));
        assertAfloat(lake, route, road, .32);
        for (var cell : WagonRoad.shortcutCells(route, road, .3))
            assertTrue(lake.open(cell), "Every shortcut crosses only open water: " + cell);
    }

    @Test
    void aNarrowChannelStaysOnItsOwnWaterAndRoutesOffOneLevelAreLeftAlone() {
        var lake = Lake.open(24);
        var route = waterStaircase(2, 12);
        Set<Long> keep = new HashSet<>();
        for (var cell : route) keep.add(cell.asLong());
        for (int x = 0; x < 24; x++)
            for (int z = 0; z < 24; z++) if (!keep.contains(BlockPos.asLong(x, 62, z))) lake.bank(x, z);
        var road = WagonRoad.planWater(lake, route, .47);
        if (!road.isEmpty()) assertAfloat(lake, route, road, .47);
        List<BlockPos> uneven = new ArrayList<>(waterStaircase(2, 8));
        uneven.add(new BlockPos(8, 63, 9));
        assertTrue(WagonRoad.planWater(lake, uneven, .3).isEmpty(), "A skiff route is all on one level");
    }

    @Test
    void aFishingTripRowsItsRoadAndIsTimedByIt() {
        var lake = Lake.open(24);
        var route = waterStaircase(2, 18);
        var road = WagonRoad.planWater(lake, route, .32);
        var taut = FisheryTrip.random(route, 9L, road);
        var plain = FisheryTrip.random(route, 9L);
        assertEquals(road, taut.road());
        assertEquals(plain.departure(), taut.departure(), "The same seed keeps the same departure and pauses");
        assertTrue(taut.outwardTicks() < plain.outwardTicks(), "Straight across is quicker than weaving");
        var nbt = new net.minecraft.nbt.NbtCompound();
        taut.writeRoad(nbt);
        assertEquals(road, FisheryTrip.readRoad(nbt), "The road saves with the trip");
        float previousYaw =
                FisheryAnimation.pose(taut, taut.departure() + 90, 0).yaw();
        for (int t = taut.departure() + 91; t < taut.outwardEnd(); t++) {
            float yaw = FisheryAnimation.pose(taut, t, 0).yaw();
            assertTrue(
                    Math.abs(MathHelper.wrapDegrees(yaw - previousYaw)) < FisherySkiffEntity.SKIFF_TURN_RATE,
                    "A fishing skiff's heading changes gently at " + t);
            previousYaw = yaw;
        }
    }

    @Test
    void hullsTurnAtTheirOwnRate() {
        assertEquals(8, FisheryAnimation.turnToward(0, 170, FisherySkiffEntity.SKIFF_TURN_RATE), 1e-6);
        assertEquals(-12, FisheryAnimation.turnToward(0, -90, FisherySkiffEntity.WAGON_TURN_RATE), 1e-6);
        assertEquals(175, FisheryAnimation.turnToward(170, 175, 8), 1e-6, "A small turn finishes at once");
        assertEquals(
                -176, MathHelper.wrapDegrees(FisheryAnimation.turnToward(176, -170, 8)), 1e-4, "The short way round");
    }
}
