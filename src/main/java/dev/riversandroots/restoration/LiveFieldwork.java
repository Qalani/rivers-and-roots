package dev.riversandroots.restoration;

import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * Small, loaded-terrain field checks run independently of the full river survey.
 * Local task awards use the freshly checked, loaded footprint. Quality-uplift
 * bonuses, whole-reach goals and fishery eligibility still use a full survey.
 */
public final class LiveFieldwork {
    private static final int WORLD_BUDGET = 512, MAX_TABLES = 32, MAX_WATCHES = 32;
    private static final Map<ServerWorld, LinkedHashMap<Long, State>> WORLDS = new IdentityHashMap<>();
    private static final Map<ServerWorld, Integer> CURSORS = new IdentityHashMap<>();

    private LiveFieldwork() {}

    private static final class Watch {
        final SurveyChallenges.Goal goal;
        final LinkedHashMap<Long, BlockPos> pending = new LinkedHashMap<>();
        long seen, checked = -1, due;
        boolean loaded;
        RiverSection verified;

        Watch(SurveyChallenges.Goal goal, long now) {
            this.goal = goal;
            seen = now;
            due = now;
        }

        void offer(BlockPos pos) {
            BlockPos center = goal.kind() == SurveyChallenges.Kind.BALANCE
                    ? new BlockPos(
                            Math.floorDiv(pos.getX(), 8) * 8 + 4,
                            goal.anchor().getY(),
                            Math.floorDiv(pos.getZ(), 8) * 8 + 4)
                    : goal.anchor();
            if (pending.size() < 32 || pending.containsKey(center.asLong())) pending.put(center.asLong(), center);
        }

        int radius() {
            return goal.kind() == SurveyChallenges.Kind.BALANCE ? 8 : goal.radius();
        }
    }

    private record Observation(
            @Nullable RiverSection.WaterCell water, @Nullable RiverSection.BankCell bank, long time) {}

    private record Job(Watch watch, BlockPos center, int radius, ConnectedRiverScanner scanner) {}

    private static final class State {
        final RiverSurveyTableBlockEntity table;
        final Map<String, Watch> watches = new LinkedHashMap<>();
        final Map<Long, RiverSection.WaterCell> water = new LinkedHashMap<>();
        final Map<Long, RiverSection.BankCell> banks = new LinkedHashMap<>();
        final Map<Long, Observation> observations = new LinkedHashMap<>();
        final Map<String, RestorationPayload.TaskView> tasks = new HashMap<>();
        RiverSection base;
        SurveyChallenges.Plan plan;
        Job job;
        int quality;

        State(RiverSurveyTableBlockEntity table) {
            this.table = table;
            sync();
        }

        void sync() {
            if (base == table.section() && plan == table.plan()) return;
            job = null;
            if (plan != table.plan()) {
                observations.clear();
                watches.clear();
                tasks.clear();
                job = null;
            }
            base = table.section();
            plan = table.plan();
            water.clear();
            banks.clear();
            if (base == null || plan == null) return;
            for (var cell : base.water()) water.put(column(cell.pos()), cell);
            for (var bank : base.banks()) banks.put(column(bank.pos()), bank);
            // A large in-flight survey may finish after a newer local observation.
            // Do not let its older column samples roll the visible count backwards.
            observations.entrySet().removeIf(e -> {
                var observation = e.getValue();
                var cell = water.get(e.getKey());
                var bank = banks.get(e.getKey());
                long sampled = Math.max(
                        cell == null ? Long.MIN_VALUE : observed(cell.observedAt(), base),
                        bank == null ? Long.MIN_VALUE : observed(bank.observedAt(), base));
                if (sampled >= observation.time
                        || base.surveyedAt() - table.acceptedScanDuration() > observation.time) {
                    return true;
                }
                apply(e.getKey(), observation);
                return false;
            });
            for (var watch : watches.values()) {
                watch.due = 0;
                watch.checked = -1;
                watch.loaded = false;
                watch.verified = null;
            }
            recompute();
        }

