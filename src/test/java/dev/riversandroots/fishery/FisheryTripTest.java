package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

final class FisheryTripTest {
    @Test
    void cancellingAtAnyPhaseStartsTheReturnAtTheActualHullPosition() {
        for (long seed : new long[] {0, 17, 395}) {
            FisheryTrip trip = FisheryTrip.random(bentRoute(40), seed);
            for (int tick = 0; tick <= trip.returnEnd(); tick += 17) {
                var before = FisheryAnimation.pose(trip, tick);
                float resumed = FisheryAnimation.returnTickAt(trip, tick);
                var after = FisheryAnimation.pose(trip, resumed);
                assertTrue(
                        before.position().subtract(after.position()).horizontalLength() < .0002,
                        "Cancelling the licence must turn a real boat around at its current position, not teleport it home");
                assertTrue(resumed >= trip.returnStart() && resumed <= trip.returnEnd());
            }
        }
    }

    private static List<BlockPos> bentRoute(int length) {
        List<BlockPos> route = new ArrayList<>();
        for (int i = 0; i <= length; i++)
            route.add(new BlockPos(Math.min(i, length / 2), 63, Math.max(0, i - length / 2)));
        return route;
    }

    @Test
    void newTripsGetIndependentDepartureSpeedPausesAndFishingTimes() {
        var timings = new HashSet<String>();
        var fishingTimes = new HashSet<Integer>();
        int paused = 0;
        for (long seed = 0; seed < 64; seed++) {
            var trip = FisheryTrip.random(bentRoute(80), seed);
            timings.add(trip.departure() + ":" + trip.outwardTicks() + ":" + trip.returnTicks());
            fishingTimes.add(trip.fishingTicks());
            if (trip.pauseTicks() > 0) paused++;
        }
        assertTrue(timings.size() > 50, "Independent skiffs must not share a fixed fleet clock");
        assertTrue(fishingTimes.size() > 20);
        assertTrue(paused > 0 && paused < 64, "A rest pause is occasional, not synchronized");
    }

    @Test
    void evenLongTripsStayOverTheirWaterPathAndReturnExactlyToLaunch() {
        List<BlockPos> path = bentRoute(200);
        var trip = FisheryTrip.random(path, 456);
        assertTrue(
                trip.returnEnd() > 6_000 && trip.returnEnd() < 11_000,
                "A 200-block outing should now cruise at the requested 1–1.3 blocks/second, with real fishing and turn pauses");
        for (int t = 0; t <= trip.returnEnd(); t++) {
            var pose = FisheryAnimation.pose(trip, t);
            assertTrue(
                    path.stream()
                            .anyMatch(b -> pose.position().x >= b.getX()
                                    && pose.position().x <= b.getX() + 1
                                    && pose.position().z >= b.getZ()
                                    && pose.position().z <= b.getZ() + 1),
                    "A skiff cannot cut over the river bank");
        }
        var returned = FisheryAnimation.pose(trip, trip.returnEnd());
        assertEquals(.5, returned.position().x);
        assertEquals(.5, returned.position().z);
        assertEquals(1, returned.dockProgress());
        assertTrue(trip.docked(trip.returnEnd()));
    }

    @Test
    void forwardPaddlingUsesReversedRotationAndStopsDuringACruisePause() {
        var trip = new FisheryTrip(bentRoute(100), 0, 10, 600, 300, 40, 200, 600);
        float early = FisheryAnimation.pose(trip, 11).wheelAngle();
        float later = FisheryAnimation.pose(trip, 12).wheelAngle();
        assertTrue(later < early && later < 0, "The lower blades move astern to propel the bow forward");
        var paused = FisheryAnimation.pose(trip, 325);
        var stillPaused = FisheryAnimation.pose(trip, 335);
        assertEquals(paused.position().x, stillPaused.position().x);
        assertEquals(paused.position().z, stillPaused.position().z);
        assertFalse(paused.fishing());
    }

    @Test
    void newPlansCastAndLandAccordingToTheirOwnClock() {
        var trip = FisheryTrip.random(bentRoute(25), 98);
        var cast = FisheryAnimation.pose(trip, trip.outwardEnd() + 10);
        var retrieved = FisheryAnimation.pose(trip, trip.returnStart() + 10);
        assertTrue(cast.fishing());
        assertFalse(cast.returning());
        assertTrue(cast.rodAngle() > 60);
        assertTrue(retrieved.returning());
        assertFalse(retrieved.fishing());
        assertTrue(retrieved.catchLift() > 0);
        for (float t : new float[] {Float.NaN, Float.POSITIVE_INFINITY, -1000, 100000})
            assertTrue(Float.isFinite(FisheryAnimation.pose(trip, t).yaw()));
    }

    private static List<BlockPos> windingChannel() {
        return List.of(
                new BlockPos(0, 63, 0),
                new BlockPos(0, 63, -1),
                new BlockPos(0, 63, -2),
                new BlockPos(1, 63, -2),
                new BlockPos(2, 63, -2),
                new BlockPos(2, 63, -3),
                new BlockPos(2, 63, -4),
                new BlockPos(3, 63, -4),
                new BlockPos(4, 63, -4),
                new BlockPos(4, 63, -3),
                new BlockPos(4, 63, -2),
                new BlockPos(5, 63, -2),
                new BlockPos(6, 63, -2),
                new BlockPos(6, 63, -3),
                new BlockPos(6, 63, -4));
    }

    private static boolean overWater(List<BlockPos> route, double x, double z) {
        return route.stream()
                .anyMatch(cell -> x >= cell.getX() - 1e-8
                        && x <= cell.getX() + 1 + 1e-8
                        && z >= cell.getZ() - 1e-8
                        && z <= cell.getZ() + 1 + 1e-8);
    }

