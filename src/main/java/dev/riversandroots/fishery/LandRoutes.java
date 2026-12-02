package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * Where a Cargo Wagon can roll. A route cell is the open space the wagon occupies: something firm to roll on
 * (a full block, a slab, a path or farmland), no fluid, and headroom above. Neighbouring cells may differ by at
 * most one block in height. Unloaded terrain is never read, so it is never drivable.
 */
public final class LandRoutes {
    /** Height of the wagon's entity origin above the ground; its crew deck then matches a skiff afloat. */
    public static final double RIDE = .41;
    /** Top of the Wagon Depot and Hitching Post decks above their own block. */
    public static final double DEPOT_DECK = 10 / 16.0;
    /** Largest change in ground height between two neighbouring route cells. */
    public static final double MAX_STEP = 1.0001;

    private static final Direction[] CARDINALS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private LandRoutes() {}

    /** A cell a wagon can stand in, with the height of the ground under its wheels. */
    public record Cell(BlockPos pos, double floor) {}

    /** The ground height a wagon would rest on in this cell, or NaN when it cannot stand there. */
    public static double floor(World world, BlockPos cell) {
        return evaluate(world, cell, null);
    }

    public static boolean drivable(World world, BlockPos cell) {
        return !Double.isNaN(floor(world, cell));
    }

    /** Why a wagon cannot stand in this cell, in words for players, or null when it can. */
    @Nullable
    public static String problem(World world, BlockPos cell) {
        String[] reason = new String[1];
        return Double.isNaN(evaluate(world, cell, reason)) ? reason[0] : null;
    }

    private static double evaluate(World world, BlockPos cell, @Nullable String[] reason) {
        if (!FisheryUpgrades.loaded(world, cell) || !FisheryUpgrades.loaded(world, cell.down()))
            return fail(reason, "that ground is not loaded");
        BlockState state = world.getBlockState(cell);
        if (!state.getFluidState().isEmpty()) return fail(reason, "wagons cannot ford water or lava");
        if (hazard(state)) return fail(reason, name(state) + " is unsafe for a wagon");
        var shape = state.getCollisionShape(world, cell);
        double floor;
        if (!shape.isEmpty()) {
            double height = shape.getMax(Direction.Axis.Y);
            if (height > .5) return fail(reason, name(state) + " is in the way");
            // A slab, carpet or snow layer is ridden over; the wagon rests on top of it.
            floor = cell.getY() + Math.max(0, height);
        } else {
            BlockPos below = cell.down();
            BlockState ground = world.getBlockState(below);
            if (!ground.getFluidState().isEmpty()
                    && ground.getCollisionShape(world, below).isEmpty())
                return fail(reason, "there is no firm ground, only " + name(ground));
            if (ground.isIn(BlockTags.LEAVES)) return fail(reason, "wagons cannot roll over treetops");
            if (hazard(ground)) return fail(reason, name(ground) + " is unsafe for a wagon");
            var groundShape = ground.getCollisionShape(world, below);
            double height = groundShape.isEmpty() ? 0 : groundShape.getMax(Direction.Axis.Y);
            // A bottom slab is ridden from its own cell, so each patch of ground has exactly one route cell.
            if (height <= .5) return fail(reason, "there is no firm ground to roll on");
            if (height > 1.0001) return fail(reason, name(ground) + " is too tall to roll over");
            floor = below.getY() + height;
        }
        BlockPos head = cell.up();
        if (!FisheryUpgrades.loaded(world, head)) return fail(reason, "that ground is not loaded");
        BlockState above = world.getBlockState(head);
        if (!above.getFluidState().isEmpty()
                || !above.getCollisionShape(world, head).isEmpty())
            return fail(reason, name(above) + " leaves too little headroom");
        if (above.isIn(BlockTags.FIRE) || above.isOf(Blocks.COBWEB))
            return fail(reason, name(above) + " is unsafe for a wagon");
        return floor;
    }

    private static boolean hazard(BlockState state) {
        return state.isIn(BlockTags.FIRE)
                || state.isIn(BlockTags.CAMPFIRES)
                || state.isOf(Blocks.MAGMA_BLOCK)
                || state.isOf(Blocks.CACTUS)
                || state.isOf(Blocks.POWDER_SNOW)
                || state.isOf(Blocks.SWEET_BERRY_BUSH)
                || state.isOf(Blocks.WITHER_ROSE)
                || state.isOf(Blocks.COBWEB)
                || state.isOf(Blocks.LAVA);
    }

    private static String name(BlockState state) {
        return state.getBlock().getName().getString();
    }

    private static double fail(@Nullable String[] reason, String message) {
        if (reason != null) reason[0] = message;
        return Double.NaN;
    }

    /** Whether a wagon can roll from one cell's ground to the other's. */
    public static boolean step(double from, double to) {
        return !Double.isNaN(from) && !Double.isNaN(to) && Math.abs(to - from) <= MAX_STEP;
    }

    /**
     * The drivable cell beside {@code from} in one direction: level, one block up or one block down, in that order.
     * Within a column only one of these can hold a wagon, since each needs the block beneath it to be firm.
     */
    @Nullable
    public static Cell neighbour(World world, BlockPos from, double fromFloor, Direction direction) {
        BlockPos level = from.offset(direction);
        for (BlockPos candidate : new BlockPos[] {level, level.up(), level.down()}) {
            double floor = floor(world, candidate);
            if (step(fromFloor, floor)) return new Cell(candidate.toImmutable(), floor);
        }
        return null;
    }

    /** Whether two consecutive route cells can still be driven between, read from loaded terrain only. */
    public static boolean connected(World world, BlockPos a, BlockPos b) {
        return a.getManhattanDistance(new BlockPos(b.getX(), a.getY(), b.getZ())) == 1
                && Math.abs(a.getY() - b.getY()) <= 1
                && step(floor(world, a), floor(world, b));
    }

    /**
     * The ground under a point, searched near an expected height. Used by a moving wagon to follow slopes, slabs
     * and paths between the cell centres of its planned route. Returns NaN when nothing nearby is drivable.
     */
    public static double groundNear(World world, double x, double z, double expectedFloor) {
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(expectedFloor)) return Double.NaN;
        int column = MathHelper.floor(expectedFloor + .1);
        double best = Double.NaN;
        for (int dy : new int[] {0, 1, -1, 2, -2}) {
            BlockPos cell = BlockPos.ofFloored(x, column + dy, z);
            double floor = floor(world, cell);
            if (Double.isNaN(floor)) continue;
            if (Double.isNaN(best) || Math.abs(floor - expectedFloor) < Math.abs(best - expectedFloor)) best = floor;
        }
        return best;
    }

    /** A short extension of a known route through at most a dozen loaded drivable cells near its end. */
    static List<BlockPos> extend(World world, List<BlockPos> route, BlockPos end, int maxSteps) {
        if (route.size() < 2) return List.of();
        int passed = route.indexOf(end);
        if (passed > 0) return List.copyOf(route.subList(0, passed + 1));
        BlockPos from = route.getLast();
        if (horizontal(from, end) > 12 || Math.abs(from.getY() - end.getY()) > 12) return List.of();
        var search = new LandRouteSearch(from, end, 24, 512);
        while (!search.done()) if (search.step(world, 512) == 0) break;
        if (search.result().size() < 2) return List.of();
        List<BlockPos> next = new ArrayList<>(route);
        next.addAll(search.result().subList(1, search.result().size()));
        return next.size() - 1 <= maxSteps ? List.copyOf(next) : List.of();
    }

    static int horizontal(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ());
    }

    static Direction[] cardinals() {
        return CARDINALS;
    }
}
