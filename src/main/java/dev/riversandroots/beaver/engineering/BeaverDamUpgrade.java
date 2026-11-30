package dev.riversandroots.beaver.engineering;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/** Read-only, incremental upgrade of a saved 1.10 work queue and its recorded structures. */
final class BeaverDamUpgrade {
    static final int REVISION = 1;

    record Change(BlockPos pos, BlockState before, BlockState after) {}

    record Plan(
            List<BeaverEngineering.WorkTarget> work,
            List<Change> changes,
            Set<Long> dam,
            Map<Long, BlockState> passage,
            int workIndex,
            int fillIndex,
            int boundaryIndex) {
        Plan {
            work = List.copyOf(work);
            changes = List.copyOf(changes);
            dam = Set.copyOf(dam);
            passage = Map.copyOf(passage);
        }
    }

    private final ServerWorld world;
    private final BeaverEngineeringState.Colony colony;
    private final List<BeaverEngineering.WorkTarget> original;
    private final List<BeaverEngineering.WorkTarget> normalized;
    private final List<Long> originalDam;
    private final Set<Long> dam;
    private final Map<Long, Integer> lastJob = new HashMap<>();
    private final Map<Long, Change> changes = new LinkedHashMap<>();
    private final BeaverBankMaterials.Survey banks;
    private final ArrayDeque<Long> frontier = new ArrayDeque<>();
    private final Set<Long> connectedWater = new HashSet<>(), blockedExits = new HashSet<>();
    private final List<Outlet> outlets = new ArrayList<>();
    private final Set<Outlet> seenOutlets = new HashSet<>();
    private final List<Tunnel> tunnels = new ArrayList<>();
    private final int workIndex, fillIndex, boundaryIndex;
    private int stage, cursor, outletCursor, minAcross = Integer.MAX_VALUE, maxAcross = Integer.MIN_VALUE;
    private @Nullable BeaverDamLayout.Aperture aperture;
    private @Nullable BlockPos missing;
    private @Nullable Plan plan;
    private boolean done, failed;
    private String reason = "";

    BeaverDamUpgrade(ServerWorld world, BeaverEngineeringState.Colony colony) {
        this.world = world;
        this.colony = colony;
        original = List.copyOf(colony.work);
        normalized = new ArrayList<>(original);
        originalDam = List.copyOf(colony.dam);
        dam = new LinkedHashSet<>(colony.dam);
        workIndex = colony.workIndex;
        fillIndex = colony.fillIndex;
        boundaryIndex = colony.boundaryIndex;
        banks = BeaverBankMaterials.liveSurvey(world, colony.anchor.getY());
    }

    boolean done() {
        return done;
    }

    boolean failed() {
        return failed;
    }

    String reason() {
        return reason;
    }

    @Nullable
    BlockPos waitingForTerrain() {
        return missing;
    }

    @Nullable
    Plan plan() {
        return plan;
    }

