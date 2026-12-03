package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Random;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

/** How a Carrier's Hut Cogling finds its way round another one standing between it and where it is going. */
class CarrierTrafficTest {
    /** Centre-to-centre distance, along an axis, at which two Coglings' collision boxes stop overlapping. */
    private static final double TOUCH = 2 * CarrierTraffic.HALF - CarrierTraffic.MARGIN;

    @Test
    void aClearLineNeedsNoWayRound() {
        Vec3d body = new Vec3d(0, 0, 0);
        assertTrue(CarrierTraffic.around(new Vec3d(-1, 0, 1), new Vec3d(1, 0, 1), body)
                .isEmpty());
        assertTrue(CarrierTraffic.around(new Vec3d(-1, 0, .3), new Vec3d(1, 0, .3), body)
                .isEmpty());
    }

    @Test
    void aBodyInTheWayIsPassedByItsNearerSide() {
        Vec3d body = new Vec3d(0, 0, 0);
        List<Vec3d> ways = CarrierTraffic.around(new Vec3d(-1, 0, .1), new Vec3d(1, 0, .1), body);
        assertFalse(ways.isEmpty());
        // Passing on the +z side is shorter when both ends are a little to that side.
        assertTrue(ways.getFirst().z > 0, "First way: " + ways.getFirst());
        for (Vec3d way : ways)
            assertTrue(Math.abs(way.x) >= CarrierTraffic.CLEAR || Math.abs(way.z) >= CarrierTraffic.CLEAR);
    }

    @Test
    void segmentsAreTestedAgainstTheOpenSquare() {
        Vec3d centre = new Vec3d(0, 0, 0);
        assertTrue(CarrierTraffic.crosses(new Vec3d(-1, 0, 0), new Vec3d(1, 0, 0), centre, .3));
        assertFalse(CarrierTraffic.crosses(new Vec3d(-1, 0, .3), new Vec3d(1, 0, .3), centre, .3));
        assertTrue(CarrierTraffic.crosses(new Vec3d(-1, 0, 1), new Vec3d(1, 0, -1.7), centre, .3));
        assertFalse(CarrierTraffic.crosses(new Vec3d(-1, 0, .3), new Vec3d(.3, 0, -1), centre, .3));
        assertTrue(CarrierTraffic.crosses(new Vec3d(.1, 0, .1), new Vec3d(.1, 0, .1), centre, .3));
        assertFalse(CarrierTraffic.crosses(new Vec3d(.5, 0, .5), new Vec3d(.5, 0, .5), centre, .3));
    }

    @Test
    void standingTooCloseStepsStraightOutFirst() {
        Vec3d body = new Vec3d(3.807, 2, 3.366);
        List<Vec3d> ways = CarrierTraffic.around(new Vec3d(4.066, 2, 3.085), new Vec3d(3.5, 2, 3.36), body);
        assertEquals(2, ways.size());
        assertEquals(body.z - CarrierTraffic.CLEAR - .01, ways.get(0).z, 1e-9, "Out the nearer way first");
        assertEquals(body.x + CarrierTraffic.CLEAR + .01, ways.get(1).x, 1e-9);
        assertTrue(
                CarrierTraffic.around(new Vec3d(1, 2, 3.3), new Vec3d(3.6, 2, 3.4), body)
                        .isEmpty(),
                "A goal the body stands on has no way round");
    }

    @Test
    void aCoglingAlreadyAtACornerIsSentOnToTheNextOne() {
        Vec3d body = new Vec3d(1.8, 2, 3.36);
        double c = CarrierTraffic.CLEAR + .01;
        Vec3d corner = new Vec3d(body.x + c, 2, body.z + c);
        List<Vec3d> ways = CarrierTraffic.around(corner, new Vec3d(1.5, 2, 3.36), body);
        assertFalse(ways.isEmpty());
        assertTrue(ways.getFirst().distanceTo(corner) > .1, "Goes on from the corner it stands on: " + ways);
    }

