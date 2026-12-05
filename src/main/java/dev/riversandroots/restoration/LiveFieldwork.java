package dev.riversandroots.restoration;

import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.restoration.core.FieldOverlay;
import dev.riversandroots.restoration.core.HabitatPlan;
import dev.riversandroots.restoration.core.HabitatScanner;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.core.PlannedGoal;
import java.util.ArrayList;
import java.util.Comparator;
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
 * Small, loaded-terrain field checks run independently of the full survey, for every ecosystem.
 * Local task awards use the freshly checked, loaded footprint. Quality-uplift
 * bonuses, whole-habitat goals and fishery eligibility still use a full survey.
 */
public final class LiveFieldwork {
    private static final int WORLD_BUDGET = 512, MAX_TABLES = 32, MAX_WATCHES = 32;
    private static final Map<ServerWorld, LinkedHashMap<Key, State>> WORLDS = new IdentityHashMap<>();
    private static final Map<ServerWorld, Integer> CURSORS = new IdentityHashMap<>();

    private LiveFieldwork() {}

    /** One state per table and ecosystem. */
    private record Key(long table, String ecosystem) {
        static Key of(SurveyProject project) {
            return new Key(project.pos().asLong(), project.ecosystem().id());
        }
    }

    private static final class Watch {
        final PlannedGoal goal;
        final LinkedHashMap<Long, BlockPos> pending = new LinkedHashMap<>();
        long seen, checked = -1, due;
        boolean loaded;
        HabitatSection verified;

        Watch(PlannedGoal goal, long now) {
            this.goal = goal;
            seen = now;
            due = now;
        }

        boolean wholeHabitat() {
            return goal.taskKind().wholeHabitat();
        }

        void offer(BlockPos pos) {
            BlockPos center = wholeHabitat()
                    ? new BlockPos(
                            Math.floorDiv(pos.getX(), 8) * 8 + 4,
                            goal.anchor().getY(),
                            Math.floorDiv(pos.getZ(), 8) * 8 + 4)
                    : goal.anchor();
            if (pending.size() < 32 || pending.containsKey(center.asLong())) pending.put(center.asLong(), center);
        }

        int radius() {
            return wholeHabitat() ? 8 : goal.radius();
        }
    }

    private record Job(Watch watch, BlockPos center, int radius, HabitatScanner scanner) {}

    private static final class State {
        final SurveyProject project;
        final FieldOverlay overlay;
        final Map<String, Watch> watches = new LinkedHashMap<>();
        final Map<String, RestorationPayload.TaskView> tasks = new HashMap<>();
        HabitatSection base;
        HabitatPlan plan;
        Job job;
        int quality;

        State(SurveyProject project) {
            this.project = project;
            this.overlay = project.ecosystem().newFieldOverlay();
            sync();
        }

        RiverSurveyTableBlockEntity table() {
            return project.table();
        }

        void sync() {
            if (base == project.section() && plan == project.plan()) return;
            job = null;
            if (plan != project.plan()) {
                overlay.clearObservations();
                watches.clear();
                tasks.clear();
                job = null;
            }
            base = project.section();
            plan = project.plan();
            overlay.reset(plan == null ? null : base, project.acceptedScanDuration());
            if (base == null || plan == null) return;
            for (var watch : watches.values()) {
                watch.due = 0;
                watch.checked = -1;
                watch.loaded = false;
                watch.verified = null;
            }
            recompute();
        }