    int step(int budget) {
        if (done || budget <= 0) return 0;
        int used = 0;
        missing = null;
        while (!done && used < budget) {
            if (stage == 0) {
                if (cursor >= original.size()) {
                    stage = 1;
                    cursor = 0;
                    continue;
                }
                var old = original.get(cursor);
                if (!ready(old.pos())) break;
                var replacement = BeaverBankMaterials.normalizeBankWork(world, old, colony.upstream, banks);
                normalized.set(cursor, replacement);
                lastJob.put(old.pos().asLong(), cursor);
                if (BeaverDamLayout.structural(replacement.state()))
                    dam.add(old.pos().asLong());
                // A completed bank is changed only when it still exactly matches
                // its recorded state, without any later player replacement.
                if (cursor < workIndex
                        && !replacement.state().equals(old.state())
                        && world.getBlockState(old.pos())
                                .equals(
                                        old.state().isOf(BeaverStructures.REINFORCED_MUD)
                                                ? BeaverReinforcedMudBlock.withCover(old.state(), world, old.pos())
                                                : old.state())
                        && !BeaverEngineering.wasPlayerPlaced(world, old.pos())) {
                    if (!permitted(old.pos())) {
                        fail("A protected completed bank keeps its saved layout");
                        break;
                    }
                    changes.put(
                            old.pos().asLong(),
                            new Change(old.pos(), world.getBlockState(old.pos()), replacement.state()));
                }
                cursor++;
                used++;
            } else if (stage == 1) {
                if (cursor >= originalDam.size()) {
                    if (originalDam.isEmpty()) {
                        finish();
                        continue;
                    }
                    aperture = BeaverDamLayout.select(
                            minAcross, maxAcross, Math.min(colony.anchor.getY(), colony.surfaceY), this::passage);
                    used++;
                    if (aperture == null) {
                        if (missing != null) break;
                        fail(
                                "The saved dam keeps its old passage because a clear, protected-free opening cannot be verified");
                        continue;
                    }
                    stage = 2;
                    cursor = 0;
                    continue;
                }
                BlockPos pos = BlockPos.fromLong(originalDam.get(cursor));
                if (!ready(pos)) break;
                if (mainDam(pos)) {
                    int across = across(pos);
                    minAcross = Math.min(minAcross, across);
                    maxAcross = Math.max(maxAcross, across);
                }
                cursor++;
                used++;
            } else if (stage == 2) {
                if (cursor >= originalDam.size()) {
                    used++;
                    if (!passageStillOpen()) {
                        if (missing != null) break;
                        fail("The proposed saved passage changed during inspection; the old layout is preserved");
                        continue;
                    }
                    tunnels.add(new Tunnel(colony.anchor, colony.upstream, aperture, -1, 1));
                    if (!beginChannelSurvey()) continue;
                    stage = 3;
                    continue;
                }
                BlockPos pos = BlockPos.fromLong(originalDam.get(cursor));
                if (!ready(pos)) break;
                Integer index = lastJob.get(pos.asLong());
                BlockState oldPlanned = index == null
                        ? world.getBlockState(pos)
                        : normalized.get(index).state();
                if (!BeaverDamLayout.structural(oldPlanned)) {
                    fail("The saved dam has an incompatible recorded work target");
                    break;
                }
                BlockState desired = desired(pos, oldPlanned);
                if (index != null)
                    normalized.set(
                            index, new BeaverEngineering.WorkTarget(pos, BeaverEngineering.WorkKind.DAM, desired));
                BlockState actual = world.getBlockState(pos);
                // Pending jobs are simply rewritten in place. Only already built,
                // recorded colony timbers are eligible for a live conversion.
                if (BeaverDamLayout.structural(actual) && !actual.equals(desired)) {
                    if (!permitted(pos) || BeaverEngineering.wasPlayerPlaced(world, pos)) {
                        fail("A player-owned or protected dam block keeps its saved layout");
                        break;
                    }
                    changes.put(pos.asLong(), new Change(pos, actual, desired));
                } else if (index == null || index < workIndex) {
                    if (!actual.equals(desired)) {
                        fail("The saved dam has been altered; its original pool safeguards remain active");
                        break;
                    }
                }
                cursor++;
                used++;
            } else if (stage == 3) {
                Long key = frontier.poll();
                if (key == null) {
                    stage = 4;
                    continue;
                }
                used++;
                BlockPos from = columnPosition(key);
                for (Direction direction : Direction.Type.HORIZONTAL) {
                    BlockPos next = from.offset(direction);
                    long nextKey = columnKey(next);
                    if (!within(next) || !BeaverEngineering.loaded(world, next) || !originalWet(next)) continue;
                    if (plannedOpen(next)) {
                        if (connectedWater.add(nextKey)) frontier.add(nextKey);
                    } else if (dam.contains(next.asLong()) && !mainDam(next)) {
                        Outlet outlet = new Outlet(key, direction);
                        if (seenOutlets.add(outlet)) outlets.add(outlet);
                    }
                }
            } else if (stage == 4) {
                if (outletCursor >= outlets.size()) {
                    used++;
                    if (blockedExits.stream().anyMatch(k -> !connectedWater.contains(k))) {
                        fail(
                                "An original upstream channel needs its old retaining passage; this saved layout is preserved");
                        continue;
                    }
                    if (!allTunnelsStillOpen()) {
                        if (missing != null) break;
                        fail("A saved river passage changed during inspection; the old layout is preserved");
                        continue;
                    }
                    finish();
                    continue;
                }
                Outlet outlet = outlets.get(outletCursor);
                used++;
                if (openOutlet(outlet)) {
                    frontier.add(outlet.inside());
                    stage = 3;
                } else if (missing != null) break;
                outletCursor++;
                // A row-fitting attempt is the entire slice, not one cheap
                // neighbour lookup repeated thousands of times in one tick.
                used = budget;
                break;
            }
        }
        return used;
    }