    @Test
    void roundedBendsKeepARealHullInsideOneBlockWaterAndBoundCruisingSpeed() {
        List<BlockPos> route = windingChannel();
        boolean sawCurvedPoint = false;
        for (long seed : new long[] {7, 19, 42, 109}) {
            var trip = FisheryTrip.random(route, seed);
            var previous = FisheryAnimation.pose(trip, 0, 0);
            for (int tick = 1; tick <= trip.returnEnd(); tick++) {
                var current = FisheryAnimation.pose(trip, tick, 0);
                double distance =
                        current.position().subtract(previous.position()).horizontalLength();
                assertTrue(
                        distance <= .0651,
                        "The boat must remain at or below 1.3 blocks/second, including curved movement; step="
                                + distance);
                double yawChange = ((current.yaw() - previous.yaw() + 540) % 360 + 360) % 360 - 180;
                assertTrue(
                        Math.abs(yawChange) < 6,
                        "Heading must turn gradually rather than snap at a waypoint; delta=" + yawChange);
                for (double x : new double[] {-.30, 0, .30})
                    for (double z : new double[] {-.30, 0, .30})
                        assertTrue(
                                overWater(route, current.position().x + x, current.position().z + z),
                                "The rendered hull clearance, not only its centre, must remain inside the narrow water corridor");
                double xFraction = current.position().x - Math.floor(current.position().x);
                double zFraction = current.position().z - Math.floor(current.position().z);
                if (Math.abs(xFraction - .5) > .025 && Math.abs(zFraction - .5) > .025) sawCurvedPoint = true;
                previous = current;
            }
        }
        assertTrue(
                sawCurvedPoint,
                "Narrow bends should have real curved positions, not only smoothed heading over a snapped grid path");
    }

    @Test
    void saveEquivalentPlansReproduceMotionAndSettleAtTheStationsMooringYaw() {
        var original = FisheryTrip.random(windingChannel(), 5678);
        var restored = new FisheryTrip(
                original.route(),
                original.seed(),
                original.departure(),
                original.outwardTicks(),
                original.pauseAfterTicks(),
                original.pauseTicks(),
                original.fishingTicks(),
                original.returnTicks());
        for (int t = 0; t <= original.returnEnd(); t += 17)
            assertEquals(FisheryAnimation.pose(original, t, -90), FisheryAnimation.pose(restored, t, -90));
        var parked = FisheryAnimation.pose(original, original.returnEnd(), -90);
        assertEquals(-90, ((parked.yaw() + 180) % 360 + 360) % 360 - 180, .0001);
        assertEquals(.5, parked.position().x);
        assertEquals(.5, parked.position().z);
        assertEquals(original.returnArrival() + FisheryTrip.MOORING_TICKS, original.returnEnd());
    }

    @Test
    void transportCurvesKeepTheFullLargerHullInsideNarrowBendsAndRetainCancellationPosition() {
        List<BlockPos> route = windingChannel();
        for (long seed : new long[] {7, 19, 42, 109}) {
            var trip = FisheryTrip.random(route, seed);
            for (int tick = 0; tick <= trip.returnEnd(); tick++) {
                var current = FisheryAnimation.transportPose(trip, tick, 0);
                for (double x : new double[] {-.45, 0, .45})
                    for (double z : new double[] {-.45, 0, .45})
                        assertTrue(
                                overWater(route, current.position().x + x, current.position().z + z),
                                "The full .90-block transport hull must fit each one-block river bend, not only its centre");
                if (tick % 17 == 0) {
                    var returning = FisheryAnimation.transportPose(trip, FisheryAnimation.returnTickAt(trip, tick), 0);
                    assertTrue(
                            current.position().subtract(returning.position()).horizontalLength() < .0002,
                            "Changing to the return phase must preserve the larger hull's actual route position");
                }
            }
        }
    }

    @Test
    void straightWaterCruiseReallyReachesTheRequestedOneToOnePointThreeBlocksPerSecond() {
        List<BlockPos> route = new ArrayList<>();
        for (int i = 0; i <= 100; i++) route.add(new BlockPos(i, 63, 0));
        for (long seed = 0; seed < 16; seed++) {
            FisheryTrip trip = FisheryTrip.random(route, seed);
            double peak = 0;
            for (int tick = 1; tick < trip.outwardEnd(); tick++) {
                var a = FisheryAnimation.pose(trip, tick - 1);
                var b = FisheryAnimation.pose(trip, tick);
                peak = Math.max(peak, b.position().subtract(a.position()).horizontalLength() * 20);
            }
            assertTrue(
                    peak >= .99 && peak <= 1.301,
                    "Cruise must meet the requested range rather than only cap an unchanged slow speed: " + peak);
        }
    }

    @Test
    void splittingFractionalCatchAcrossIndependentlyReturnedBoatsConservesEveryUnit() {
        for (int berths = 1; berths <= 5; berths++)
            for (long units : new long[] {1, 500_000, 1_999_999, 5_123_457, 30_000_000}) {
                long carry = 345_678;
                int landed = 0;
                long allocated = 0;
                for (int i = berths - 1; i >= 0; i--) {
                    long share = FisheryFleet.shareUnits(units, berths, i);
                    allocated += share;
                    landed += FisheryPolicy.earnedFish(carry, share);
                    carry = FisheryPolicy.remainingUnits(carry, share);
                }
                assertEquals(units, allocated);
                assertEquals(FisheryPolicy.earnedFish(345_678, units), landed);
                assertEquals(FisheryPolicy.remainingUnits(345_678, units), carry);
            }
    }
}
