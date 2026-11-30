package dev.riversandroots.beaver.engineering;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.BeaverForageBlockEntity;
import dev.riversandroots.network.BeaverSitesPayload;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameRules;
import org.jetbrains.annotations.Nullable;

/**
 * Incremental, read-only recommendations on the selected connected reach.
 * The shared local river-condition assessment is the main attraction requirement.
 * Healthy candidates then try the same finite construction alternatives as real colonies.
 */
public final class BeaverSiteSurvey {
    private static final int ENOUGH_SUITABLE = 4;
    private final ServerWorld world;
    private final UUID requester;
    private final RiverSection section;
    private final Set<Long> selectedColumns = new HashSet<>();
    private final BeaverSiteCandidates choices;
    private final List<BlockPos> candidates = new ArrayList<>();
    private final List<BeaverSitesPayload.Site> results = new ArrayList<>();
    private final Map<Long, Set<ChunkPos>> requiredChunks = new HashMap<>();
    private int stage, cursor, candidate;
    private boolean done, unavailable;
    private String notice = "Finding banks beside the selected river; Good river condition is required";
    private @Nullable BlockPos forage, water;
    private @Nullable UUID recovering;
    private @Nullable BeaverRiverCondition.Assessment condition;
    private @Nullable BeaverEngineeringState.Colony preview;
    private @Nullable BeaverSettlementPlanner planner;

    public BeaverSiteSurvey(ServerWorld world, UUID requester, RiverSection section) {
        this.world = world;
        this.requester = requester;
        this.section = section;
        this.choices = new BeaverSiteCandidates(section.seed());
    }

    public boolean done() {
        return done;
    }

    String diagnostics() {
        return planner == null ? notice : planner.diagnostics();
    }

    public List<BeaverSitesPayload.Site> sites() {
        // Only terrain used by a checked plan must stay loaded. Unused distant corners
        // of the maximum basin radius must not turn a workable compact plan red.
        List<BeaverSitesPayload.Site> current = new ArrayList<>(results.size());
        for (var site : results) {
            if (site.suitability() <= BeaverSitesPayload.NEEDS_RESTORATION && !siteReady(site.forage()))
                current.add(new BeaverSitesPayload.Site(
                        site.forage(),
                        site.anchor(),
                        site.lodge(),
                        BeaverSitesPayload.UNEXPLORED,
                        site.poolCells(),
                        site.work(),
                        "Part of this assessed habitat is no longer loaded. Approach this bank and refresh.",
                        site.pondOutline(),
                        site.dam(),
                        site.bankWork(),
                        site.clearWork(),
                        site.excavateWork(),
                        site.workOutline()));
            else current.add(site);
        }
        current.sort(Comparator.comparingInt(BeaverSitesPayload.Site::suitability)
                .thenComparing(Comparator.comparingInt(BeaverSitesPayload.Site::poolCells)
                        .reversed())
                .thenComparingInt(BeaverSitesPayload.Site::work));
        return current.stream().limit(BeaverSitesPayload.MAX_SITES).toList();
    }

    public BeaverSitesPayload snapshot(UUID session, long revision, int range) {
        return new BeaverSitesPayload(
                session,
                revision,
                range,
                unavailable
                        ? BeaverSitesPayload.UNAVAILABLE
                        : done ? BeaverSitesPayload.COMPLETE : BeaverSitesPayload.SCANNING,
                candidate,
                candidates.size(),
                notice,
                sites());
    }