    private boolean passage(int across, int along, int y) {
        BlockPos pos = BeaverDamLayout.position(colony.anchor, colony.upstream, across, along, y);
        if (!candidateReady(pos) || BeaverEngineering.wasPlayerPlaced(world, pos)) return false;
        if (Math.abs(along) == 2) {
            BlockState actual = world.getBlockState(pos);
            return actual.getFluidState().isIn(FluidTags.WATER)
                    && actual.getCollisionShape(world, pos).isEmpty();
        }
        if (!dam.contains(pos.asLong()) || !permitted(pos)) return false;
        BlockState actual = world.getBlockState(pos);
        if (!BeaverDamLayout.structural(actual)
                && (!actual.getFluidState().isIn(FluidTags.WATER)
                        || !actual.getCollisionShape(world, pos).isEmpty())) return false;
        Integer index = lastJob.get(pos.asLong());
        BlockState state =
                index == null ? world.getBlockState(pos) : normalized.get(index).state();
        return BeaverDamLayout.structural(state)
                && state.contains(Properties.WATERLOGGED)
                && state.get(Properties.WATERLOGGED);
    }

    private boolean passageStillOpen() {
        if (aperture == null) return false;
        for (int s = aperture.left(); s < aperture.left() + aperture.width(); s++)
            for (int t = -2; t <= 2; t++)
                for (int y = aperture.bottom(); y < aperture.bottom() + aperture.height(); y++)
                    if (!passage(s, t, y)) return false;
        return true;
    }

    private boolean beginChannelSurvey() {
        BlockPos preferred = colony.anchor.offset(colony.upstream, 3);
        BlockPos best = null;
        double score = Double.MAX_VALUE;
        for (int dx = -8; dx <= 8; dx++)
            for (int dz = -8; dz <= 8; dz++) {
                BlockPos pos = new BlockPos(preferred.getX() + dx, waterY(), preferred.getZ() + dz);
                int along = (pos.getX() - colony.anchor.getX()) * colony.upstream.getOffsetX()
                        + (pos.getZ() - colony.anchor.getZ()) * colony.upstream.getOffsetZ();
                if (along < 2 || !BeaverEngineering.loaded(world, pos) || !originalWet(pos) || !plannedOpen(pos))
                    continue;
                double candidate = pos.getSquaredDistance(preferred);
                if (candidate < score) {
                    score = candidate;
                    best = pos;
                }
            }
        if (best == null) {
            fail(
                    "The saved pool's original river approach cannot be verified; its existing retaining passages are preserved");
            return false;
        }
        long key = columnKey(best);
        connectedWater.add(key);
        frontier.add(key);
        return true;
    }

    /** Traverse actual old water and recorded submerged timber, never invent a new outlet through dry terrain. */
    private boolean originalWet(BlockPos pos) {
        if (!within(pos) || !BeaverEngineering.loaded(world, pos)) return false;
        BlockState actual = world.getBlockState(pos);
        return actual.getFluidState().isIn(FluidTags.WATER)
                && (!BeaverDamLayout.structural(actual) || dam.contains(pos.asLong()))
                && !BeaverEngineering.wasPlayerPlaced(world, pos);
    }

    private BlockState futureState(BlockPos pos) {
        Change change = changes.get(pos.asLong());
        if (change != null) return change.after();
        Integer index = lastJob.get(pos.asLong());
        return index == null ? world.getBlockState(pos) : normalized.get(index).state();
    }

    private boolean plannedOpen(BlockPos pos) {
        BlockState state = futureState(pos);
        return state.isOf(BeaverStructures.DAM_OPENING)
                || state.getFluidState().isIn(FluidTags.WATER)
                        && state.getCollisionShape(world, pos).isEmpty();
    }