    /**
     * A walk round one standing Cogling to a neighbouring home spot .30 away from it, from every side, steering only
     * by {@link CarrierTraffic#around}: it always arrives, and never overlaps the one standing.
     */
    @Test
    void walkingRoundAStandingCoglingAlwaysArrivesWithoutTouching() {
        Vec3d body = new Vec3d(0, 0, 0);
        Random random = new Random(7);
        for (int trial = 0; trial < 2000; trial++) {
            double angle = random.nextDouble() * Math.PI * 2, reach = .3 + random.nextDouble() * 1.4;
            Vec3d start = new Vec3d(Math.cos(angle) * reach, 0, Math.sin(angle) * reach);
            Vec3d goal =
                    switch (trial % 4) {
                        case 0 -> new Vec3d(-.30, 0, 0);
                        case 1 -> new Vec3d(.30, 0, 0);
                        case 2 -> new Vec3d(0, 0, -.30);
                        default -> new Vec3d(random.nextDouble() * 2 - 1, 0, random.nextDouble() * 2 - 1);
                    };
            if (overlapping(start, body) || overlapping(goal, body)) continue;
            walk(start, goal, body, Double.NEGATIVE_INFINITY);
        }
    }

    /**
     * Three Coglings' places sit side by side on a hut's doorstep with the hut wall just behind them, too close to
     * squeeze along. One coming home past a neighbour already in place goes round the front, and does not dither
     * between the wall and its neighbour.
     */
    @Test
    void homeAlongTheDoorstepGoesRoundTheFrontOfANeighbour() {
        // The hut's lower walls stand 1/16 in from the block edge; a Cogling's centre stays .13 clear of them.
        Vec3d neighbour = new Vec3d(3.807, 2, 3.366), home = new Vec3d(3.5, 2, 3.36);
        double wall = 2.9375 + .13;
        for (Vec3d start : new Vec3d[] {
            new Vec3d(4.066, 2, 3.085), new Vec3d(4.107, 2, 3.085), new Vec3d(4.38, 2, 3.3), new Vec3d(4.38, 2, 3.7)
        }) walk(start, home, neighbour, wall);
    }

    private static void walk(Vec3d start, Vec3d goal, Vec3d body, double wall) {
        Vec3d at = start, waypoint = null;
        int ticks = 0;
        while (at.distanceTo(goal) > .02 && ticks++ < 300) {
            if (waypoint != null && at.squaredDistanceTo(waypoint) < 1e-3) waypoint = null;
            Vec3d next = toward(at, waypoint != null ? waypoint : goal);
            if (next.z < wall) next = null;
            else if (blocked(at, next, body)) next = null;
            if (next == null) {
                for (Vec3d way : CarrierTraffic.around(at, goal, body)) {
                    Vec3d step = toward(at, way);
                    if (way.z >= wall && step.z >= wall && !blocked(at, step, body)) {
                        waypoint = way;
                        next = step;
                        break;
                    }
                }
                assertNotNull(next, "Stuck at " + at + " heading from " + start + " to " + goal);
            }
            at = next;
            assertFalse(overlapping(at, body), "Walked into it at " + at + " from " + start + " to " + goal);
        }
        assertTrue(ticks < 300, "Never arrived from " + start + " at " + goal + ", ended at " + at);
    }

