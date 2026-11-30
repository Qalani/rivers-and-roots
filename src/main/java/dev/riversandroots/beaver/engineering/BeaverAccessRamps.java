package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.util.Columns;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;

/** Small supported access additions; never cut a retaining face or spend an undelivered load. */
final class BeaverAccessRamps {
    static final int SPACING = 8, MAX_PLANNED = 12, MAX_REPAIRS = 8;
    private static final List<BlockPos> OFFSETS = offsets();

    private BeaverAccessRamps() {}

    static boolean wall(BlockState state) {
        return state.isOf(BeaverStructures.REINFORCED_MUD)
                || state.isOf(BeaverStructures.DAM) && state.get(BeaverDamBlock.SOLID);
    }

    private static boolean clear(ServerWorld world, BlockPos pos, BlockState state) {
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(world, pos).isEmpty()
                && !state.isIn(BlockTags.LOGS)
                && !state.isIn(BlockTags.LEAVES)
                && !state.hasBlockEntity();
    }

    static boolean foundation(ServerWorld world, BlockPos pos, BlockState state) {
        return state.getFluidState().isEmpty() && (state.isSolidBlock(world, pos) || wall(state));
    }

    /** Upper is the top cell of an existing/planned two-high wall; outward points toward the low bank. */
    static List<BeaverEngineering.WorkTarget> fit(
            ServerWorld world,
            BlockPos upper,
            Direction outward,
            Function<BlockPos, BlockState> states,
            Predicate<BlockPos> editable,
            Predicate<BlockPos> reserved) {
        if (!BeaverEngineering.loaded(world, upper) || !wall(states.apply(upper)) || !wall(states.apply(upper.down())))
            return List.of();
        BlockPos low = upper.offset(outward, 2).down(), high = upper.offset(outward), brace = high.down();
        BlockPos foot = upper.offset(outward, 3).down();
        for (BlockPos p : List.of(
                upper.up(),
                foot,
                foot.up(),
                low,
                low.up(),
                high,
                high.up(),
                brace,
                brace.down(),
                low.down(),
                foot.down())) {
            if (!world.isInBuildLimit(p) || !world.getWorldBorder().contains(p) || !BeaverEngineering.loaded(world, p))
                return List.of();
        }
        if (!clear(world, upper.up(), states.apply(upper.up()))
                || !clear(world, foot, states.apply(foot))
                || !clear(world, foot.up(), states.apply(foot.up()))
                || !clear(world, low.up(), states.apply(low.up()))
                || !clear(world, high.up(), states.apply(high.up()))) return List.of();
        if (!foundation(world, low.down(), states.apply(low.down()))
                || !foundation(world, foot.down(), states.apply(foot.down()))
                || !foundation(world, brace.down(), states.apply(brace.down()))) return List.of();
        List<BeaverEngineering.WorkTarget> result = new ArrayList<>();
        if (!foundation(world, brace, states.apply(brace))) {
            if (!available(world, brace, states.apply(brace), editable, reserved)) return List.of();
            result.add(new BeaverEngineering.WorkTarget(
                    brace,
                    BeaverEngineering.WorkKind.ACCESS,
                    BeaverStructures.REINFORCED_MUD
                            .getDefaultState()
                            .with(BeaverReinforcedMudBlock.FACING, outward.getOpposite())
                            .with(BeaverReinforcedMudBlock.CAPPED, true)));
        }
        for (BlockPos p : List.of(low, high)) {
            if (!available(world, p, states.apply(p), editable, reserved)) return List.of();
            result.add(new BeaverEngineering.WorkTarget(
                    p,
                    BeaverEngineering.WorkKind.ACCESS,
                    BeaverStructures.ACCESS_RAMP
                            .getDefaultState()
                            .with(BeaverAccessRampBlock.FACING, outward.getOpposite())));
        }
        result.sort(Comparator.comparingInt(
                        (BeaverEngineering.WorkTarget work) -> work.pos().getY())
                .thenComparingDouble(work -> work.pos().getSquaredDistance(foot)));
        return List.copyOf(result);
    }

    private static boolean available(
            ServerWorld world,
            BlockPos pos,
            BlockState state,
            Predicate<BlockPos> editable,
            Predicate<BlockPos> reserved) {
        return !reserved.test(pos)
                && editable.test(pos)
                && clear(world, pos, state)
                && BeaverEngineering.isLightVegetation(state);
    }

    static boolean close(BlockPos a, BlockPos b, int radius) {
        long dx = (long) a.getX() - b.getX(), dz = (long) a.getZ() - b.getZ();
        return dx * dx + dz * dz < radius * (long) radius;
    }

    static long column(BlockPos p) {
        return Columns.column(p);
    }