        void apply(long key, Observation observation) {
            if (observation.water == null) water.remove(key);
            else water.put(key, observation.water);
            if (observation.bank == null) banks.remove(key);
            else banks.put(key, observation.bank);
        }

        void recompute() {
            if (base == null || plan == null) return;
            RiverSection display = new RiverSection(
                    base.seed(),
                    new ArrayList<>(water.values()),
                    new ArrayList<>(banks.values()),
                    base.limited(),
                    base.unloadedEdges(),
                    base.surveyedAt(),
                    base.capacityLimited(),
                    0,
                    0,
                    base.missingColumns(),
                    base.missingTargetPositions());
            var assessed = SurveyChallenges.assess(plan, display);
            Map<String, RestorationPayload.TaskView> next = new HashMap<>();
            for (var task : assessed.tasks())
                next.put(
                        task.goal().key(),
                        new RestorationPayload.TaskView(
                                task.goal().key(),
                                task.title(),
                                task.instruction(),
                                task.current(),
                                task.required(),
                                task.complete(),
                                task.color(),
                                task.targets()));
            if (!next.equals(tasks) || quality != assessed.quality()) {
                tasks.clear();
                tasks.putAll(next);
                quality = assessed.quality();
                table.fieldProgressChanged();
            }
        }
    }

    /** Refreshed only by an already-authorized tracking session. */
    static void watch(ServerWorld world, RiverSurveyTableBlockEntity table, String key, BlockPos player) {
        if (table.plan() == null || table.section() == null || RestorationManager.EXPLORATION_KEY.equals(key)) return;
        var goal = table.plan().goals().stream()
                .filter(g -> g.key().equals(key))
                .findFirst()
                .orElse(null);
        if (goal == null || goal.kind() != SurveyChallenges.Kind.BALANCE && goal.radius() > 16) return;
        var states = WORLDS.computeIfAbsent(world, ignored -> new LinkedHashMap<>());
        State state = states.get(table.getPos().asLong());
        if (state == null || state.table != table) {
            if (states.size() >= MAX_TABLES) return;
            state = new State(table);
            states.put(table.getPos().asLong(), state);
        }
        state.sync();
        Watch watch = state.watches.get(key);
        long now = world.getTime();
        if (watch == null) {
            if (state.watches.size() >= MAX_WATCHES) return;
            watch = new Watch(goal, now);
            state.watches.put(key, watch);
        }
        watch.seen = now;
        if (watch.pending.isEmpty()
                && (state.job == null || state.job.watch != watch)
                && (now >= watch.due || now < watch.checked)) watch.offer(player);
    }

    /** Called after every successful server block state change, including fluids and plant growth. */
    public static void blockChanged(ServerWorld world, BlockPos pos) {
        var states = WORLDS.get(world);
        if (states == null) return;
        for (var state : states.values())
            for (var watch : state.watches.values()) {
                if (world.getTime() - watch.seen > 40) continue;
                int radius = watch.goal.kind() == SurveyChallenges.Kind.BALANCE
                        ? state.table.selectedRange() + 3
                        : watch.goal.radius() + 3;
                if (near(pos, watch.goal.anchor(), radius)
                        && (watch.goal.kind() == SurveyChallenges.Kind.BALANCE
                                || Math.abs(pos.getY() - watch.goal.anchor().getY()) <= 12)) {
                    watch.offer(pos);
                    watch.due = Math.min(watch.due, world.getTime() + 1);
                }
            }
    }