    private boolean openOutlet(Outlet outlet) {
        Direction facing = outlet.out(), cross = facing.rotateYClockwise();
        BlockPos start = columnPosition(outlet.inside()).offset(facing);
        int firstExit = -1;
        for (int t = 0; t <= 12; t++) {
            BlockPos pos = start.offset(facing, t);
            if (!candidateReady(pos) || !originalWet(pos)) return false;
            if (plannedOpen(pos)) {
                firstExit = t;
                break;
            }
            if (!dam.contains(pos.asLong()) || !BeaverDamLayout.structural(futureState(pos))) return false;
        }
        if (firstExit <= 0) return false;
        long outside = columnKey(start.offset(facing, firstExit));
        if (connectedWater.contains(outside)) return false;
        blockedExits.add(outside);
        if (tunnels.size() >= 16) {
            fail("This fragmented saved wetland keeps its original retaining passages");
            return false;
        }
        int minimum = 0, maximum = 0;
        for (int s = -1; s >= -15 && originalWet(start.offset(cross, s)); s--) minimum = s;
        for (int s = 1; s <= 15 && originalWet(start.offset(cross, s)); s++) maximum = s;
        if (maximum - minimum + 1 < 2) return false;
        int shift = (minimum + maximum) / 2;
        BlockPos center = start.offset(cross, shift);
        minimum -= shift;
        maximum -= shift;
        BeaverDamLayout.Aperture opening = null;
        int length = firstExit;
        for (; length <= Math.min(12, firstExit + 4); length++) {
            final int end = length;
            opening = BeaverDamLayout.selectTunnel(minimum, maximum, waterY(), -1, end, (s, t, y) -> {
                BlockPos pos = BeaverDamLayout.position(center, facing, s, t, y);
                if (!candidateReady(pos) || !originalWet(pos) || !permitted(pos)) return false;
                if (t == -1 || t == end) return plannedOpen(pos);
                return plannedOpen(pos) || dam.contains(pos.asLong()) && BeaverDamLayout.structural(futureState(pos));
            });
            if (opening != null) break;
        }
        if (opening == null) return false;
        for (int s = opening.left(); s < opening.left() + opening.width(); s++)
            for (int t = 0; t < length; t++)
                for (int y = opening.bottom(); y < opening.bottom() + opening.height(); y++) {
                    BlockPos pos = BeaverDamLayout.position(center, facing, s, t, y);
                    if (!dam.contains(pos.asLong()) || !BeaverDamLayout.structural(futureState(pos))) continue;
                    replaceRecorded(pos, BeaverDamLayout.openingState(facing, opening, s, y));
                }
        for (int s : new int[] {opening.left() - 1, opening.left() + opening.width()})
            for (int t = 0; t < length; t++)
                for (int y = opening.bottom(); y < opening.bottom() + opening.height(); y++) {
                    BlockPos pos = BeaverDamLayout.position(center, facing, s, t, y);
                    if (!dam.contains(pos.asLong())) continue;
                    BlockState state = futureState(pos);
                    if (state.isOf(BeaverStructures.DAM))
                        replaceRecorded(
                                pos, state.with(BeaverDamBlock.BORDER, true).with(BeaverDamBlock.FACING, facing));
                }
        tunnels.add(new Tunnel(center, facing, opening, 0, length - 1));
        return true;
    }

    private void replaceRecorded(BlockPos pos, BlockState state) {
        Integer index = lastJob.get(pos.asLong());
        if (index != null)
            normalized.set(index, new BeaverEngineering.WorkTarget(pos, BeaverEngineering.WorkKind.DAM, state));
        BlockState actual = world.getBlockState(pos);
        if (BeaverDamLayout.structural(actual) && !actual.equals(state))
            changes.put(pos.asLong(), new Change(pos, actual, state));
        else if (actual.equals(state)) changes.remove(pos.asLong());
    }

    private boolean allTunnelsStillOpen() {
        for (Tunnel tunnel : tunnels) {
            var opening = tunnel.opening();
            for (int s = opening.left(); s < opening.left() + opening.width(); s++)
                for (int t = tunnel.first() - 1; t <= tunnel.last() + 1; t++)
                    for (int y = opening.bottom(); y < opening.bottom() + opening.height(); y++) {
                        BlockPos pos = BeaverDamLayout.position(tunnel.anchor(), tunnel.facing(), s, t, y);
                        if (!ready(pos) || !originalWet(pos) || !permitted(pos) || !plannedOpen(pos)) return false;
                    }
        }
        return true;
    }