    private static List<BlockPos> offsets() {
        List<BlockPos> offsets = new ArrayList<>();
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++)
                for (int y = 0; y <= 3; y++) if (x * x + z * z <= 16) offsets.add(new BlockPos(x, y, z));
        offsets.sort(Comparator.comparingInt((BlockPos p) -> p.getX() * p.getX() + p.getZ() * p.getZ())
                .thenComparingInt(p -> Math.abs(p.getY() - 1))
                .thenComparingLong(BlockPos::asLong));
        return List.copyOf(offsets);
    }

    static final class RepairSearch {
        final UUID worker;
        final BlockPos origin, target;
        final Set<Long> forbiddenColumns = new HashSet<>(), forbiddenCells = new HashSet<>();
        final int expectedWorkSize, expectedFillSize;
        int cursor, workCursor, fillCursor;

        RepairSearch(BeaverEngineeringState.Colony colony, BeaverEntity beaver, BlockPos target) {
            this.worker = beaver.getUuid();
            this.origin = beaver.getBlockPos();
            this.target = target.toImmutable();
            expectedWorkSize = colony.work.size();
            expectedFillSize = colony.fill.size();
        }
    }
    /** Inspects at most budget nearby wall cells, only after a worker reports an actual stalled route. */
    static int repairStep(
            ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony colony, int budget) {
        if (budget <= 0
                || colony.phase != BeaverEngineeringState.Phase.BUILDING
                || colony.accessRepairs >= MAX_REPAIRS
                || !BeaverColonyPreparation.ready(colony)
                || BeaverDamMigration.needed(colony)) return 0;
        if (colony.workIndex < colony.work.size()
                && colony.work.get(colony.workIndex).kind() == BeaverEngineering.WorkKind.ACCESS) return 0;
        if (colony.accessRampSearch == null) {
            if (world.getTime() < colony.nextAccessRepair || world.getTime() % 20 != 0) return 0;
            colony.nextAccessRepair = world.getTime() + 200;
            data.markDirty();
            List<BeaverEntity> workers = world.getEntitiesByClass(
                    BeaverEntity.class,
                    new Box(colony.anchor).expand(52, 16, 52),
                    worker -> worker.isAlive()
                            && colony.id.equals(worker.colonyId())
                            && worker.stalledWorkTarget() != null);
            if (workers.isEmpty() || BeaverEngineering.availableTimber(world, colony.id) < 2) return 1;
            BeaverEntity worker = workers.getFirst();
            colony.accessRampSearch = new RepairSearch(colony, worker, worker.stalledWorkTarget());
        }
        RepairSearch search = colony.accessRampSearch;
        if (!(world.getEntity(search.worker) instanceof BeaverEntity worker)
                || worker.stalledWorkTarget() == null
                || !search.target.equals(worker.stalledWorkTarget())
                || search.expectedWorkSize != colony.work.size()
                || search.expectedFillSize != colony.fill.size()) {
            colony.accessRampSearch = null;
            return 1;
        }
        int used = 0;
        // Index a large saved plan incrementally, charging each entry to the same
        // allowance as wall inspection. Requesting access never scans a whole pool.
        while (search.fillCursor < colony.fill.size() && used < budget) {
            search.forbiddenColumns.add(column(BlockPos.fromLong(colony.fill.get(search.fillCursor++))));
            used++;
        }
        while (search.workCursor < colony.work.size() && used < budget) {
            search.forbiddenCells.add(colony.work.get(search.workCursor++).pos().asLong());
            used++;
        }
        if (search.fillCursor < colony.fill.size() || search.workCursor < colony.work.size()) return used;
        while (search.cursor < OFFSETS.size() && used < budget) {
            BlockPos upper = search.origin.add(OFFSETS.get(search.cursor++));
            used++;
            if (!BeaverEngineering.loaded(world, upper) || !wall(world.getBlockState(upper))) continue;
            List<Direction> sides = new ArrayList<>();
            Direction.Type.HORIZONTAL.forEach(sides::add);
            sides.sort(Comparator.comparingDouble(side -> upper.offset(side, 3).getSquaredDistance(search.origin)));
            for (Direction outward : sides) {
                List<BeaverEngineering.WorkTarget> jobs = fit(
                        world,
                        upper,
                        outward,
                        world::getBlockState,
                        p -> BeaverEngineering.permitted(world, p, colony.id)
                                && !BeaverEngineering.knownPlayerBuild(world, p),
                        p -> forbidden(colony, search, p));
                if (jobs.isEmpty()
                        || jobs.size() > BeaverEngineering.availableTimber(world, colony.id)
                        || colony.work.size() + jobs.size() > BeaverEngineeringState.MAX_WORK) continue;
                // Although each tread is clear, a new ramp can enclose another
                // dry column. Recheck the saved outline before any placement.
                colony.work.addAll(colony.workIndex, jobs);
                colony.clearanceWorkSize = -1;
                colony.clearanceComplete = false;
                colony.preparationFootprint = null;
                colony.preparationFootprintSize = -1;
                colony.accessRepairs++;
                colony.accessRampSearch = null;
                colony.nextAccessRepair = world.getTime() + 400;
                colony.notice = "Adding a small timber-reinforced ramp to reach the upper bank";
                data.markDirty();
                return used;
            }
        }
        if (search.cursor >= OFFSETS.size()) colony.accessRampSearch = null;
        return used;
    }

    private static boolean forbidden(BeaverEngineeringState.Colony colony, RepairSearch search, BlockPos pos) {
        if (!close(pos, colony.anchor, 48)
                || search.forbiddenCells.contains(pos.asLong())
                || search.forbiddenColumns.contains(column(pos))
                || colony.dam.contains(pos.asLong())
                || colony.boundary.contains(pos.asLong())) return true;
        // Saved owned water lies within the finite persisted vertical envelope.
        for (int y = colony.anchor.getY() - 20; y <= colony.surfaceY; y++)
            if (colony.addedWater.containsKey(BlockPos.asLong(pos.getX(), y, pos.getZ()))) return true;
        if (close(pos, colony.lodge, 3)
                || colony.stockpile != null && close(pos, colony.stockpile, 2)
                || colony.forage != null && close(pos, colony.forage, 2)) return true;
        return false;
    }
}