    static void tick(ServerWorld world) {
        var states = WORLDS.get(world);
        if (states == null) return;
        long now = world.getTime();
        for (Iterator<State> it = states.values().iterator(); it.hasNext(); ) {
            State state = it.next();
            if (state.table.isRemoved()
                    || !world.isChunkLoaded(state.table.getPos())
                    || world.getBlockEntity(state.table.getPos()) != state.table) {
                it.remove();
                continue;
            }
            state.sync();
            state.watches.values().removeIf(w -> now - w.seen > 40 || now < w.seen);
            if (state.watches.isEmpty()) {
                state.table.fieldProgressChanged();
                it.remove();
            }
        }
        if (states.isEmpty()) {
            unload(world);
            return;
        }
        List<State> jobs = new ArrayList<>(states.values());
        int cursor = Math.floorMod(CURSORS.getOrDefault(world, 0), jobs.size()), budget = WORLD_BUDGET, idle = 0;
        while (budget > 0 && idle < jobs.size()) {
            State state = jobs.get(cursor);
            cursor = (cursor + 1) % jobs.size();
            if (state.job != null && !state.watches.containsValue(state.job.watch)) state.job = null;
            if (state.job == null) start(world, state);
            if (state.job == null) {
                idle++;
                continue;
            }
            idle = 0;
            Job job = state.job;
            budget -= Math.max(1, job.scanner.step(Math.min(32, budget)));
            if (job.scanner.isDone()) {
                finish(world, state, job);
                state.job = null;
            }
        }
        CURSORS.put(world, cursor);
    }

    private static void start(ServerWorld world, State state) {
        for (var watch : state.watches.values().stream()
                .sorted(java.util.Comparator.comparingLong(w -> w.checked))
                .toList()) {
            if (watch.pending.isEmpty()) continue;
            Iterator<BlockPos> pending = watch.pending.values().iterator();
            BlockPos center = pending.next();
            pending.remove();
            int radius = watch.radius();
            List<BlockPos> entrances = new ArrayList<>();
            for (int x = center.getX() - radius - 3; x <= center.getX() + radius + 3; x++)
                for (int z = center.getZ() - radius - 3; z <= center.getZ() + radius + 3; z++) {
                    var water = state.water.get(column(x, z));
                    if (water != null) entrances.add(water.pos());
                }
            // Excavating every old water cell must not permanently lose its entrances.
            // Saved physical river positions remain candidates on the next local check.
            if (entrances.isEmpty())
                for (var cell : state.base.water()) if (near(cell.pos(), center, radius + 3)) entrances.add(cell.pos());
            state.job = new Job(
                    watch, center, radius, ConnectedRiverScanner.forFieldwork(world, center, radius, entrances));
            return;
        }
    }

    private static void finish(ServerWorld world, State state, Job job) {
        var result = job.scanner.result();
        Map<Long, RiverSection.WaterCell> freshWater = new HashMap<>();
        Map<Long, RiverSection.BankCell> freshBanks = new HashMap<>();
        result.water().forEach(c -> freshWater.put(column(c.pos()), c));
        result.banks().forEach(b -> freshBanks.put(column(b.pos()), b));
        boolean loaded = true, changed = false;
        long now = world.getTime();
        for (int x = job.center.getX() - job.radius; x <= job.center.getX() + job.radius; x++)
            for (int z = job.center.getZ() - job.radius; z <= job.center.getZ() + job.radius; z++) {
                if (world.getChunkManager().getWorldChunk(x >> 4, z >> 4) == null) {
                    loaded = false;
                    continue;
                }
                long key = column(x, z);
                var water = freshWater.get(key);
                var bank = freshBanks.get(key);
                if (water == null && bank == null && !state.water.containsKey(key) && !state.banks.containsKey(key))
                    continue;
                changed |= !sameHabitat(state.water.get(key), water) || !sameHabitat(state.banks.get(key), bank);
                // The outer context ring is intentionally not applied: its own context
                // may lie outside this small survey. Inner columns have all three neighbours.
                Observation observation = new Observation(water, bank, now);
                state.apply(key, observation);
                state.observations.put(key, observation);
            }
        while (state.observations.size() > 8192)
            state.observations.remove(state.observations.keySet().iterator().next());
        if (job.watch.checked < 0 || job.watch.loaded != loaded) state.table.fieldProgressChanged();
        job.watch.checked = now;
        job.watch.loaded = loaded;
        job.watch.due = now + 20;
        job.watch.verified = result;
        // A timestamp heartbeat does not require indexing the entire cached
        // basin again. Only changed physical conditions rebuild the display.
        if (changed) state.recompute();
    }