    @Test
    void doorwayAnswersFollowHandsLoadsAndPersonality() {
        var mild = FisheryCrewPersonality.STORYTELLER;
        int[] full = CarrierPorter.responseWeights(FisheryCrewPersonality.SHOW_OFF, mild, true, true);
        for (int weight : full) assertTrue(weight > 0, "Every answer is possible with free hands and a load to take");
        int[] busy = CarrierPorter.responseWeights(mild, mild, false, false);
        assertEquals(0, busy[index(FisherySocialState.HIGH_FIVE)], "No high five without a free hand");
        assertEquals(0, busy[index(FisherySocialState.HANDSHAKE)], "No handshake without a free hand");
        assertEquals(0, busy[index(FisherySocialState.PASS_LOAD)], "Only a load going into this store is taken");
        int squabble = index(FisherySocialState.SQUABBLE), hug = index(FisherySocialState.HUG);
        assertTrue(CarrierPorter.responseWeights(FisheryCrewPersonality.GRUMBLER, mild, true, false)[squabble]
                > CarrierPorter.responseWeights(
                        FisheryCrewPersonality.SHOW_OFF, FisheryCrewPersonality.SHOW_OFF, true, false)[squabble]);
        assertTrue(CarrierPorter.responseWeights(mild, FisheryCrewPersonality.SHY, true, false)[hug]
                > CarrierPorter.responseWeights(mild, FisheryCrewPersonality.GRUMBLER, true, false)[hug]);
        int highFive = index(FisherySocialState.HIGH_FIVE);
        assertTrue(CarrierPorter.responseWeights(mild, FisheryCrewPersonality.SHOW_OFF, true, false)[highFive]
                > CarrierPorter.responseWeights(mild, mild, true, false)[highFive]);

        var random = net.minecraft.util.math.random.Random.create(11);
        int[] seen = new int[FisherySocialState.LAST + 1];
        for (int i = 0; i < 4000; i++) seen[CarrierPorter.pickResponse(random, mild, mild, false, false)]++;
        assertEquals(0, seen[FisherySocialState.HIGH_FIVE] + seen[FisherySocialState.HANDSHAKE]);
        assertEquals(0, seen[FisherySocialState.PASS_LOAD]);
        assertTrue(seen[FisherySocialState.STEP_ASIDE] > seen[FisherySocialState.HUG], "Mostly they just step aside");
        assertTrue(seen[FisherySocialState.HUG] > 0 && seen[FisherySocialState.SQUABBLE] > 0);
    }

    @Test
    void touchingGesturesStandCloserTheMoreTheyTouch() {
        assertTrue(CarrierPorter.contactDistance(FisherySocialState.HUG)
                < CarrierPorter.contactDistance(FisherySocialState.HANDSHAKE));
        assertTrue(CarrierPorter.contactDistance(FisherySocialState.HANDSHAKE)
                < CarrierPorter.contactDistance(FisherySocialState.HIGH_FIVE));
        assertTrue(CarrierPorter.contactDistance(FisherySocialState.HUG) >= 2 * CarrierTraffic.HALF);
    }

    @Test
    void aCarryingCoglingHasAHandFreeOnlyWhenItsLoadLeavesOne() {
        for (CarrierPose pose : CarrierPose.values())
            assertEquals(!(pose.leftBusy() && pose.rightBusy()), pose.handFree(), pose.name());
        assertTrue(CarrierPose.UNDER_ARM.handFree() && !CarrierPose.UNDER_ARM.rightBusy());
        assertTrue(CarrierPose.BACK_BASKET.handFree());
        assertFalse(CarrierPose.CHEST_CRATE.handFree(), "A crate hugged to the chest takes both arms");
        assertFalse(CarrierPose.YOKE.handFree());
    }

    private static int index(int response) {
        for (int i = 0; i < CarrierPorter.RESPONSES.length; i++) if (CarrierPorter.RESPONSES[i] == response) return i;
        throw new AssertionError("Not a doorway answer: " + response);
    }

    private static Vec3d toward(Vec3d at, Vec3d aim) {
        Vec3d delta = aim.subtract(at);
        double length = delta.length();
        return length <= .045 ? aim : at.add(delta.multiply(.045 / length));
    }

    private static boolean overlapping(Vec3d at, Vec3d body) {
        return Math.abs(at.x - body.x) < TOUCH && Math.abs(at.z - body.z) < TOUCH;
    }

    /** As a settling Cogling judges it: a step into the planner's square that does not lead back out of it. */
    private static boolean blocked(Vec3d from, Vec3d to, Vec3d body) {
        return depth(to, body) > 0 && depth(to, body) > depth(from, body) - 1e-9;
    }

    private static double depth(Vec3d at, Vec3d body) {
        double x = CarrierTraffic.CLEAR - Math.abs(at.x - body.x), z = CarrierTraffic.CLEAR - Math.abs(at.z - body.z);
        return x > 0 && z > 0 ? Math.min(x, z) : 0;
    }
}
