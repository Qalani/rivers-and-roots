package dev.riversandroots.fishery;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** Loaded stations share bounded table indexing and catches, including overlapping survey tables. */
public final class FisheryManager {
    public static final long MAX_OBSERVATION_AGE = 6000;
    private static final int MAX_STATIONS = 512, MAX_EVIDENCE = 64;
    private static final Map<ServerWorld, RuntimeState> WORLDS = new IdentityHashMap<>();
    private static boolean registered;

    private FisheryManager() {}

    public static void register() {
        if (registered) return;
        registered = true;
        ServerTickEvents.END_WORLD_TICK.register(FisheryManager::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> WORLDS.remove(world));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> WORLDS.clear());
    }

    static boolean touch(ServerWorld world, SustainableFisheryBlockEntity station) {
        RuntimeState runtime = WORLDS.computeIfAbsent(world, ignored -> new RuntimeState());
        long key = station.getPos().asLong();
        Entry entry = runtime.stations.get(key);
        if (entry == null || entry.station != station) {
            if (runtime.stations.size() >= MAX_STATIONS) return false;
            runtime.stations.put(key, new Entry(station, world.getTime()));
            runtime.order.remove(key);
            runtime.order.addLast(key);
            runtime.registryRevision++;
        } else entry.seenAt = world.getTime();
        return true;
    }

    public static void forget(World world, BlockPos pos) {
        if (!(world instanceof ServerWorld server)) return;
        RuntimeState runtime = WORLDS.get(server);
        if (runtime == null) return;
        if (runtime.stations.remove(pos.asLong()) != null) runtime.registryRevision++;
        runtime.order.remove(pos.asLong());
    }

    public record SurveyPatch(BlockPos station, FisheryFishingPatches.Patch patch) {}

    public record SurveyPatches(int stations, int scanners, List<SurveyPatch> patches) {}

    /** Uses the existing loaded-station index and cached route assessment; never scans or loads terrain. */
    public static SurveyPatches surveyPatches(ServerWorld world, RiverSurveyTableBlockEntity table) {
        RuntimeState runtime = WORLDS.get(world);
        if (runtime == null || table.isRemoved() || loadedTable(world, table.getPos()) != table)
            return new SurveyPatches(0, 0, List.of());
        int stations = 0, scanners = 0;
        Map<BlockPos, SurveyPatch> unique = new HashMap<>();
        for (Entry entry : runtime.stations.values()) {
            var station = entry.station;
            if (station.isRemoved()
                    || world.getTime() - entry.seenAt > 2
                    || !table.getPos().equals(station.boundTable())
                    || world.getChunkManager()
                                    .getWorldChunk(
                                            station.getPos().getX() >> 4,
                                            station.getPos().getZ() >> 4)
                            == null) continue;
            stations++;
            if (!station.hasScanner()) continue;
            scanners++;
            for (var patch : station.fishingPatches()) {
                if (world.getChunkManager()
                                .getWorldChunk(
                                        patch.pos().getX() >> 4, patch.pos().getZ() >> 4)
                        == null) continue;
                SurveyPatch next = new SurveyPatch(station.getPos().toImmutable(), patch);
                unique.merge(
                        patch.pos(),
                        next,
                        (a, b) -> b.patch.multiplierPermille() > a.patch.multiplierPermille()
                                        || b.patch.multiplierPermille() == a.patch.multiplierPermille()
                                                && b.station.asLong() < a.station.asLong()
                                ? b
                                : a);
            }
        }
        var patches = unique.values().stream()
                .sorted(Comparator.comparingDouble(
                                (SurveyPatch p) -> p.patch.pos().getSquaredDistance(table.getPos()))
                        .thenComparingLong(p -> p.patch.pos().asLong()))
                .limit(32)
                .toList();
        return new SurveyPatches(stations, scanners, patches);
    }

    static void changedBinding(ServerWorld world) {
        RuntimeState runtime = WORLDS.get(world);
        if (runtime != null) runtime.registryRevision++;
    }

    private static void tick(ServerWorld world) {
        RuntimeState runtime = WORLDS.get(world);
        if (runtime == null) return;
        // At most four stations serviced and 512 survey cells indexed per world tick.
        int work = 4;
        while (work-- > 0 && !runtime.order.isEmpty()) {
            long key = runtime.order.removeFirst();
            Entry entry = runtime.stations.get(key);
            if (entry == null) continue;
            var station = entry.station;
            if (station.isRemoved()
                    || world.getTime() - entry.seenAt > 2
                    || world.getChunkManager()
                                    .getWorldChunk(
                                            station.getPos().getX() >> 4,
                                            station.getPos().getZ() >> 4)
                            == null) {
                runtime.stations.remove(key);
                runtime.registryRevision++;
                continue;
            }
            runtime.order.addLast(key);
            station.service(world, runtime);
        }
        int budget = 512;
        while (budget > 0 && !runtime.indexing.isEmpty()) {
            Evidence evidence = runtime.indexing.removeFirst();
            if (runtime.evidence.get(evidence.table.getPos().asLong()) != evidence || evidence.table.isRemoved()) {
                budget--;
                continue;
            }
            int used = evidence.step(Math.min(64, budget));
            budget -= Math.max(1, used);
            if (!evidence.ready) runtime.indexing.addLast(evidence);
        }
    }

    @Nullable
    static RiverSurveyTableBlockEntity loadedTable(ServerWorld world, BlockPos pos) {
        return world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null
                        && world.getBlockEntity(pos) instanceof RiverSurveyTableBlockEntity table
                        && !table.isRemoved()
                ? table
                : null;
    }

    @Nullable
    static Evidence evidence(RuntimeState runtime, RiverSurveyTableBlockEntity table) {
        RiverSection section = table.section();
        if (section == null || table.assessment() == null) return null;
        long key = table.getPos().asLong();
        Evidence old = runtime.evidence.get(key);
        if (old != null && old.belongsTo(table)) return old;
        if (old == null && runtime.evidence.size() >= MAX_EVIDENCE) {
            // Evict the oldest cached assessment; every station remains able to re-request it.
            long first = runtime.evidence.keySet().iterator().next();
            runtime.evidence.remove(first);
        }
        Evidence created = new Evidence(table, section);
        runtime.evidence.put(key, created);
        runtime.indexing.addLast(created);
        return created;
    }

    static int sharingStations(ServerWorld world, RuntimeState runtime, Evidence evidence) {
        if (evidence.cohortRevision == runtime.registryRevision && world.getTime() - evidence.cohortAt < 100)
            return evidence.cohort;
        int count = 0;
        for (var entry : runtime.stations.values()) {
            var station = entry.station;
            if (station.isRemoved()
                    || world.getTime() - entry.seenAt > 2
                    || station.launch() == null
                    || station.boundTable() == null
                    || station.quality() < FisheryPolicy.MIN_QUALITY) continue;
            if (evidence.water.containsKey(column(station.launch()))) count++;
        }
        evidence.cohort = Math.max(1, count);
        evidence.cohortRevision = runtime.registryRevision;
        evidence.cohortAt = world.getTime();
        return evidence.cohort;
    }

    /** A heron only considers actual loaded stations with fish. No terrain search occurs here. */
    @Nullable
    public static SustainableFisheryBlockEntity raidTarget(HeronEntity bird) {
        if (!(bird.getWorld() instanceof ServerWorld server)) return null;
        RuntimeState runtime = WORLDS.get(server);
        if (runtime == null) return null;
        SustainableFisheryBlockEntity best = null;
        double bestDistance = 20 * 20;
        for (var entry : runtime.stations.values()) {
            var candidate = entry.station;
            if (candidate.isRemoved()
                    || server.getTime() - entry.seenAt > 2
                    || !candidate.canBeRaided(server.getTime())) continue;
            double distance = bird.squaredDistanceTo(candidate.getPos().toCenterPos());
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Each skiff position is an open, loaded water surface, including water created by beavers. */
    public static boolean navigableSurface(ServerWorld world, BlockPos pos) {
        return navigationProblem(world, pos) == null;
    }

    /** Why a skiff cannot float at this surface cell, in words for players, or null when it can. */
    @Nullable
    public static String navigationProblem(ServerWorld world, BlockPos pos) {
        if (world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) == null)
            return "that water is not loaded";
        var state = world.getBlockState(pos);
        if (!state.getFluidState().isIn(FluidTags.WATER)) return "there is no water there";
        // Hulls brush through soft underwater and floating plants (seagrass, kelp, rushes, iris, lily pads).
        // Reed beds stay solid to boats, as they are to vanilla boats, and so do waterlogged solid blocks.
        if (!passablePlant(world, pos, state))
            return "the water holds " + state.getBlock().getName().getString();
        var above = world.getBlockState(pos.up());
        if (!above.isAir()
                && (!above.getFluidState().isEmpty()
                        || !above.isOf(Blocks.LILY_PAD) && !passablePlant(world, pos.up(), above)))
            return above.getBlock().getName().getString() + " sits on the water";
        var head = world.getBlockState(pos.up(2));
        if (!head.getCollisionShape(world, pos.up(2)).isEmpty())
            return head.getBlock().getName().getString() + " leaves too little headroom above the water";
        return null;
    }

    private static boolean passablePlant(ServerWorld world, BlockPos pos, net.minecraft.block.BlockState state) {
        if (state.isOf(Blocks.WATER)
                || state.getBlock() instanceof dev.riversandroots.beaver.engineering.BeaverPoolWaterBlock) return true;
        return !(state.getBlock() instanceof dev.riversandroots.block.ReedBedBlock)
                && state.getCollisionShape(world, pos).isEmpty()
                && !state.isOf(Blocks.BUBBLE_COLUMN);
    }

    /** Distance is earned by measured connected water, never by selecting a larger radius alone. */
    static int excursionLimit(Evidence evidence) {
        int measured = (int) Math.floor(evidence.maxSpan * .85);
        int selected = (int) Math.floor(evidence.range * (2.0 / 3.0));
        return Math.clamp(Math.min(measured, selected), 5, FisheryTrip.MAX_EXCURSION);
    }

    /** The central landing launches into the first open water cell immediately ahead of its deck. */
    @Nullable
    static BlockPos launchWater(ServerWorld world, Evidence evidence, BlockPos station) {
        var state = world.getBlockState(station);
        if (!(state.getBlock() instanceof SustainableFisheryBlock)) return null;
        var berths = FisheryUpgrades.berthPositions(world, station, state);
        if (berths.isEmpty()) return null;
        BlockPos launch = berths.getFirst().offset(state.get(SustainableFisheryBlock.FACING));
        var cell = evidence.water.get(column(launch));
        return cell != null && cell.pos().equals(launch) && navigableSurface(world, launch) ? launch : null;
    }

    /** A reusable, resumable loaded-water search. At most 256 columns are expanded per service. */
    static final class RouteSearch {
        private static final int MAX_COLUMNS = 32_768;
        final Evidence evidence;
        final BlockPos start;
        final int maximumDistance;
        private final List<BlockPos> launches;
        private final ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
        private final Map<Long, BlockPos> parents = new HashMap<>();
        private final Map<Long, Integer> distances = new HashMap<>();
        private final List<List<BlockPos>> destinations = new ArrayList<>();
        private final Direction[] directions = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        private List<BlockPos> reachableSurface = List.of();
        private List<FisheryFishingPatches.Patch> patches = List.of();
        private boolean done, finished;
        private int farthest;

        RouteSearch(ServerWorld world, Evidence evidence, BlockPos station, long seed) {
            this.evidence = evidence;
            this.start = launchWater(world, evidence, station);
            maximumDistance = excursionLimit(evidence);
            var state = world.getBlockState(station);
            List<BlockPos> entries = new ArrayList<>();
            if (start != null)
                for (BlockPos berth : availableBerths(world, station, state)) {
                    BlockPos launch = berth.offset(state.get(SustainableFisheryBlock.FACING));
                    var cell = evidence.water.get(column(launch));
                    if (cell == null || !cell.pos().equals(launch) || !navigableSurface(world, launch)) {
                        entries.clear();
                        break;
                    }
                    entries.add(launch.toImmutable());
                }
            launches = List.copyOf(entries);
            // Extra topology margin lets the outside berths reach the same basin without increasing excursion limits.
            for (int n = 0; n <= maximumDistance + 4; n++) destinations.add(new ArrayList<>());
            Random random = new Random(seed);
            for (int i = directions.length - 1; i > 0; i--) {
                int other = random.nextInt(i + 1);
                Direction swap = directions[i];
                directions[i] = directions[other];
                directions[other] = swap;
            }
            if (start == null || launches.isEmpty()) {
                done = true;
                finished = true;
                return;
            }
            frontier.add(start);
            parents.put(column(start), null);
            distances.put(column(start), 0);
            destinations.getFirst().add(start);
        }

        boolean step(ServerWorld world, int budget) {
            int used = 0;
            while (!done && used++ < Math.clamp(budget, 1, 256) && !frontier.isEmpty()) {
                BlockPos current = frontier.removeFirst();
                int distance = distances.get(column(current));
                if (distance >= maximumDistance + 4) continue;
                for (Direction direction : directions) {
                    if (parents.size() >= MAX_COLUMNS) {
                        done = true;
                        break;
                    }
                    long key = column(current.offset(direction));
                    if (parents.containsKey(key)) continue;
                    var cell = evidence.water.get(key);
                    // A surface craft cannot climb a waterfall or sail across a dry bank.
                    if (cell == null || cell.pos().getY() != start.getY() || !navigableSurface(world, cell.pos()))
                        continue;
                    BlockPos next = cell.pos().toImmutable();
                    parents.put(key, current);
                    distances.put(key, distance + 1);
                    frontier.addLast(next);
                    destinations.get(distance + 1).add(next);
                    farthest = Math.max(farthest, distance + 1);
                }
            }
            if (frontier.isEmpty()) done = true;
            if (done && !finished) {
                finished = true;
                reachableSurface =
                        destinations.stream().flatMap(Collection::stream).toList();
                patches = FisheryFishingPatches.find(evidence.water, reachableSurface, start);
            }
            return done;
        }

        boolean usable() {
            return done
                    && farthest >= 3
                    && !launches.isEmpty()
                    && launches.stream().allMatch(launch -> parents.containsKey(column(launch)));
        }

        boolean matchesBerths(ServerWorld world, BlockPos station) {
            var state = world.getBlockState(station);
            if (!(state.getBlock() instanceof SustainableFisheryBlock)) return false;
            var facing = state.get(SustainableFisheryBlock.FACING);
            return launches.equals(availableBerths(world, station, state).stream()
                    .map(berth -> berth.offset(facing))
                    .toList());
        }

        private static List<BlockPos> availableBerths(
                ServerWorld world, BlockPos pos, net.minecraft.block.BlockState state) {
            return world.getBlockEntity(pos) instanceof SustainableFisheryBlockEntity station
                    ? station.assignedBerths(world)
                    : FisheryUpgrades.berthPositions(world, pos, state);
        }

        List<BlockPos> reachableSurface() {
            return reachableSurface;
        }

        List<FisheryFishingPatches.Patch> patches() {
            return patches;
        }

        List<FisheryTrip> trips(long seed, int count) {
            return trips(seed, count, false);
        }

        List<FisheryTrip> trips(long seed, int count, boolean scanner) {
            if (!usable() || count < 1 || count != launches.size()) return List.of();
            Random random = new Random(seed);
            Set<Long> chosen = new HashSet<>(), chosenPatches = new HashSet<>();
            List<FisheryTrip> result = new ArrayList<>();
            for (int boat = 0; boat < Math.min(count, 5); boat++) {
                BlockPos launch = launches.get(boat);
                List<BlockPos> path = scanner ? patchPath(launch, random, chosen, chosenPatches) : List.of();
                if (path.isEmpty()) path = randomPath(launch, random, chosen);
                if (path.isEmpty()) return List.of();
                chosen.add(column(path.getLast()));
                result.add(FisheryTrip.random(wander(path, random), random.nextLong()));
            }
            return List.copyOf(result);
        }

        private List<BlockPos> patchPath(BlockPos launch, Random random, Set<Long> chosen, Set<Long> chosenPatches) {
            List<FisheryFishingPatches.Patch> candidates = new ArrayList<>(patches);
            Collections.shuffle(candidates, random);
            for (int reuse = 0; reuse < 2; reuse++)
                for (var patch : candidates) {
                    if (reuse == 0 && chosenPatches.contains(column(patch.pos()))) continue;
                    List<BlockPos> path = pathBetween(launch, patch.pos());
                    if (validExcursion(path) && !chosen.contains(column(patch.pos()))) {
                        chosenPatches.add(column(patch.pos()));
                        return path;
                    }
                    // Additional boats can fish different water cells within the same small patch when necessary.
                    if (reuse > 0)
                        for (int n = 0; n < 24; n++) {
                            BlockPos target = patch.pos().add(random.nextInt(5) - 2, 0, random.nextInt(5) - 2);
                            if (chosen.contains(column(target))) continue;
                            path = pathBetween(launch, target);
                            if (validExcursion(path)) {
                                chosenPatches.add(column(patch.pos()));
                                return path;
                            }
                        }
                }
            return List.of();
        }

        private List<BlockPos> randomPath(BlockPos launch, Random random, Set<Long> chosen) {
            int available = Math.min(maximumDistance, farthest), minimum = Math.min(5, available);
            List<BlockPos> fallback = List.of();
            for (int attempt = 0; attempt < 96; attempt++) {
                int length = minimum + random.nextInt(available - minimum + 1);
                var choices = destinations.get(length);
                if (choices.isEmpty()) continue;
                BlockPos target = choices.get(random.nextInt(choices.size()));
                List<BlockPos> path = pathBetween(launch, target);
                if (!validExcursion(path)) continue;
                fallback = path;
                if (!chosen.contains(column(target))) return path;
            }
            return fallback;
        }

        private boolean validExcursion(List<BlockPos> path) {
            return path.size() >= Math.min(5, farthest) + 1 && path.size() <= maximumDistance + 1;
        }
        /** The two branches meet at their common ancestor, so wing boats start at their own water mooring. */
        private List<BlockPos> pathBetween(BlockPos from, BlockPos target) {
            if (!parents.containsKey(column(from)) || !parents.containsKey(column(target))) return List.of();
            List<BlockPos> first = new ArrayList<>(), second = new ArrayList<>();
            Map<Long, Integer> ancestors = new HashMap<>();
            for (BlockPos step = from; step != null; step = parents.get(column(step))) {
                ancestors.put(column(step), first.size());
                first.add(step);
            }
            BlockPos meet = target;
            while (meet != null && !ancestors.containsKey(column(meet))) {
                second.add(meet);
                meet = parents.get(column(meet));
            }
            if (meet == null) return List.of();
            List<BlockPos> path = new ArrayList<>(first.subList(0, ancestors.get(column(meet)) + 1));
            Collections.reverse(second);
            path.addAll(second);
            return path;
        }
        /** Short local detours are possible only when every side of the bend is real reachable water. */
        private List<BlockPos> wander(List<BlockPos> direct, Random random) {
            List<BlockPos> path = new ArrayList<>();
            path.add(direct.getFirst());
            int nextDetour = 2 + random.nextInt(7);
            for (int i = 0; i < direct.size() - 1; i++) {
                BlockPos a = direct.get(i), b = direct.get(i + 1);
                if (i >= nextDetour && path.size() + direct.size() - i + 2 <= FisheryTrip.MAX_STEPS + 1) {
                    int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
                    int preferred = random.nextBoolean() ? 1 : -1;
                    for (int attempt = 0; attempt < 2; attempt++) {
                        int side = attempt == 0 ? preferred : -preferred;
                        BlockPos c = a.add(-dz * side, 0, dx * side), d = b.add(-dz * side, 0, dx * side);
                        if (!parents.containsKey(column(c)) || !parents.containsKey(column(d))) continue;
                        if (path.size() > 1 && c.equals(path.get(path.size() - 2))) continue;
                        if (i + 2 < direct.size() && d.equals(direct.get(i + 2))) continue;
                        path.add(c);
                        path.add(d);
                        break;
                    }
                    nextDetour = i + 6 + random.nextInt(10);
                }
                path.add(b);
            }
            return List.copyOf(path);
        }
    }

    static final class RuntimeState {
        final LinkedHashMap<Long, Entry> stations = new LinkedHashMap<>();
        final ArrayDeque<Long> order = new ArrayDeque<>();
        final LinkedHashMap<Long, Evidence> evidence = new LinkedHashMap<>();
        final ArrayDeque<Evidence> indexing = new ArrayDeque<>();
        long registryRevision;
    }

    private static final class Entry {
        final SustainableFisheryBlockEntity station;
        long seenAt;

        Entry(SustainableFisheryBlockEntity station, long time) {
            this.station = station;
            seenAt = time;
        }
    }

    static final class Evidence {
        final RiverSurveyTableBlockEntity table;
        final RiverSection section;
        final int range, quality;
        final SurveyChallenges.Assessment assessment;
        final Map<Long, RiverSection.WaterCell> water = new HashMap<>();
        int cursor, maxSpan;
        long oldest;
        boolean ready;
        long cohortRevision = Long.MIN_VALUE, cohortAt = Long.MIN_VALUE;
        int cohort = 1;

        Evidence(RiverSurveyTableBlockEntity table, RiverSection section) {
            this.table = table;
            this.section = section;
            this.range = table.selectedRange();
            assessment = table.assessment();
            quality = assessment.quality();
            oldest = section.surveyedAt();
        }

        int step(int budget) {
            int used = 0, waterCount = section.water().size();
            while (used < budget && cursor < waterCount + section.banks().size()) {
                if (cursor < waterCount) {
                    var cell = section.water().get(cursor);
                    water.put(column(cell.pos()), cell);
                    maxSpan = Math.max(maxSpan, cell.pathDistance());
                    oldest = Math.min(oldest, cell.observedAt() < 0 ? section.surveyedAt() : cell.observedAt());
                } else {
                    var cell = section.banks().get(cursor - waterCount);
                    oldest = Math.min(oldest, cell.observedAt() < 0 ? section.surveyedAt() : cell.observedAt());
                }
                cursor++;
                used++;
            }
            ready = cursor >= waterCount + section.banks().size();
            return used;
        }

        boolean currentAt(long now) {
            return ready
                    && now >= oldest
                    && now - oldest <= MAX_OBSERVATION_AGE
                    && section.missingColumns() == 0
                    && !section.capacityLimited()
                    && !section.unloadedEdges();
        }

        boolean belongsTo(RiverSurveyTableBlockEntity current) {
            return current == table
                    && !current.isRemoved()
                    && current.section() == section
                    && current.selectedRange() == range
                    && current.assessment() == assessment;
        }

        int measuredScale() {
            var tier = RestorationTier.fromRange(range);
            return ready && maxSpan >= tier.minSpan() && section.water().size() >= tier.minWater()
                    ? tier.rewardScale()
                    : 0;
        }
    }

    /** A resumable scan of loaded block-entity maps; each service reads at most 64 entries. */
    static final class BindingSearch {
        private final BlockPos station;
        private int chunkIndex;
        private Iterator<BlockEntity> entities;
        private RiverSurveyTableBlockEntity nearest;
        private double distance = Double.MAX_VALUE;

        BindingSearch(BlockPos station) {
            this.station = station;
        }

        boolean step(ServerWorld world) {
            int used = 0;
            while (used < 64 && chunkIndex < 9) {
                if (entities == null) {
                    int dx = chunkIndex % 3 - 1, dz = chunkIndex / 3 - 1;
                    var chunk = world.getChunkManager()
                            .getWorldChunk((station.getX() >> 4) + dx, (station.getZ() >> 4) + dz);
                    if (chunk == null) {
                        chunkIndex++;
                        used++;
                        continue;
                    }
                    entities = chunk.getBlockEntities().values().iterator();
                }
                try {
                    if (!entities.hasNext()) {
                        chunkIndex++;
                        entities = null;
                        used++;
                        continue;
                    }
                    BlockEntity entity = entities.next();
                    used++;
                    if (!(entity instanceof RiverSurveyTableBlockEntity table) || table.isRemoved()) continue;
                    BlockPos pos = table.getPos();
                    if (Math.abs(pos.getX() - station.getX()) > 16
                            || Math.abs(pos.getZ() - station.getZ()) > 16
                            || Math.abs(pos.getY() - station.getY()) > 8) continue;
                    double squared = station.getSquaredDistance(pos);
                    if (squared < distance) {
                        nearest = table;
                        distance = squared;
                    }
                } catch (ConcurrentModificationException modified) {
                    // Changes during a multi-tick search restart only this loaded map, inside the same budget.
                    entities = null;
                    used++;
                }
            }
            return chunkIndex >= 9;
        }

        RiverSurveyTableBlockEntity result() {
            return nearest;
        }
    }
}