    @Nullable
    public static RestorationPayload.TaskView task(RiverSurveyTableBlockEntity table, String key) {
        State state = state(table);
        return state == null ? null : state.tasks.get(key);
    }

    public static boolean checked(RiverSurveyTableBlockEntity table, String key) {
        State state = state(table);
        Watch watch = state == null ? null : state.watches.get(key);
        return watch != null && watch.checked >= 0 && watch.loaded;
    }
    /** No stale completion can pay while a newer block change is queued or being checked. */
    @Nullable
    public static RiverSection verified(RiverSurveyTableBlockEntity table, String key) {
        State state = state(table);
        if (state != null) state.sync();
        Watch watch = state == null ? null : state.watches.get(key);
        if (watch == null
                || watch.goal.kind() == SurveyChallenges.Kind.BALANCE
                || !watch.loaded
                || watch.verified == null
                || !watch.pending.isEmpty()
                || state.job != null && state.job.watch == watch) return null;
        long age = table.getWorld().getTime() - watch.checked;
        return age >= 0 && age <= 40 && !watch.verified.capacityLimited() && watch.verified.missingColumns() == 0
                ? watch.verified
                : null;
    }

    public static boolean watching(RiverSurveyTableBlockEntity table, String key) {
        State state = state(table);
        return state != null && state.watches.containsKey(key);
    }

    public static int quality(RiverSurveyTableBlockEntity table, int fallback) {
        State state = state(table);
        return state == null ? fallback : state.quality;
    }

    @Nullable
    private static State state(RiverSurveyTableBlockEntity table) {
        if (!(table.getWorld() instanceof ServerWorld world)) return null;
        var states = WORLDS.get(world);
        State state = states == null ? null : states.get(table.getPos().asLong());
        return state != null && state.table == table && state.plan == table.plan() ? state : null;
    }

    static void unload(ServerWorld world) {
        WORLDS.remove(world);
        CURSORS.remove(world);
    }

    static void clear() {
        WORLDS.clear();
        CURSORS.clear();
    }

    private static long observed(long time, RiverSection section) {
        return time < 0 ? section.surveyedAt() : time;
    }

    private static boolean sameHabitat(@Nullable RiverSection.WaterCell a, @Nullable RiverSection.WaterCell b) {
        if (a == null || b == null) return a == b;
        return a.pos().equals(b.pos())
                && a.depth() == b.depth()
                && a.open() == b.open()
                && a.plantMask() == b.plantMask()
                && a.woodyCover() == b.woodyCover()
                && a.barrierEdges() == b.barrierEdges()
                && a.riffleBed() == b.riffleBed()
                && a.form() == b.form()
                && a.intrinsicPlantMask() == b.intrinsicPlantMask();
    }

    private static boolean sameHabitat(@Nullable RiverSection.BankCell a, @Nullable RiverSection.BankCell b) {
        if (a == null || b == null) return a == b;
        return a.pos().equals(b.pos())
                && a.plantMask() == b.plantMask()
                && a.woodyCover() == b.woodyCover()
                && a.barrier() == b.barrier()
                && a.plantable() == b.plantable();
    }

    private static boolean near(BlockPos a, BlockPos b, int radius) {
        return Math.abs(a.getX() - b.getX()) <= radius && Math.abs(a.getZ() - b.getZ()) <= radius;
    }

    private static long column(BlockPos pos) {
        return column(pos.getX(), pos.getZ());
    }

    private static long column(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }
}
