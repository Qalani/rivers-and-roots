package dev.riversandroots.beaver.engineering;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/**
 * The shared, server-authoritative attraction gate. A forage cache and its survey
 * recommendation inspect the same local connected water using the restoration
 * system's physical habitat score. Requests queue work; they never scan an entire
 * river, request a chunk, or spawn an animal themselves.
 */
public final class BeaverRiverCondition {
    public enum Status {
        SCANNING,
        GOOD,
        NEEDS_RESTORATION,
        UNEXPLORED,
        NO_WATER
    }

    public record Assessment(
            Status status, int quality, int required, int waterCells, long assessedAt, String summary) {
        public boolean pending() {
            return status == Status.SCANNING;
        }

        public boolean complete() {
            return !pending();
        }

        public boolean good() {
            return status == Status.GOOD;
        }
    }

    static final int MAX_ENTRIES = 128, MAX_ACTIVE_SCANS = 4, QUANTUM = 32;
    static final long FRESH_TICKS = 400, RECHECK_INCOMPLETE_TICKS = 40, IDLE_TICKS = 2400;
    private static final Map<ServerWorld, WorldState> WORLDS = new WeakHashMap<>();

    private static final class WorldState {
        final LinkedHashMap<Long, Entry> entries = new LinkedHashMap<>();
        int cursor;
    }

    private static final class Entry {
        final BlockPos seed;
        final int range, required;
        long lastRequested, completedAt = -1;
        int work;
        ConnectedRiverScanner scanner;
        Assessment result;
        List<ChunkPos> observedChunks = List.of();

        Entry(BlockPos seed, int range, int required, long now) {
            this.seed = seed.toImmutable();
            this.range = range;
            this.required = required;
            lastRequested = now;
        }

        boolean pending() {
            return result == null;
        }

        void restart() {
            scanner = null;
            result = null;
            completedAt = -1;
            work = 0;
            observedChunks = List.of();
        }
    }

    private BeaverRiverCondition() {}

    public static int requiredQuality() {
        return RiversAndRoots.CONFIG == null ? 60 : Math.clamp(RiversAndRoots.CONFIG.beaverMinimumRiverQuality, 1, 100);
    }

    public static int range() {
        return RiversAndRoots.CONFIG == null ? 48 : Math.clamp(RiversAndRoots.CONFIG.beaverQualityRange, 16, 64);
    }

    /** Exact entrance keys prevent a nearby disconnected pond borrowing a river's score. */
    public static Assessment request(ServerWorld world, BlockPos water) {
        int required = requiredQuality(), range = range();
        long now = world.getTime();
        if (!loaded(world, water))
            return unavailable(
                    required, "Explore the nearby river before attracting beavers; its condition is not fully known.");
        if (!world.getFluidState(water).isIn(FluidTags.WATER))
            return new Assessment(
                    Status.NO_WATER,
                    0,
                    required,
                    0,
                    now,
                    "No connected freshwater remains at this entrance. Place the forage beside water, then refresh.");
        WorldState state = WORLDS.computeIfAbsent(world, ignored -> new WorldState());
        long key = water.asLong();
        Entry entry = state.entries.get(key);
        if (entry != null && (entry.range != range || entry.required != required)) {
            state.entries.remove(key);
            entry = null;
        }
        if (entry == null) {
            evictIdle(state, now);
            if (state.entries.size() >= MAX_ENTRIES) {
                // Completed observations are disposable; pending jobs with live requesters
                // retain their place so repeated requests cannot starve them.
                Iterator<Entry> older = state.entries.values().iterator();
                while (older.hasNext())
                    if (!older.next().pending()) {
                        older.remove();
                        break;
                    }
            }
            if (state.entries.size() >= MAX_ENTRIES)
                return pending(
                        required,
                        "Waiting for the river-condition assessment queue. Beavers need " + required
                                + "/100 (Good by default).");
            entry = new Entry(water, range, required, now);
            state.entries.put(key, entry);
        }
        entry.lastRequested = now;
        if (!entry.pending()) {
            long age = now - entry.completedAt;
            long lifetime = entry.result.status() == Status.UNEXPLORED ? RECHECK_INCOMPLETE_TICKS : FRESH_TICKS;
            if (age < 0 || age >= lifetime || !allLoaded(world, entry.observedChunks)) entry.restart();
        }
        if (entry.pending())
            return pending(
                    required,
                    "Assessing this connected river section (up to " + range
                            + " water steps). Beavers need river condition " + required
                            + "/100; the assessment is still running.");
        return entry.result;
    }