    private boolean within(BlockPos pos) {
        long dx = (long) pos.getX() - colony.anchor.getX(), dz = (long) pos.getZ() - colony.anchor.getZ();
        return dx * dx + dz * dz <= 52L * 52;
    }

    private int waterY() {
        return Math.min(colony.anchor.getY(), colony.surfaceY);
    }

    private static long columnKey(BlockPos pos) {
        return ((long) pos.getX() << 32) ^ (pos.getZ() & 0xffffffffL);
    }

    private BlockPos columnPosition(long value) {
        return new BlockPos((int) (value >> 32), waterY(), (int) value);
    }

    private record Outlet(long inside, Direction out) {}

    private record Tunnel(BlockPos anchor, Direction facing, BeaverDamLayout.Aperture opening, int first, int last) {}

    private BlockState desired(BlockPos pos, BlockState old) {
        boolean wet = old.contains(Properties.WATERLOGGED) && old.get(Properties.WATERLOGGED);
        if (mainDam(pos) && aperture.contains(across(pos), pos.getY()))
            return BeaverDamLayout.openingState(colony.upstream, aperture, across(pos), pos.getY());
        return BeaverDamLayout.solidState(
                wet, colony.upstream, mainDam(pos) && BeaverDamLayout.besideOpening(aperture, across(pos), pos.getY()));
    }

    private void finish() {
        List<Change> ordered = new ArrayList<>(changes.values());
        // Establish the complete tunnel before solidifying any formerly porous row.
        ordered.sort(Comparator.comparingInt((Change c) -> c.after().isOf(BeaverStructures.DAM_OPENING) ? 0 : 1)
                .thenComparingLong(c -> c.pos().asLong()));
        Map<Long, BlockState> passage = new LinkedHashMap<>();
        for (Tunnel tunnel : tunnels) {
            var opening = tunnel.opening();
            for (int s = opening.left(); s < opening.left() + opening.width(); s++)
                for (int t = tunnel.first() - 1; t <= tunnel.last() + 1; t++)
                    for (int y = opening.bottom(); y < opening.bottom() + opening.height(); y++) {
                        BlockPos pos = BeaverDamLayout.position(tunnel.anchor(), tunnel.facing(), s, t, y);
                        BlockState actual = world.getBlockState(pos);
                        passage.put(pos.asLong(), BeaverDamLayout.structural(actual) ? futureState(pos) : actual);
                    }
        }
        plan = new Plan(normalized, ordered, dam, passage, workIndex, fillIndex, boundaryIndex);
        done = true;
    }

    private void fail(String message) {
        reason = message;
        failed = true;
        done = true;
        plan = null;
    }

    private boolean permitted(BlockPos pos) {
        return BeaverEngineering.permitted(world, pos, colony.id);
    }

    private boolean ready(BlockPos pos) {
        if (!world.isInBuildLimit(pos) || !world.getWorldBorder().contains(pos)) {
            fail("A recorded saved structure lies outside the current world limits; its existing layout is preserved");
            return false;
        }
        if (BeaverEngineering.loaded(world, pos)) return true;
        missing = pos.toImmutable();
        return false;
    }
    /** Geometric alternatives outside the world can never become loaded later. */
    private boolean candidateReady(BlockPos pos) {
        return within(pos)
                && world.isInBuildLimit(pos)
                && world.getWorldBorder().contains(pos)
                && ready(pos);
    }

    private boolean mainDam(BlockPos pos) {
        int along = (pos.getX() - colony.anchor.getX()) * colony.upstream.getOffsetX()
                + (pos.getZ() - colony.anchor.getZ()) * colony.upstream.getOffsetZ();
        return Math.abs(along) <= 1 && Math.abs(across(pos)) <= 15;
    }

    private int across(BlockPos pos) {
        Direction cross = colony.upstream.rotateYClockwise();
        return (pos.getX() - colony.anchor.getX()) * cross.getOffsetX()
                + (pos.getZ() - colony.anchor.getZ()) * cross.getOffsetZ();
    }
}
