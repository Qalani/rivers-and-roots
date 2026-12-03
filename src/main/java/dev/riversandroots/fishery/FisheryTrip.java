package dev.riversandroots.fishery;

import java.util.List;
import java.util.Random;
import net.minecraft.util.math.BlockPos;

/** One independently seeded, server-approved skiff excursion; clients only interpolate it. */
public record FisheryTrip(
        List<BlockPos> route,
        long seed,
        int departure,
        int outwardTicks,
        int pauseAfterTicks,
        int pauseTicks,
        int fishingTicks,
        int returnTicks,
        List<Integer> road) {
    /** Distance from the landing remains basin-scaled; harmless local loops add travelled steps. */
    public static final int MAX_EXCURSION = 200;

    public static final int MAX_STEPS = 320;
    public static final int MAX_DURATION = 36_000;
    public static final int MOORING_TICKS = 100;

    public FisheryTrip {
        route = List.copyOf(route);
        departure = Math.clamp(departure, 0, 200);
        outwardTicks = Math.clamp(outwardTicks, 120, 16_000);
        pauseAfterTicks = Math.clamp(pauseAfterTicks, 25, outwardTicks - 25);
        pauseTicks = Math.clamp(pauseTicks, 0, 240);
        fishingTicks = Math.clamp(fishingTicks, 160, 800);
        returnTicks = Math.clamp(returnTicks, 120, 16_000);
        road = road != null && WagonRoad.valid(road, route.size()) ? List.copyOf(road) : List.of();
    }

    /** A trip that follows its route cell by cell: every fishing voyage, every skiff delivery. */
    public FisheryTrip(
            List<BlockPos> route,
            long seed,
            int departure,
            int outwardTicks,
            int pauseAfterTicks,
            int pauseTicks,
            int fishingTicks,
            int returnTicks) {
        this(route, seed, departure, outwardTicks, pauseAfterTicks, pauseTicks, fishingTicks, returnTicks, List.of());
    }

    public int outwardEnd() {
        return departure + outwardTicks + pauseTicks;
    }

    public int returnStart() {
        return outwardEnd() + fishingTicks;
    }

    public int returnArrival() {
        return returnStart() + returnTicks;
    }
    /** Includes the gentle turn within the mooring before the next fleet can depart. */
    public int returnEnd() {
        return returnArrival() + MOORING_TICKS;
    }

    public boolean docked(float ticks) {
        return route.size() < 2 || ticks < departure || ticks >= returnArrival();
    }

    /** Planned delivery cruise in route-cost units per tick (about 2.8 blocks a second before speed modules). */
    public static final double DELIVERY_CRUISE = .14;

    /**
     * A working cargo run: a short cast-off, no sightseeing pause, and a steady cruise that the hull's speed cap
     * ({@link FisherySkiffEntity#DELIVERY_CRUISE_STEP}) can always follow, so the voyage clock never waits on it.
     */
    public static FisheryTrip delivery(List<BlockPos> route, long seed) {
        return delivery(route, seed, List.of());
    }

    /**
     * A cargo run along a {@link WagonRoad}: the same clock, timed by the length and bends of the road the wagon
     * actually drives rather than the block-by-block route. An empty road times and drives the route itself.
     */
    public static FisheryTrip delivery(List<BlockPos> route, long seed, List<Integer> road) {
        Random random = new Random(seed);
        boolean paved = WagonRoad.valid(road, route.size());
        double cost =
                Math.max(1, paved ? FisheryAnimation.roadCost(route, road) : FisheryAnimation.travelCost(route, seed));
        int legTicks = (int) Math.ceil(cost / DELIVERY_CRUISE);
        return new FisheryTrip(
                route, seed, random.nextInt(21), legTicks, legTicks / 2, 0, 160, legTicks, paved ? road : List.of());
    }

    public static FisheryTrip random(List<BlockPos> route, long seed) {
        Random random = new Random(seed);
        // Curve cost includes real arc length and extra turning time. Straight-water cruise is
        // 1.0–1.3 blocks/second; acceleration, rounded bends and deliberate pauses stay slower.
        double cost = Math.max(1, FisheryAnimation.travelCost(route, seed));
        int outward = Math.max(120, (int) Math.ceil(cost / (.046 + random.nextDouble() * .0138)));
        int inward = Math.max(120, (int) Math.ceil(cost / (.046 + random.nextDouble() * .0138)));
        int departure = random.nextInt(161);
        int pause = random.nextInt(4) != 0 ? 60 + random.nextInt(101) : 0;
        int pauseAt = (int) (outward * (.25 + random.nextDouble() * .45));
        return new FisheryTrip(route, seed, departure, outward, pauseAt, pause, 260 + random.nextInt(341), inward);
    }
}