    /** Work is bounded by sampled columns and shared planner units; quality runs on its world budget. */
    public int step(int budget) {
        if (done || budget <= 0) return 0;
        if (!world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)
                || !world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)) {
            unavailable = true;
            done = true;
            results.clear();
            notice =
                    "Beaver settlement is paused by mobGriefing or mob spawning. Enable the relevant world rule, then refresh.";
            return 1;
        }
        int used = 0;
        while (!done && used < budget) {
            if (stage == 0) {
                if (cursor >= section.water().size()) {
                    if (selectedColumns.isEmpty()) {
                        done = true;
                        notice = "No connected freshwater has been surveyed here yet.";
                        continue;
                    }
                    cursor = 0;
                    stage = 1;
                    continue;
                }
                selectedColumns.add(column(section.water().get(cursor++).pos()));
                used++;
                notice = "Reading the connected reach: " + cursor + "/"
                        + section.water().size() + " water columns";
            } else if (stage == 1) {
                if (cursor >= section.banks().size()) {
                    int configured = RiversAndRoots.CONFIG == null ? 96 : RiversAndRoots.CONFIG.beaverSiteCandidates;
                    int distance = section.maxPathDistance(),
                            tier = distance <= 50 ? 64 : distance <= 100 ? 80 : distance <= 175 ? 88 : 96;
                    candidates.addAll(
                            choices.select(Math.clamp(Math.min(configured, tier), 1, BeaverSitesPayload.MAX_ASSESSED)));
                    cursor = 0;
                    stage = 2;
                    if (candidates.isEmpty()) {
                        done = true;
                        notice =
                                "No supported forage position was found on the observed banks. Restore a small dry bank beside the connected water, then refresh.";
                    }
                    continue;
                }
                offer(section.banks().get(cursor++));
                used++;
                notice = "Finding forage positions: " + cursor + "/"
                        + section.banks().size() + " bank columns";
            } else if (stage == 2) {
                if (candidate >= candidates.size()) {
                    complete();
                    continue;
                }
                forage = candidates.get(candidate);
                water = null;
                preview = null;
                planner = null;
                condition = null;
                recovering = null;
                used++;
                if (prepareCandidate()) stage = 3;
            } else if (stage == 3) {
                used++;
                condition = BeaverRiverCondition.request(world, water);
                notice = "Bank " + (candidate + 1) + "/" + candidates.size() + " · " + condition.summary();
                if (condition.pending()) return used;
                if (!condition.good()) {
                    reject(
                            condition.status() == BeaverRiverCondition.Status.NEEDS_RESTORATION
                                    ? BeaverSitesPayload.NEEDS_RESTORATION
                                    : condition.status() == BeaverRiverCondition.Status.UNEXPLORED
                                            ? BeaverSitesPayload.UNEXPLORED
                                            : BeaverSitesPayload.UNSUITABLE,
                            condition.summary());
                    continue;
                }
                String blocked = availability();
                if (blocked != null) {
                    reject(BeaverSitesPayload.UNSUITABLE, condition.summary() + " " + blocked);
                    continue;
                }
                // A stopped, untouched colony is reusable. Excluding its own UUID from
                // overlap checks gives its surviving workers a genuine replacement plan.
                preview = new BeaverEngineeringState.Colony(
                        recovering == null ? UUID.randomUUID() : recovering, water, requester, world.getTime());
                preview.entrance = water;
                preview.forage = forage;
                planner = new BeaverSettlementPlanner(world, preview, forage);
                stage = 4;
            } else if (stage == 4) {
                int allowance = Math.min(64, budget - used), spent = planner.step(allowance);
                used += Math.max(1, spent);
                notice = "Bank " + (candidate + 1) + "/" + candidates.size() + " · " + condition.quality()
                        + "/100 river condition · " + planner.progressNotice();
                if (!planner.done()) {
                    if (spent < allowance) return used;
                    continue;
                }
                if (planner.failed()) {
                    reject(
                            planner.exploratoryFailure()
                                    ? BeaverSitesPayload.UNEXPLORED
                                    : BeaverSitesPayload.UNSUITABLE,
                            condition.summary() + " " + planner.reason());
                    continue;
                }
                stage = 5;
            } else {
                used++;
                // Approval can expire during a large plan. Never publish an old green
                // result after the local river has changed or become unhealthy.
                condition = BeaverRiverCondition.request(world, water);
                notice = "Finishing bank " + (candidate + 1) + " · " + condition.summary();
                if (condition.pending()) return used;
                if (!condition.good()) {
                    reject(
                            condition.status() == BeaverRiverCondition.Status.NEEDS_RESTORATION
                                    ? BeaverSitesPayload.NEEDS_RESTORATION
                                    : BeaverSitesPayload.UNEXPLORED,
                            condition.summary());
                    continue;
                }
                if (!placementCell(forage)
                        || !BeaverForageBlockEntity.usableWater(world, water)
                        || !selectedColumns.contains(column(water))) {
                    reject(
                            BeaverSitesPayload.UNSUITABLE,
                            "This bank or its connected entrance changed during assessment. Refresh before placing forage.");
                    continue;
                }
                String blocked = availability();
                if (blocked != null) {
                    reject(BeaverSitesPayload.UNSUITABLE, condition.summary() + " " + blocked);
                    continue;
                }
                if (BeaverEngineering.planOverlaps(world, preview, preview.id)) {
                    reject(
                            BeaverSitesPayload.UNSUITABLE,
                            "This checked plan now overlaps another colony's construction. Refresh to try another bank.");
                    continue;
                }
                String message = condition.summary() + " "
                        + (recovering == null
                                ? "Place a Beaver Forage Bundle here. Beavers can build the shown habitat and reshape its banks."
                                : "Place forage here to reuse the stopped colony and its surviving workers with this new plan.")
                        + " Nearby trees help supply timber, but are not required for attraction.";
                accept(message);
            }
        }
        return used;
    }

    private void offer(RiverSection.BankCell bank) {
        BlockPos p = bank.pos();
        boolean loaded = BeaverEngineering.loaded(world, p) && BeaverEngineering.loaded(world, p.down());
        if (loaded && !placementCell(p)) return;
        choices.offer(p, bank.woodyCover(), loaded, loaded && diskReady(p, 24));
    }

    private boolean prepareCandidate() {
        if (!BeaverEngineering.loaded(world, forage) || !BeaverEngineering.loaded(world, forage.down())) {
            reject(
                    BeaverSitesPayload.UNEXPLORED,
                    "This bank is a retained field observation. Approach it and refresh to assess the local river condition.");
            return false;
        }
        if (!placementCell(forage)) {
            advance();
            return false;
        }
        // Choose from the selected connected water itself. A closer disconnected puddle,
        // or a different Y value for the same water column, cannot veto a healthy river.
        water = BeaverForageBlockEntity.findWater(world, forage, BeaverForageBlockEntity.WATER_RADIUS, selectedColumns);
        if (water == null) {
            advance();
            return false;
        }
        return true;
    }

    @Nullable
    private String availability() {
        if (!placementCell(forage) || !BeaverEngineering.permitted(world, forage, null))
            return "This forage position is obstructed or protected.";
        recovering = BeaverEngineering.recoverableColonyNear(world, forage, requester);
        if (recovering != null) return null;
        if (BeaverEngineering.state(world).colonies.size() >= BeaverEngineeringState.MAX_COLONIES)
            return "This world has reached its supported colony limit.";
        var nearby = world.getEntitiesByClass(
                BeaverEntity.class, new Box(water).expand(64, 16, 64), entity -> entity.isAlive());
        int cap = RiversAndRoots.CONFIG == null ? 12 : RiversAndRoots.CONFIG.beaverLocalPopulationCap;
        if (nearby.size() >= cap && nearby.stream().noneMatch(e -> e.colonyId() == null))
            return "This stretch already supports its local beaver population.";
        if (!BeaverForageBlockEntity.hasRecruitmentEntrance(world, water, nearby))
            return "Leave one collision-free freshwater entrance for arriving beavers, then refresh.";
        return null;
    }

    private boolean placementCell(BlockPos p) {
        if (!BeaverEngineering.loaded(world, p)
                || !BeaverEngineering.loaded(world, p.down())
                || !world.getWorldBorder().contains(p)) return false;
        BlockState state = world.getBlockState(p);
        return state.isReplaceable()
                && state.getFluidState().isEmpty()
                && !BeaverEngineering.knownPlayerBuild(world, p)
                && BeaverContent.FORAGE_CACHE.getDefaultState().canPlaceAt(world, p);
    }

    private boolean siteReady(BlockPos forage) {
        for (ChunkPos chunk : requiredChunks.getOrDefault(forage.asLong(), Set.of(new ChunkPos(forage))))
            if (world.getChunkManager().getWorldChunk(chunk.x, chunk.z) == null) return false;
        return true;
    }

    private boolean diskReady(BlockPos center, int radius) {
        for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++)
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++) {
                int nx = Math.clamp(center.getX(), x * 16, x * 16 + 15),
                        nz = Math.clamp(center.getZ(), z * 16, z * 16 + 15);
                long dx = (long) nx - center.getX(), dz = (long) nz - center.getZ();
                if (dx * dx + dz * dz <= (long) radius * radius
                        && world.getChunkManager().getWorldChunk(x, z) == null) return false;
            }
        return true;
    }

    private void reject(int suitability, String reason) {
        BlockPos anchor = preview == null ? (water == null ? forage : water) : preview.anchor;
        requiredChunks.put(
                forage.asLong(),
                water == null
                        ? Set.of(new ChunkPos(forage))
                        : Set.copyOf(List.of(new ChunkPos(forage), new ChunkPos(water))));
        results.add(
                new BeaverSitesPayload.Site(forage, anchor, anchor, suitability, 0, 0, reason, List.of(), List.of()));
        advance();
    }

    private void accept(String reason) {
        Map<Long, BlockPos> columns = new LinkedHashMap<>();
        Set<ChunkPos> chunks = new HashSet<>();
        chunks.add(new ChunkPos(forage));
        chunks.add(new ChunkPos(water));
        chunks.add(new ChunkPos(preview.anchor));
        chunks.add(new ChunkPos(preview.lodge));
        for (long value : preview.fill) {
            BlockPos p = BlockPos.fromLong(value);
            chunks.add(new ChunkPos(p));
            columns.merge(column(p), p, (a, b) -> a.getY() >= b.getY() ? a : b);
        }
        List<BlockPos> outline = new ArrayList<>();
        for (BlockPos p : columns.values())
            for (Direction d : Direction.Type.HORIZONTAL)
                if (!columns.containsKey(column(p.offset(d)))) {
                    outline.add(p);
                    break;
                }
        int bankWork = 0, clearWork = 0, excavateWork = 0;
        Map<Long, BlockPos> earthworks = new LinkedHashMap<>();
        for (var work : preview.work) {
            chunks.add(new ChunkPos(work.pos()));
            if (work.kind() == BeaverEngineering.WorkKind.BANK || work.kind() == BeaverEngineering.WorkKind.ACCESS) {
                if (work.state().isAir()) clearWork++;
                else bankWork++;
            } else if (work.kind() == BeaverEngineering.WorkKind.EXCAVATE) excavateWork++;
            else continue;
            earthworks.merge(column(work.pos()), work.pos(), (a, b) -> a.getY() >= b.getY() ? a : b);
        }
        for (var boundary : preview.boundary) chunks.add(new ChunkPos(BlockPos.fromLong(boundary)));
        if (bankWork + clearWork + excavateWork > 0)
            reason += " Planned: " + bankWork + " mud/bank blocks, " + excavateWork + " soil cuts, " + clearWork
                    + " plant clearances.";
        if (columns.isEmpty()) reason += " This plan uses the existing water level.";
        requiredChunks.put(forage.asLong(), Set.copyOf(chunks));
        BeaverForageBlockEntity.recommendEntrance(world, forage, requester, water);
        results.add(new BeaverSitesPayload.Site(
                forage,
                preview.anchor,
                preview.lodge,
                BeaverSitesPayload.SUITABLE,
                columns.size(),
                preview.work.size(),
                reason,
                evenly(outline, BeaverSitesPayload.MAX_OUTLINE),
                evenly(preview.dam.stream().map(BlockPos::fromLong).toList(), BeaverSitesPayload.MAX_DAM),
                bankWork,
                clearWork,
                excavateWork,
                evenly(new ArrayList<>(earthworks.values()), BeaverSitesPayload.MAX_WORK_OUTLINE)));
        advance();
    }

    private static List<BlockPos> evenly(List<BlockPos> positions, int limit) {
        if (positions.size() <= limit) return positions;
        List<BlockPos> sampled = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) sampled.add(positions.get((int) ((long) i * positions.size() / limit)));
        return sampled;
    }

    private void advance() {
        candidate++;
        stage = 2;
        preview = null;
        planner = null;
        if (results.stream()
                        .filter(site -> site.suitability() == BeaverSitesPayload.SUITABLE)
                        .count()
                >= ENOUGH_SUITABLE) complete();
    }

    private void complete() {
        done = true;
        var shown = sites();
        long good = shown.stream()
                .filter(site -> site.suitability() == BeaverSitesPayload.SUITABLE)
                .count();
        long restore = shown.stream()
                .filter(site -> site.suitability() == BeaverSitesPayload.NEEDS_RESTORATION)
                .count();
        notice = "Beavers need river condition " + BeaverRiverCondition.requiredQuality() + "/100. " + good
                + " suitable " + (good == 1 ? "site" : "sites")
                + (restore > 0 ? " · " + restore + " needing river restoration" : "") + " after checking " + candidate
                + " of " + candidates.size() + " candidate banks; showing the best " + shown.size() + ". "
                + (candidate < candidates.size() ? "Enough suitable alternatives found. " : "")
                + "Blue shows added pool water, amber its structures and brown the beavers' earthworks. Refresh after habitat changes.";
        Map<String, Integer> limits = new HashMap<>();
        for (var result : results)
            if (result.suitability() != BeaverSitesPayload.SUITABLE) limits.merge(limitReason(result), 1, Integer::sum);
        if (!limits.isEmpty())
            notice += " Main limits: "
                    + limits.entrySet().stream()
                            .sorted(Map.Entry.<String, Integer>comparingByValue()
                                    .reversed()
                                    .thenComparing(Map.Entry.comparingByKey()))
                            .limit(3)
                            .map(e -> e.getKey() + " (" + e.getValue() + ")")
                            .collect(java.util.stream.Collectors.joining(", "))
                    + ".";
    }

    private static String limitReason(BeaverSitesPayload.Site site) {
        if (site.suitability() == BeaverSitesPayload.UNEXPLORED) return "unloaded terrain";
        if (site.suitability() == BeaverSitesPayload.NEEDS_RESTORATION) return "river condition";
        String reason = site.reason().toLowerCase(java.util.Locale.ROOT);
        if (reason.contains("protect") || reason.contains("player build")) return "protected structures";
        if (reason.contains("colony") || reason.contains("population")) return "existing colonies or capacity";
        if (reason.contains("entrance")) return "arrival entrance";
        if (reason.contains("lodge") || reason.contains("approach")) return "lodge or access terrain";
        if (reason.contains("dam")) return "dam alignment";
        return "pool or bank terrain";
    }

    private static long column(BlockPos p) {
        return ChunkPos.toLong(p.getX(), p.getZ());
    }

    /** Stable across observation timestamps and list order; changing the chosen physical reach invalidates it. */
    public static long scopeFingerprint(RiverSection section, int range) {
        long sum = 0, xor = 0;
        for (var water : section.water()) {
            long value = water.pos().asLong();
            value ^= value >>> 33;
            value *= 0xff51afd7ed558ccdL;
            value ^= value >>> 33;
            value *= 0xc4ceb9fe1a85ec53L;
            value ^= value >>> 33;
            sum += value;
            xor ^= Long.rotateLeft(value, (int) (value & 63));
        }
        return sum
                ^ Long.rotateLeft(xor, 17)
                ^ section.seed().asLong()
                ^ ((long) section.water().size() << 32)
                ^ range;
    }
}