    /** One shared finite world budget, round-robin between active local assessments. */
    public static int tick(ServerWorld world, int budget) {
        int allowed = Math.clamp(budget, 0, 512);
        if (allowed == 0) return 0;
        WorldState state = WORLDS.get(world);
        if (state == null) return 0;
        evictIdle(state, world.getTime());
        int used = 0;
        while (used < allowed) {
            List<Entry> active = new ArrayList<>(MAX_ACTIVE_SCANS);
            for (Entry entry : state.entries.values()) if (entry.pending() && entry.scanner != null) active.add(entry);
            if (active.size() < MAX_ACTIVE_SCANS)
                for (Entry entry : state.entries.values()) {
                    if (active.size() >= MAX_ACTIVE_SCANS) break;
                    if (entry.pending() && entry.scanner == null) {
                        entry.scanner = ConnectedRiverScanner.fromExactSurface(world, entry.seed, entry.range);
                        active.add(entry);
                    }
                }
            if (active.isEmpty()) break;
            Entry entry = active.get(Math.floorMod(state.cursor++, active.size()));
            int spent = entry.scanner.step(Math.min(QUANTUM, allowed - used));
            used += Math.max(1, spent);
            entry.work += spent;
            if (entry.scanner.isDone()) {
                RiverSection section = entry.scanner.result();
                entry.result = assess(section, entry.required);
                entry.completedAt = world.getTime();
                Set<ChunkPos> chunks = new HashSet<>();
                chunks.add(new ChunkPos(entry.seed));
                for (var cell : section.water()) chunks.add(new ChunkPos(cell.pos()));
                for (var cell : section.banks()) chunks.add(new ChunkPos(cell.pos()));
                entry.observedChunks = List.copyOf(chunks);
                entry.scanner = null;
            }
        }
        return used;
    }

    /** Player planting, removal, buckets and restoration edits revoke nearby approval immediately. */
    public static void invalidate(ServerWorld world, BlockPos changed) {
        WorldState state = WORLDS.get(world);
        if (state == null) return;
        for (Entry entry : state.entries.values()) {
            long dx = (long) entry.seed.getX() - changed.getX(), dz = (long) entry.seed.getZ() - changed.getZ();
            int reach = entry.range + 12;
            if (dx * dx + dz * dz <= (long) reach * reach) entry.restart();
        }
    }

    public static void clear(ServerWorld world) {
        WORLDS.remove(world);
    }

    /** Pure interpretation of completed physical evidence, also used by regression tests. */
    public static Assessment assess(RiverSection section, int required) {
        required = Math.clamp(required, 0, 100);
        if (section.unloadedEdges()
                || section.capacityLimited()
                || section.retainedWaterCells() > 0
                || section.retainedBankCells() > 0)
            return unavailable(
                    required,
                    "Explore the nearby connected water and keep it loaded, then refresh. Beavers need a current river-condition assessment of "
                            + required + "/100.");
        if (section.water().isEmpty())
            return new Assessment(
                    Status.NO_WATER,
                    0,
                    required,
                    0,
                    section.surveyedAt(),
                    "No connected freshwater was found. Place the forage beside a river or wetland.");
        int quality = RiverEcology.quality(section);
        if (quality >= required)
            return new Assessment(
                    Status.GOOD,
                    quality,
                    required,
                    section.water().size(),
                    section.surveyedAt(),
                    "River condition " + quality + "/100; attraction target " + required
                            + "/100. This connected section is ready to attract beavers.");
        return new Assessment(
                Status.NEEDS_RESTORATION,
                quality,
                required,
                section.water().size(),
                section.surveyedAt(),
                "River condition " + quality + "/100; beavers need " + required + "/100. " + advice(section));
    }

    private static String advice(RiverSection section) {
        int water = section.water().size(),
                open = 0,
                green = 0,
                groups = 0,
                shallow = 0,
                deep = 0,
                woody = 0,
                barriers = 0;
        double greeneryTarget = 0, woodyTarget = 0;
        for (var cell : section.water()) {
            if (cell.open()) open++;
            if ((cell.plantMask() & 15) != 0) green++;
            groups |= cell.plantMask() & 15;
            if (cell.depth() == 1) shallow++;
            if (cell.depth() >= 2 && cell.depth() <= 5) deep++;
            if (cell.woodyCover()) woody++;
            barriers += cell.barrierEdges();
            greeneryTarget += cell.form().greeneryTarget();
            woodyTarget += cell.form().woodyTarget();
        }
        List<String> changes = new ArrayList<>();
        if (barriers > water / 2) changes.add("remove unnecessary hard barriers");
        if (green < greeneryTarget * .8 || Integer.bitCount(groups) < 2)
            changes.add("spread mixed bank and aquatic plants along the reach");
        if (open < water * .65) changes.add("keep more of the channel as open water");
        if (shallow < water * .08 || deep < water * .08) changes.add("retain both shallow margins and deeper pockets");
        if (woody < woodyTarget * .7) changes.add("add some woody bank cover");
        if (changes.isEmpty()) changes.add("improve mixed vegetation and natural bank cover across more of the reach");
        return "To improve it, " + String.join(" and ", changes.subList(0, Math.min(2, changes.size())))
                + ", then refresh.";
    }

    private static Assessment pending(int required, String summary) {
        return new Assessment(Status.SCANNING, -1, required, 0, -1, summary);
    }

    private static Assessment unavailable(int required, String summary) {
        return new Assessment(Status.UNEXPLORED, -1, required, 0, -1, summary);
    }

    private static boolean loaded(ServerWorld world, BlockPos pos) {
        return world.isInBuildLimit(pos)
                && world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private static boolean allLoaded(ServerWorld world, List<ChunkPos> chunks) {
        for (ChunkPos chunk : chunks) if (world.getChunkManager().getWorldChunk(chunk.x, chunk.z) == null) return false;
        return true;
    }

    private static void evictIdle(WorldState state, long now) {
        state.entries.values().removeIf(entry -> now < entry.lastRequested || now - entry.lastRequested > IDLE_TICKS);
    }
}