        void recompute() {
            if (base == null || plan == null) return;
            var assessed = project.ecosystem().planner().assess(plan, overlay.display());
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
                project.fieldProgressChanged();
            }
        }
    }

    /** Refreshed only by an already-authorized tracking session. */
    static void watch(ServerWorld world, RiverSurveyTableBlockEntity table, String key, BlockPos player) {
        watch(world, table.river(), key, player);
    }

    static void watch(ServerWorld world, SurveyProject project, String key, BlockPos player) {
        if (project.plan() == null || project.section() == null || RestorationManager.EXPLORATION_KEY.equals(key))
            return;
        PlannedGoal goal = project.plan().goals().stream()
                .filter(g -> g.key().equals(key))
                .findFirst()
                .orElse(null);
        if (goal == null || !goal.taskKind().wholeHabitat() && goal.radius() > 16) return;
        var states = WORLDS.computeIfAbsent(world, ignored -> new LinkedHashMap<>());
        State state = states.get(Key.of(project));
        if (state == null || state.project != project) {
            if (states.size() >= MAX_TABLES) return;
            state = new State(project);
            states.put(Key.of(project), state);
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
                int radius = watch.wholeHabitat() ? state.project.range() + 3 : watch.goal.radius() + 3;
                if (near(pos, watch.goal.anchor(), radius)
                        && (watch.wholeHabitat()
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
            var table = state.table();
            if (table.isRemoved()
                    || !world.isChunkLoaded(table.getPos())
                    || world.getBlockEntity(table.getPos()) != table) {
                it.remove();
                continue;
            }
            state.sync();
            state.watches.values().removeIf(w -> now - w.seen > 40 || now < w.seen);
            if (state.watches.isEmpty()) {
                state.project.fieldProgressChanged();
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
                .sorted(Comparator.comparingLong(w -> w.checked))
                .toList()) {
            if (watch.pending.isEmpty()) continue;
            Iterator<BlockPos> pending = watch.pending.values().iterator();
            BlockPos center = pending.next();
            pending.remove();
            int radius = watch.radius();
            state.job = new Job(watch, center, radius, state.overlay.scanner(world, center, radius));
            return;
        }
    }

    private static void finish(ServerWorld world, State state, Job job) {
        var result = job.scanner.result();
        long now = world.getTime();
        var merge = state.overlay.merge(world, result, job.center, job.radius, now);
        if (job.watch.checked < 0 || job.watch.loaded != merge.loaded()) state.project.fieldProgressChanged();
        job.watch.checked = now;
        job.watch.loaded = merge.loaded();
        job.watch.due = now + 20;
        job.watch.verified = result;
        // A timestamp heartbeat does not require indexing the entire cached
        // habitat again. Only changed physical conditions rebuild the display.
        if (merge.changed()) state.recompute();
    }

    @Nullable
    public static RestorationPayload.TaskView task(RiverSurveyTableBlockEntity table, String key) {
        return task(table.river(), key);
    }

    @Nullable
    public static RestorationPayload.TaskView task(SurveyProject project, String key) {
        State state = state(project);
        return state == null ? null : state.tasks.get(key);
    }

    public static boolean checked(RiverSurveyTableBlockEntity table, String key) {
        return checked(table.river(), key);
    }

    public static boolean checked(SurveyProject project, String key) {
        State state = state(project);
        Watch watch = state == null ? null : state.watches.get(key);
        return watch != null && watch.checked >= 0 && watch.loaded;
    }

    @Nullable
    public static HabitatSection verified(RiverSurveyTableBlockEntity table, String key) {
        return verified(table.river(), key);
    }

    /** No stale completion can pay while a newer block change is queued or being checked. */
    @Nullable
    public static HabitatSection verified(SurveyProject project, String key) {
        State state = state(project);
        if (state != null) state.sync();
        Watch watch = state == null ? null : state.watches.get(key);
        if (watch == null
                || watch.wholeHabitat()
                || !watch.loaded
                || watch.verified == null
                || !watch.pending.isEmpty()
                || state.job != null && state.job.watch == watch) return null;
        long age = project.world().getTime() - watch.checked;
        return age >= 0 && age <= 40 && !watch.verified.capacityLimited() && watch.verified.missingColumns() == 0
                ? watch.verified
                : null;
    }

    public static boolean watching(RiverSurveyTableBlockEntity table, String key) {
        return watching(table.river(), key);
    }

    public static boolean watching(SurveyProject project, String key) {
        State state = state(project);
        return state != null && state.watches.containsKey(key);
    }

    public static int quality(RiverSurveyTableBlockEntity table, int fallback) {
        return quality(table.river(), fallback);
    }

    public static int quality(SurveyProject project, int fallback) {
        State state = state(project);
        return state == null ? fallback : state.quality;
    }

    @Nullable
    private static State state(SurveyProject project) {
        if (!(project.world() instanceof ServerWorld world)) return null;
        var states = WORLDS.get(world);
        State state = states == null ? null : states.get(Key.of(project));
        return state != null && state.project == project && state.plan == project.plan() ? state : null;
    }

    static void unload(ServerWorld world) {
        WORLDS.remove(world);
        CURSORS.remove(world);
    }

    static void clear() {
        WORLDS.clear();
        CURSORS.clear();
    }

    private static boolean near(BlockPos a, BlockPos b, int radius) {
        return Math.abs(a.getX() - b.getX()) <= radius && Math.abs(a.getZ() - b.getZ()) <= radius;
    }
}
