// Frozen released 1.10.0 planner, renamed only, for authentic saved-colony migration fixtures.
// Original SHA-256: fdc978d546fa4100f0d197c8e9b41a687b9b8835bbcd6337d3f20120c704c401
package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import java.util.*;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/** Incremental terrain-following settlement planning with finite water-level and footprint alternatives. */
final class LegacyBeaverPondPlanner110 {
    static final int RADIUS = 48;
    private static final int NO_ACCESS = Integer.MIN_VALUE;
    private static final int MAX_LODGE_RISE = 6, MAX_BANK_DEPTH = 10, MAX_BOUNDARY = 4096;
    private static final int MAX_PLATFORM_FILL = 6,
            MAX_SOIL_CUT = 4,
            MAX_APPROACH_LENGTH = 16,
            MAX_ADAPTIVE_ATTEMPTS = 12,
            MAX_LOCAL_EARTHWORK = 512;
    private static final int MAX_ROUTE_STEPS = 384;
    /** Smaller, lower pools are preferred; the old broad shape is only a final alternative. */
    private static final List<Profile> PROFILES = List.of(
            new Profile(1, 20, 3, true), new Profile(1, 30, 4, true),
            new Profile(0, 18, 2, true), new Profile(0, 30, 3, true),
            new Profile(2, 24, 4, true), new Profile(2, 38, 18, false));

    private record Profile(int rise, int length, int margin, boolean followsTerrain) {}

    private int profileIndex;
    private boolean terminalFailure;
    private final Map<Long, Integer> riverDistance = new LinkedHashMap<>(), shoreDistance = new HashMap<>();
    private List<Long> riverColumns, contourColumns;
    private final Set<Long> accessColumns = new HashSet<>();
    private @Nullable Long poolSeed;

    private final ServerWorld world;
    private final BeaverEngineeringState.Colony colony;
    private final @Nullable BlockPos proposedForage;
    private final Map<Long, Column> columns = new HashMap<>();
    private final Map<Long, Integer> futureGround = new HashMap<>();
    private final LinkedHashMap<Long, BeaverEngineering.WorkTarget> jobs = new LinkedHashMap<>();
    // Excavation can precede a later bank or lodge block at the same position.
    private final LinkedHashMap<Long, BeaverEngineering.WorkTarget> excavations = new LinkedHashMap<>();
    private final List<BeaverEngineering.WorkTarget> adaptivePreparation = new ArrayList<>();
    private final Set<Long> reservedDamColumns = new HashSet<>();
    private final Set<Long> plannedDam = new LinkedHashSet<>(), plannedBoundary = new LinkedHashSet<>();
    private final List<Long> fill = new ArrayList<>();
    private final Set<Long> wetColumns = new LinkedHashSet<>();
    private final ArrayDeque<Long> frontier = new ArrayDeque<>();
    private final Set<Long> visited = new HashSet<>();
    private final List<Long> coordinateOrder = new ArrayList<>();
    private final Map<Long, Integer> dryAccess = new HashMap<>(), filledAccess = new HashMap<>();
    private final Map<Long, Long> dryParents = new HashMap<>(), filledParents = new HashMap<>();
    private final Map<Long, Integer> dryHeights = new HashMap<>(), filledHeights = new HashMap<>();
    private final List<LodgeSite> lodgeSites = new ArrayList<>();
    private final Set<LodgeSite> seenLodgeSites = new HashSet<>();
    private List<Long> shoreColumns;
    private Long accessStart;
    private boolean checkingFilledAccess;
    private boolean adaptivePass;
    private boolean proposedEarthwork;
    private int adaptiveAttempts;
    private @Nullable AdaptiveSnapshot adaptiveSnapshot;
    private @Nullable LodgeSite pendingLodge;
    private @Nullable BlockPos waitingForTerrain, selectedLodge;
    private int poolChecked;
    private int cursor, stage;
    private boolean done, failed;
    private String reason = "";
    private final int halfWidth;

    LegacyBeaverPondPlanner110(ServerWorld world, BeaverEngineeringState.Colony colony) {
        this(world, colony, null);
    }
    /** A preview treats the future cache as the same protected column as a real placed cache. */
    LegacyBeaverPondPlanner110(
            ServerWorld world, BeaverEngineeringState.Colony colony, @Nullable BlockPos proposedForage) {
        this.world = world;
        this.colony = colony;
        this.proposedForage = proposedForage == null ? null : proposedForage.toImmutable();
        // Older versions saved partial survey markers before their transient plan existed.
        // Only an untouched pending survey can discard those markers; construction history
        // and every committed project remain the engineering manager's responsibility.
        if (colony.phase == BeaverEngineeringState.Phase.PLANNING
                && !colony.engineeringStarted
                && colony.workIndex == 0
                && colony.fillIndex == 0
                && colony.accessCleared == 0
                && colony.work.isEmpty()
                && colony.fill.isEmpty()
                && colony.addedWater.isEmpty()) {
            boolean changed =
                    !colony.dam.isEmpty() || !colony.boundary.isEmpty() || !colony.lodge.equals(colony.anchor);
            colony.dam.clear();
            colony.boundary.clear();
            colony.lodge = colony.anchor;
            colony.boundaryIndex = 0;
            if (changed) BeaverEngineering.state(world).markDirty();
        }
        int ew = waterWidth(Direction.EAST), ns = waterWidth(Direction.NORTH);
        if (!colony.directionChosen) colony.upstream = ew <= ns ? Direction.NORTH : Direction.EAST;
        halfWidth = Math.clamp(
                ((colony.upstream.getAxis() == Direction.Axis.Z ? ew : ns) + 1) / 2,
                1,
                (BeaverEngineering.MAX_DAM_SPAN - 1) / 2);
        for (int x = -RADIUS; x <= RADIUS; x++)
            for (int z = -RADIUS; z <= RADIUS; z++)
                if (x * x + z * z <= RADIUS * RADIUS)
                    coordinateOrder.add(key(colony.anchor.getX() + x, colony.anchor.getZ() + z));
        coordinateOrder.sort(Comparator.comparingLong(this::distanceFromAnchor));
        colony.surfaceY = colony.anchor.getY() + profile().rise;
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

    int attemptCount() {
        return profileIndex + 1;
    }

    String profileDescription() {
        return profile().length + "-block connected reach, " + profile().rise + "-block water rise";
    }

    private Profile profile() {
        return PROFILES.get(profileIndex);
    }

    @Nullable
    BlockPos waitingForTerrain() {
        return waitingForTerrain;
    }

    String progressNotice() {
        if (done) return failed ? reason : colony.notice;
        String progress =
                switch (stage) {
                    case 0 -> "1/8 Terrain: " + cursor + "/" + coordinateOrder.size() + " columns";
                    case 1 -> "2/8 Bank contours: " + cursor + "/"
                            + (contourColumns == null ? 0 : contourColumns.size()) + " columns";
                    case 9 -> "2/8 Following the river: " + riverDistance.size() + " connected columns";
                    case 10 -> "2/8 Shaping natural shorelines: " + cursor + "/"
                            + (riverColumns == null ? 0 : riverColumns.size());
                    case 8 -> "3/8 Supporting pool edges: " + cursor + "/" + wetColumns.size() + " columns";
                    case 2 -> "3/8 Connected pool: " + poolChecked + " checked, " + frontier.size() + " pending";
                    case 3 -> (checkingFilledAccess ? "5/8 Access after filling: " : "4/8 Access before filling: ")
                            + ((checkingFilledAccess ? filledAccess : dryAccess).size() - frontier.size())
                            + " checked, " + frontier.size() + " pending";
                    case 4 -> "6/8 Shoreline: " + cursor + "/" + (shoreColumns == null ? 0 : shoreColumns.size())
                            + " pool columns";
                    case 5 -> "7/8 " + (adaptivePass ? "Bank engineering: " : "Dry lodge sites: ") + cursor + "/"
                            + lodgeSites.size() + " candidates";
                    case 7 -> "3/8 Engineered pool: " + visited.size() + "/" + wetColumns.size() + " connected columns";
                    default -> "8/8 Containment: " + cursor + "/" + wetColumns.size() + " columns";
                };
        if (profileIndex > 0)
            progress = "Pool option " + (profileIndex + 1) + "/" + PROFILES.size() + " (" + profileDescription()
                    + ") · " + progress;
        if (adaptiveSnapshot != null)
            progress = "Lodge option " + adaptiveAttempts + "/" + MAX_ADAPTIVE_ATTEMPTS + " · " + progress;
        return waitingForTerrain == null
                ? progress
                : progress + "; waiting for terrain at X " + waitingForTerrain.getX() + ", Z "
                        + waitingForTerrain.getZ();
    }

    int step(int budget) {
        if (budget > 0 && !done) waitingForTerrain = null;
        int used = 0;
        while (!done && used < budget) {
            if (stage == 0) {
                if (cursor >= coordinateOrder.size()) {
                    beginFootprint();
                    continue;
                }
                long k = coordinateOrder.get(cursor);
                int x = x(k), z = z(k);
                BlockPos at = new BlockPos(x, colony.anchor.getY(), z);
                // Unknown outer terrain cannot condemn a fully loaded compact plan. Actual
                // pool, retaining faces, approach and every queued edit must still be known.
                if (BeaverEngineering.loaded(world, at)) columns.put(k, sample(x, z));
                cursor++;
                used++;
            } else if (stage == 9) {
                Long k = frontier.poll();
                if (k == null) {
                    riverColumns = new ArrayList<>(riverDistance.keySet());
                    cursor = 0;
                    stage = 10;
                    continue;
                }
                used++;
                int distance = riverDistance.get(k);
                if (distance >= profile().length) continue;
                Column from = columns.get(k);
                for (Direction d : Direction.Type.HORIZONTAL) {
                    long next = key(x(k) + d.getOffsetX(), z(k) + d.getOffsetZ());
                    Column to = columns.get(next);
                    if (riverDistance.containsKey(next)
                            || to == null
                            || !to.wasWater
                            || to.protectedColumn
                            || along(x(next), z(next)) < 2
                            || distanceFromAnchor(next) > 42L * 42
                            || Math.abs(to.waterTop - from.waterTop) > 2) continue;
                    riverDistance.put(next, distance + 1);
                    frontier.add(next);
                }
            } else if (stage == 10) {
                if (cursor >= riverColumns.size()) {
                    contourColumns = coordinateOrder.stream()
                            .filter(shoreDistance::containsKey)
                            .toList();
                    cursor = 0;
                    frontier.clear();
                    visited.clear();
                    stage = 1;
                    continue;
                }
                long k = riverColumns.get(cursor++);
                used++;
                int radius = profile().margin + 12;
                for (int dx = -radius; dx <= radius; dx++)
                    for (int dz = -radius; dz <= radius; dz++) {
                        int distance = Math.max(Math.abs(dx), Math.abs(dz));
                        long next = key(x(k) + dx, z(k) + dz);
                        if (!columns.containsKey(next) || distanceFromAnchor(next) > RADIUS * RADIUS) continue;
                        // A local approach may go around vegetation or climb a nearby bank,
                        // but an unrelated corner of the 48-block disk is not part of this
                        // compact colony's access problem. The margin includes every lodge
                        // setback plus room to approach its entrance from either bank.
                        accessColumns.add(next);
                        if (distance <= profile().margin + 4
                                && distanceFromAnchor(next) <= 46L * 46
                                && along(x(next), z(next)) >= 2) shoreDistance.merge(next, distance, Math::min);
                    }
            } else if (stage == 1) {
                if (cursor >= contourColumns.size()) {
                    if (!planDam()) {
                        if (!done) break;
                        continue;
                    }
                    BlockPos start = colony.anchor.offset(colony.upstream, 4);
                    long k = poolSeed == null ? key(start.getX(), start.getZ()) : poolSeed;
                    frontier.add(k);
                    visited.add(k);
                    stage = 2;
                    continue;
                }
                long k = contourColumns.get(cursor);
                Column col = columns.get(k);
                if (col == null) {
                    cursor++;
                    used++;
                    continue;
                }
                if (!terrainReady(k)) break;
                cursor++;
                used++;
                int ground = col.ground;
                futureGround.put(k, ground);
                double edge = edge(x(k), z(k));
                int t = along(x(k), z(k)), s = across(x(k), z(k));
                boolean shoulder = profile().followsTerrain
                        ? shoreDistance.getOrDefault(k, Integer.MAX_VALUE) > profile().margin
                                && shoreDistance.getOrDefault(k, Integer.MAX_VALUE) <= profile().margin + 4
                        : edge >= -8 && edge <= 5;
                if (shoulder
                        && !(t >= -2 && t <= 1 && Math.abs(s) <= halfWidth)
                        && col.grounded
                        && ground < colony.surfaceY
                        && !col.protectedColumn
                        && ground >= colony.anchor.getY() - MAX_BANK_DEPTH) {
                    int crest = profile().followsTerrain
                            ? colony.surfaceY + 1 - (shoreDistance.get(k) - profile().margin - 1) / 2
                            : colony.surfaceY + 1 - (int) Math.floor(Math.abs(edge) / 2.0);
                    if (col.wasWater) crest = Math.min(crest, colony.surfaceY);
                    if (crest > ground) buildRetainingColumn(k, ground + 1, crest);
                }
            } else if (stage == 2) {
                Long k = frontier.peek();
                if (k == null) {
                    if (accessStart != null && !terrainReady(accessStart)) break;
                    boundaryColumns = new ArrayList<>(wetColumns);
                    cursor = 0;
                    stage = 8;
                    continue;
                }
                if (columns.containsKey(k) && !terrainReady(k)) break;
                frontier.poll();
                used++;
                poolChecked++;
                int x = x(k), z = z(k);
                Column col = columns.get(k);
                if (col == null
                        || !insideFootprint(x, z)
                        || futureGround.getOrDefault(k, col.ground) >= colony.surfaceY) continue;
                if (col.protectedColumn) {
                    fail("A player build intersects the proposed pool; choose another river bank");
                    continue;
                }
                if (!col.grounded) {
                    fail(
                            "The bed beneath this proposed pool lies below the supported surveying depth; trying a smaller pool");
                    continue;
                }
                if (col.ground < colony.anchor.getY() - MAX_BANK_DEPTH && !col.wasWater) {
                    fail("A deep dry hollow cannot support this pool; trying a smaller outline");
                    continue;
                }
                wetColumns.add(k);
                // Start on the original river, rather than assuming that the eventual raised water
                // already exists while the workers are trying to reach their construction site.
                if (col.waterTop > futureGround.getOrDefault(k, col.ground)
                        && navigationY(k, false) != NO_ACCESS
                        && (accessStart == null || distanceFromAnchor(k) < distanceFromAnchor(accessStart)))
                    accessStart = k;
                for (int y = Math.max(col.ground + 1, colony.anchor.getY() - MAX_BANK_DEPTH);
                        y <= colony.surfaceY;
                        y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState current = currentState(p);
                    if (current.getFluidState().isIn(FluidTags.WATER)) continue;
                    if (replaceable(current) && !jobs.containsKey(p.asLong())) fill.add(p.asLong());
                }
                if (fill.size() > BeaverEngineeringState.MAX_POOL) {
                    fail("The basin exceeds the colony's bounded working capacity");
                    continue;
                }
                for (Direction d : Direction.Type.HORIZONTAL) {
                    long next = key(x + d.getOffsetX(), z + d.getOffsetZ());
                    if (visited.add(next)) frontier.add(next);
                }
            } else if (stage == 8) {
                if (cursor >= boundaryColumns.size()) {
                    dryHeights.clear();
                    filledHeights.clear();
                    cursor = 0;
                    boundaryColumns = null;
                    beginAccessSurvey(false);
                    stage = 3;
                    continue;
                }
                long k = boundaryColumns.get(cursor);
                if (!knownNeighborhoodReady(x(k), z(k), 1)) break;
                cursor++;
                used++;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    long next = key(x(k) + d.getOffsetX(), z(k) + d.getOffsetZ());
                    if (wetColumns.contains(next)) continue;
                    if (!ensureRetainingFace(k, next)) break;
                }
            } else if (stage == 3) {
                Long k = frontier.peek();
                if (k == null) {
                    if (!checkingFilledAccess) {
                        if (accessStart != null && !terrainReady(accessStart)) break;
                        beginAccessSurvey(true);
                        continue;
                    }
                    if (adaptiveSnapshot != null) {
                        if (!lodgeAccessible(pendingLodge, selectedLodge)) {
                            fail("The proposed earthworks do not leave a usable lodge approach");
                            continue;
                        }
                        boundaryColumns = null;
                        plannedBoundary.clear();
                        cursor = 0;
                        stage = 6;
                        continue;
                    }
                    shoreColumns = new ArrayList<>(wetColumns);
                    cursor = 0;
                    stage = 4;
                    continue;
                }
                if (!knownNeighborhoodReady(x(k), z(k), 1)) break;
                frontier.poll();
                used++;
                extendAccessSurvey(k);
            } else if (stage == 4) {
                if (cursor >= shoreColumns.size()) {
                    BlockPos preferred = colony.anchor.offset(colony.upstream, 12);
                    lodgeSites.sort(Comparator.comparingLong(site -> squaredHorizontal(site.x, site.z, preferred)));
                    cursor = 0;
                    stage = 5;
                    continue;
                }
                long k = shoreColumns.get(cursor++);
                used++;
                // A setback gives the dry chamber room behind a bank, while its entrance faces
                // the actual connected pool. This also searches natural bends and islands.
                for (Direction out : Direction.Type.HORIZONTAL) {
                    if (wetColumns.contains(key(x(k) + out.getOffsetX(), z(k) + out.getOffsetZ()))) continue;
                    for (int setback = 2; setback <= 8; setback++) {
                        LodgeSite site = new LodgeSite(
                                x(k) + out.getOffsetX() * setback,
                                z(k) + out.getOffsetZ() * setback,
                                out.getOpposite());
                        if (along(site.x, site.z) >= 2
                                && columns.containsKey(key(site.x, site.z))
                                && seenLodgeSites.add(site)) lodgeSites.add(site);
                    }
                }
            } else if (stage == 5) {
                if (cursor >= lodgeSites.size()) {
                    if (!adaptivePass) {
                        adaptivePass = true;
                        cursor = 0;
                        continue;
                    }
                    fail(
                            "This pool has no supported lodge approach within four blocks of soil cutting, six of fill and a sixteen-block approach");
                    continue;
                }
                LodgeSite site = lodgeSites.get(cursor);
                if (!knownNeighborhoodReady(site.x, site.z, 1)) break;
                used++;
                cursor++;
                if (!adaptivePass) {
                    if (planLodge(site)) {
                        stage = 6;
                        cursor = 0;
                    }
                } else {
                    proposedEarthwork = false;
                    planAdaptiveLodge(site);
                    // Rejected geometry is only a few bounded column/map checks. Keep
                    // processing those within the caller's ordinary budget; reserve the
                    // deliberate per-step yield for an actual local grading proposal.
                    if (proposedEarthwork || adaptiveSnapshot != null) break;
                }
            } else if (stage == 7) {
                Long k = frontier.poll();
                if (k == null) {
                    if (visited.size() != wetColumns.size()) {
                        fail("The lodge platform would disconnect part of the proposed pool");
                        continue;
                    }
                    beginAccessSurvey(false);
                    stage = 3;
                    continue;
                }
                used++;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    long next = key(x(k) + d.getOffsetX(), z(k) + d.getOffsetZ());
                    if (wetColumns.contains(next) && visited.add(next)) frontier.add(next);
                }
            } else {
                if (cursor >= wetColumns.size()) {
                    finish();
                    continue;
                }
                // Iteration is assembled once; no all-cell scan per work tick.
                if (boundaryColumns == null) boundaryColumns = new ArrayList<>(wetColumns);
                long k = boundaryColumns.get(cursor);
                if (!knownNeighborhoodReady(x(k), z(k), 1)) break;
                cursor++;
                used++;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    int nx = x(k) + d.getOffsetX(), nz = z(k) + d.getOffsetZ();
                    long next = key(nx, nz);
                    if (wetColumns.contains(next)) continue;
                    if (groundFor(next) < colony.surfaceY) {
                        fail("The proposed water would escape beyond the graded banks");
                        reason += " at " + nx + "," + nz + "; ground=" + groundFor(next) + ", surface="
                                + colony.surfaceY + ", edge=" + edge(nx, nz) + ", along=" + along(nx, nz) + ", across="
                                + across(nx, nz);
                        break;
                    }
                    Column wet = columns.get(k);
                    for (int y = Math.max(
                                    futureGround.getOrDefault(k, wet.ground) + 1,
                                    colony.anchor.getY() - MAX_BANK_DEPTH);
                            y <= colony.surfaceY;
                            y++) {
                        BlockPos waterPos = new BlockPos(x(k), y, z(k));
                        var innerWork = jobs.get(waterPos.asLong());
                        BlockState inside = plannedState(waterPos);
                        if (innerWork != null && !inside.getFluidState().isIn(FluidTags.WATER) && !replaceable(inside))
                            continue;
                        if (!inside.getFluidState().isIn(FluidTags.WATER) && !replaceable(inside)) continue;
                        BlockPos face = new BlockPos(nx, y, nz);
                        BlockState retaining = plannedState(face);
                        if (!retaining.isSolidBlock(world, face) && !retaining.isOf(BeaverStructures.DAM)) {
                            fail("An opening beneath the retaining bank would let water escape");
                            reason += " at " + face;
                            break;
                        }
                        // Track every wetted row, so a later tunnel below an intact crest is a breach.
                        plannedBoundary.add(face.asLong());
                        if (plannedBoundary.size() > MAX_BOUNDARY) {
                            fail("The basin boundary is too fragmented for one colony");
                            break;
                        }
                    }
                    if (failed) break;
                }
            }
        }
        if (done && failed && adaptiveSnapshot != null) restoreAdaptiveCandidate();
        while (done && failed && !terminalFailure && profileIndex + 1 < PROFILES.size()) nextProfile();
        if (!done) colony.notice = progressNotice();
        return used;
    }

    private List<Long> boundaryColumns;

    private void beginFootprint() {
        cursor = 0;
        frontier.clear();
        visited.clear();
        if (!profile().followsTerrain) {
            poolSeed = null;
            contourColumns = coordinateOrder;
            stage = 1;
            return;
        }
        // Start from a real channel cell, even where the river bends immediately above the dam.
        long best = 0;
        long bestScore = Long.MAX_VALUE;
        for (var entry : columns.entrySet()) {
            long k = entry.getKey();
            Column col = entry.getValue();
            int t = along(x(k), z(k));
            if (!col.wasWater
                    || col.protectedColumn
                    || t < 2
                    || t > 8
                    || distanceFromAnchor(k) > 12L * 12
                    || col.waterTop < colony.anchor.getY() - 2
                    || col.waterTop > colony.anchor.getY() + 2) continue;
            long score = distanceFromAnchor(k) + Math.abs(t - 4);
            if (score < bestScore || score == bestScore && k < best) {
                bestScore = score;
                best = k;
            }
        }
        if (bestScore == Long.MAX_VALUE) {
            fail("No connected original-water approach reaches this dam position");
            return;
        }
        poolSeed = best;
        riverDistance.put(best, 0);
        frontier.add(best);
        stage = 9;
    }

    private boolean insideFootprint(int x, int z) {
        if (profile().followsTerrain)
            return along(x, z) >= 2 && shoreDistance.getOrDefault(key(x, z), Integer.MAX_VALUE) <= profile().margin;
        return along(x, z) >= 1 && edge(x, z) >= -.5;
    }

    private void nextProfile() {
        profileIndex++;
        futureGround.clear();
        jobs.clear();
        excavations.clear();
        adaptivePreparation.clear();
        reservedDamColumns.clear();
        plannedDam.clear();
        plannedBoundary.clear();
        fill.clear();
        wetColumns.clear();
        frontier.clear();
        visited.clear();
        dryAccess.clear();
        filledAccess.clear();
        dryParents.clear();
        filledParents.clear();
        dryHeights.clear();
        filledHeights.clear();
        lodgeSites.clear();
        seenLodgeSites.clear();
        riverDistance.clear();
        shoreDistance.clear();
        accessColumns.clear();
        riverColumns = null;
        contourColumns = null;
        shoreColumns = null;
        boundaryColumns = null;
        accessStart = null;
        poolSeed = null;
        selectedLodge = null;
        pendingLodge = null;
        checkingFilledAccess = false;
        adaptivePass = false;
        adaptiveAttempts = 0;
        adaptiveSnapshot = null;
        poolChecked = 0;
        cursor = 0;
        failed = false;
        done = false;
        reason = "";
        waitingForTerrain = null;
        colony.phase = BeaverEngineeringState.Phase.PLANNING;
        colony.surfaceY = colony.anchor.getY() + profile().rise;
        beginFootprint();
    }

    private Column sample(int x, int z) {
        int base = colony.anchor.getY(), ground = base - 13, waterTop = base - 13;
        boolean protection = false, water = false, grounded = false;
        // Inspect genuine deep footings. A missing bed is explicitly unknown and can
        // never masquerade as a measured solid foundation at an arbitrary fallback Y.
        for (int y = Math.min(world.getTopY() - 1, base + 12); y >= Math.max(world.getBottomY(), base - 12); y--) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState state = currentState(p);
            if (y >= base - 2 && (p.equals(proposedForage) || BeaverEngineering.knownPlayerBuild(world, p)))
                protection = true;
            if (state.getFluidState().isIn(FluidTags.WATER)) {
                water = true;
                waterTop = Math.max(waterTop, y);
            }
            if (!grounded
                    && state.isSolidBlock(world, p)
                    && !state.isIn(BlockTags.LOGS)
                    && !state.isIn(BlockTags.LEAVES)) {
                ground = y;
                grounded = true;
            }
        }
        return new Column(ground, protection, water, waterTop, grounded);
    }
    /** Queue a supported, layered retaining column; never mutate the world during planning. */
    private boolean buildRetainingColumn(long k, int from, int crest) {
        Column col = columns.get(k);
        if (col == null
                || !col.grounded
                || col.protectedColumn
                || crest < from
                || from < colony.anchor.getY() - MAX_BANK_DEPTH) return false;
        BlockPos support = new BlockPos(x(k), from - 1, z(k));
        BlockState supportState = plannedState(support);
        if (!supportState.isSolidBlock(world, support) && !supportState.isOf(BeaverStructures.DAM)) return false;
        List<BeaverEngineering.WorkTarget> proposed = new ArrayList<>();
        for (int y = from; y <= crest; y++) {
            BlockPos p = new BlockPos(x(k), y, z(k));
            BlockState old = plannedState(p);
            if (old.isSolidBlock(world, p) || old.isOf(BeaverStructures.DAM)) continue;
            if (!replaceable(old) || !editable(p)) return false;
            boolean wet = currentState(p).getFluidState().isIn(FluidTags.WATER);
            var state = wet
                    ? BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.WATERLOGGED, true)
                    : Blocks.MUD.getDefaultState();
            proposed.add(new BeaverEngineering.WorkTarget(
                    p, wet ? BeaverEngineering.WorkKind.DAM : BeaverEngineering.WorkKind.BANK, state));
        }
        for (var job : proposed) {
            add(job.pos(), job.kind(), job.state());
            if (job.state().isOf(BeaverStructures.DAM)) plannedDam.add(job.pos().asLong());
        }
        futureGround.put(k, Math.max(futureGround.getOrDefault(k, col.ground), crest));
        return true;
    }

    private boolean ensureRetainingFace(long inside, long outside) {
        Column inner = columns.get(inside), outer = columns.get(outside);
        if (outer == null) {
            waitingForTerrain = new BlockPos(x(outside), colony.anchor.getY(), z(outside));
            fail("The chosen pool edge needs nearby terrain loaded; a smaller option will be tried");
            return false;
        }
        int low = Math.max(futureGround.getOrDefault(inside, inner.ground) + 1, colony.anchor.getY() - MAX_BANK_DEPTH);
        int firstHole = Integer.MAX_VALUE;
        for (int y = low; y <= colony.surfaceY; y++) {
            BlockPos waterPos = new BlockPos(x(inside), y, z(inside));
            BlockState wet = plannedState(waterPos);
            if (!wet.getFluidState().isIn(FluidTags.WATER) && !replaceable(wet)) continue;
            BlockPos face = new BlockPos(x(outside), y, z(outside));
            BlockState retaining = plannedState(face);
            if (!retaining.isSolidBlock(world, face) && !retaining.isOf(BeaverStructures.DAM))
                firstHole = Math.min(firstHole, y);
        }
        if (firstHole == Integer.MAX_VALUE && futureGround.getOrDefault(outside, outer.ground) >= colony.surfaceY)
            return true;
        if (outer.protectedColumn) {
            fail("A protected build prevents a contained pool at this outline");
            return false;
        }
        if (firstHole == Integer.MAX_VALUE) firstHole = Math.max(outer.ground + 1, low);
        int support = firstHole - 1;
        while (support >= colony.anchor.getY() - MAX_BANK_DEPTH) {
            BlockPos p = new BlockPos(x(outside), support, z(outside));
            BlockState state = plannedState(p);
            if (state.isSolidBlock(world, p) || state.isOf(BeaverStructures.DAM)) break;
            if (!replaceable(state) || !editable(p)) {
                support = colony.anchor.getY() - MAX_BANK_DEPTH - 1;
                break;
            }
            support--;
        }
        if (support < colony.anchor.getY() - MAX_BANK_DEPTH
                || !buildRetainingColumn(outside, support + 1, colony.surfaceY)) {
            fail(
                    "This pool edge cannot acquire a supported retaining footing; trying another water level or footprint");
            return false;
        }
        // The central seal gains stepped shoulders instead of becoming a one-block-wide wall.
        int dx = Integer.signum(x(outside) - x(inside)), dz = Integer.signum(z(outside) - z(inside));
        for (int distance = 1; distance <= 4; distance++)
            for (int side = -1; side <= 1; side++) {
                long k = key(x(outside) + dx * distance - dz * side, z(outside) + dz * distance + dx * side);
                Column col = columns.get(k);
                if (col == null
                        || !col.grounded
                        || col.protectedColumn
                        || wetColumns.contains(k)
                        || distanceFromAnchor(k) > 47L * 47) continue;
                int crest = colony.surfaceY - (distance - 1) / 2;
                if (col.wasWater) crest = Math.min(crest, colony.surfaceY);
                if (col.ground < crest && col.ground >= colony.anchor.getY() - MAX_BANK_DEPTH)
                    buildRetainingColumn(k, col.ground + 1, crest);
            }
        return true;
    }

    private boolean planDam() {
        // Three layers across the channel; the lowest layer remains a real, swimmable water passage.
        Direction cross = colony.upstream.rotateYClockwise();
        for (int s = -halfWidth; s <= halfWidth; s++)
            for (int t = -1; t <= 1; t++)
                if (!terrainReady(colony.anchor.offset(cross, s).offset(colony.upstream, t))) return false;
        for (int s = -halfWidth; s <= halfWidth; s++)
            for (int t = -1; t <= 1; t++) {
                BlockPos base = colony.anchor.offset(cross, s).offset(colony.upstream, t);
                Column col = columns.get(key(base.getX(), base.getZ()));
                if (col == null) {
                    fail("The proposed dam extends beyond the surveyed river bank");
                    return false;
                }
                if (col.protectedColumn) {
                    terminalFailure = true;
                    fail("A protected build crosses the proposed dam; choose another river section");
                    return false;
                }
                if (!col.grounded || col.ground < colony.anchor.getY() - MAX_BANK_DEPTH) {
                    fail("The dam needs a solid footing within ten blocks below its water entrance");
                    return false;
                }
                int floor = col.ground + 1;
                for (int y = floor; y <= colony.surfaceY; y++) {
                    BlockPos p = new BlockPos(base.getX(), y, base.getZ());
                    boolean wet =
                            y <= colony.anchor.getY() && world.getFluidState(p).isIn(FluidTags.WATER);
                    BlockState state = BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.WATERLOGGED, wet);
                    if (!replaceable(currentState(p))) continue;
                    if (!editable(p)) {
                        terminalFailure = true;
                        fail("A protected build or world boundary crosses the proposed dam");
                        return false;
                    }
                    add(p, BeaverEngineering.WorkKind.DAM, state);
                    plannedDam.add(p.asLong());
                }
                futureGround.put(key(base.getX(), base.getZ()), Math.max(col.ground, colony.surfaceY));
            }
        return true;
    }

    private void beginAccessSurvey(boolean filled) {
        checkingFilledAccess = filled;
        frontier.clear();
        if (accessStart == null) {
            fail("The proposed pool has no accessible connection to the original river");
            return;
        }
        int height = navigationY(accessStart, filled);
        if (height == NO_ACCESS) {
            fail("The river approach to the proposed lodge area is obstructed");
            return;
        }
        (filled ? filledAccess : dryAccess).put(accessStart, height);
        (filled ? filledParents : dryParents).put(accessStart, accessStart);
        frontier.add(accessStart);
    }

    private void extendAccessSurvey(long k) {
        Map<Long, Integer> reachable = checkingFilledAccess ? filledAccess : dryAccess;
        Map<Long, Long> parents = checkingFilledAccess ? filledParents : dryParents;
        int fromY = reachable.get(k);
        for (Direction d : Direction.Type.HORIZONTAL) {
            long next = key(x(k) + d.getOffsetX(), z(k) + d.getOffsetZ());
            if (reachable.containsKey(next)) continue;
            int toY = navigationY(next, checkingFilledAccess);
            // Real workers climb one-block banks. A dry shelf several blocks above the water
            // is not a usable entrance merely because it has enough space for the model.
            if (toY == NO_ACCESS || Math.abs(toY - fromY) > 1) continue;
            reachable.put(next, toY);
            parents.put(next, k);
            frontier.add(next);
        }
    }

    private int navigationY(long k, boolean filled) {
        Map<Long, Integer> heights = filled ? filledHeights : dryHeights;
        Integer cached = heights.get(k);
        if (cached != null) return cached;
        Column col = columns.get(k);
        int height = NO_ACCESS;
        if (col != null && !col.protectedColumn && (!profile().followsTerrain || accessColumns.contains(k))) {
            int ground = futureGround.getOrDefault(k, col.ground);
            int feet = Math.max(ground + 1, filled && wetColumns.contains(k) ? colony.surfaceY : col.waterTop);
            if (col.grounded && ground >= colony.anchor.getY() - 12 && feet <= colony.surfaceY + MAX_LODGE_RISE + 2) {
                BlockPos pos = new BlockPos(x(k), feet, z(k));
                BlockState body = plannedState(pos);
                if (BeaverEngineering.loaded(world, pos)
                        && world.getWorldBorder().contains(pos)
                        && (body.getFluidState().isEmpty()
                                || body.getFluidState().isIn(FluidTags.WATER))
                        && body.getCollisionShape(world, pos).isEmpty()) height = feet;
            }
        }
        heights.put(k, height);
        return height;
    }

    private boolean planLodge(LodgeSite site) {
        int floor = colony.surfaceY;
        // Choose the height of this bank, including already planned earthworks. Never flatten
        // a natural hillside or put the chamber inside it to meet a fixed world Y coordinate.
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                long k = key(site.x + dx, site.z + dz);
                Column col = columns.get(k);
                if (col == null || col.protectedColumn || wetColumns.contains(k) || reservedDamColumns.contains(k))
                    return false;
                int ground = futureGround.getOrDefault(k, col.ground);
                if (ground < colony.surfaceY || ground > colony.surfaceY + MAX_LODGE_RISE) return false;
                floor = Math.max(floor, ground);
            }
        BlockPos center = new BlockPos(site.x, floor + 1, site.z);
        BlockPos approach = center.offset(site.entrance, 2);
        long approachKey = key(approach.getX(), approach.getZ());
        Integer before = dryAccess.get(approachKey), after = filledAccess.get(approachKey);
        if (before == null
                || after == null
                || Math.abs(before - center.getY()) > 1
                || Math.abs(after - center.getY()) > 1
                || !approachAvoidsFootprint(approachKey, dryParents, site)
                || !approachAvoidsFootprint(approachKey, filledParents, site)) return false;

        List<BeaverEngineering.WorkTarget> lodgeWork = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                long k = key(site.x + dx, site.z + dz);
                Column col = columns.get(k);
                int ground = futureGround.getOrDefault(k, col.ground);
                // A small supported platform follows the bank; it must not become a narrow tower.
                if (floor - ground > MAX_PLATFORM_FILL) return false;
                BlockPos support = new BlockPos(site.x + dx, ground, site.z + dz);
                if (!plannedState(support).isSolidBlock(world, support)) return false;
                for (int y = ground + 1; y <= floor; y++) {
                    BlockPos pos = new BlockPos(site.x + dx, y, site.z + dz);
                    BlockState old = plannedState(pos);
                    if (!replaceable(old)
                            || old.isIn(BlockTags.LOGS)
                            || old.hasBlockEntity()
                            || !BeaverEngineering.permitted(world, pos, colony.id)) return false;
                    lodgeWork.add(new BeaverEngineering.WorkTarget(
                            pos, BeaverEngineering.WorkKind.BANK, Blocks.MUD.getDefaultState()));
                }
                // The lodge's roof extends into the next block. Tall grass is safe to clear; a
                // trunk, solid overhang, water, block entity or protected placement is not.
                // Dry canopy leaves are ordinary light clearance, like tall grass.
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos pos = center.add(dx, dy, dz);
                    BlockState old = plannedState(pos);
                    if (!clearableLodgeVegetation(old) || !BeaverEngineering.permitted(world, pos, colony.id))
                        return false;
                    if (!old.isAir())
                        lodgeWork.add(new BeaverEngineering.WorkTarget(
                                pos, BeaverEngineering.WorkKind.BANK, Blocks.AIR.getDefaultState()));
                }
            }
        for (var job : lodgeWork) add(job.pos(), job.kind(), job.state());
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) futureGround.put(key(site.x + dx, site.z + dz), floor);
        selectedLodge = center;
        add(
                center,
                BeaverEngineering.WorkKind.LODGE,
                BeaverStructures.LODGE.getDefaultState().with(BeaverLodgeBlock.FACING, site.entrance));
        // The lodge model supplies its timber mound; separate full-height dam cubes
        // behind the chamber would turn its tapered skirt into a straight rear wall.
        return true;
    }
    /** Cheap eligibility failures share the budget; real local grading yields this caller step. */
    private boolean planAdaptiveLodge(LodgeSite site) {
        if (adaptiveAttempts >= MAX_ADAPTIVE_ATTEMPTS) {
            cursor = lodgeSites.size();
            return false;
        }
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, originalWater = 0;
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                long k = key(site.x + dx, site.z + dz);
                Column col = columns.get(k);
                if (col == null || col.protectedColumn || reservedDamColumns.contains(k)) return false;
                int ground = futureGround.getOrDefault(k, col.ground);
                low = Math.min(low, ground);
                high = Math.max(high, ground);
                if (col.wasWater) originalWater++;
            }
        // A shore pad may reclaim a shallow edge, but never become an isolated deep-water tower.
        if (originalWater > 8) return false;
        int floor = Math.max(colony.surfaceY, high - MAX_SOIL_CUT);
        if (floor > colony.surfaceY + MAX_LODGE_RISE || floor - low > MAX_PLATFORM_FILL) return false;
        BlockPos center = new BlockPos(site.x, floor + 1, site.z);
        for (int length = 3; length <= MAX_APPROACH_LENGTH; length++) {
            BlockPos end = center.offset(site.entrance, length);
            long endpoint = key(end.getX(), end.getZ());
            Integer before = dryAccess.get(endpoint), after = filledAccess.get(endpoint);
            if (before == null
                    || after == null
                    || !approachAvoidsFootprint(endpoint, dryParents, site)
                    || !approachAvoidsFootprint(endpoint, filledParents, site)) continue;
            int startFloor = before - 1;
            if (Math.abs(floor - startFloor) > length - 1) continue;
            proposedEarthwork = true;
            LocalEarthwork local = new LocalEarthwork();
            boolean viable = true;
            Direction cross = site.entrance.rotateYClockwise();
            // The existing end cell and its checked route stay untouched. Each intervening
            // three-wide row changes at most one step and is supported by original ground.
            for (int distance = length - 1; distance >= 2 && viable; distance--) {
                int target = floor + (int) Math.round((startFloor - floor) * (distance - 1.0) / (length - 1.0));
                BlockPos middle = center.offset(site.entrance, distance);
                for (int side : new int[] {0, -1, 1}) {
                    if (!viable) break;
                    BlockPos p = middle.offset(cross, side);
                    Column col = columns.get(key(p.getX(), p.getZ()));
                    // Keep the original stream entrance open; cut the adjacent soil into a
                    // channel instead of placing a solid causeway through the existing river.
                    if (col == null
                            || col.wasWater
                                    && target > futureGround.getOrDefault(key(p.getX(), p.getZ()), col.ground)) {
                        viable = false;
                        break;
                    }
                    viable = gradeColumn(local, p.getX(), p.getZ(), target, false);
                }
            }
            // Open the route first, then shape the pad from its entrance toward the rear.
            // An inaccessible high pad cut must not become the first job in the live queue.
            for (int row = 1; row >= -1 && viable; row--)
                for (int side : new int[] {0, -1, 1}) {
                    if (!viable) break;
                    BlockPos p = center.offset(site.entrance, row).offset(cross, side);
                    viable = gradeColumn(local, p.getX(), p.getZ(), floor, true);
                }
            if (!viable || local.workCount() > MAX_LOCAL_EARTHWORK) continue;
            // The concrete routes from the old river cannot pass through cells we are changing.
            if (!routeAvoidsChangedCells(endpoint, dryParents, local.ground.keySet())
                    || !routeAvoidsChangedCells(endpoint, filledParents, local.ground.keySet())) continue;
            addRoutePreparation(local, endpoint);
            commitAdaptive(site, center, local);
            return true;
        }
        return false;
    }

    private boolean gradeColumn(LocalEarthwork local, int x, int z, int target, boolean pad) {
        long k = key(x, z);
        Column col = columns.get(k);
        if (col == null || col.protectedColumn || reservedDamColumns.contains(k) || !terrainReady(k)) return false;
        int ground = futureGround.getOrDefault(k, col.ground);
        if (target - ground > MAX_PLATFORM_FILL
                || ground - target > MAX_SOIL_CUT
                || target < colony.anchor.getY() - 2
                || target > colony.surfaceY + MAX_LODGE_RISE) return false;
        BlockPos support = new BlockPos(x, Math.min(ground, target), z);
        if (!plannedState(support).isSolidBlock(world, support)) return false;
        // A graded row can stand on a previously proposed shoulder. Those retained lower
        // blocks must exist before its higher cuts or fill, rather than waiting until later.
        for (int y = col.ground + 1; y <= Math.min(ground, target); y++) {
            var existing = jobs.get(new BlockPos(x, y, z).asLong());
            if (existing != null) local.order.add(existing);
        }
        for (int y = ground; y > target; y--) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState old = plannedState(p);
            if (!BeaverEngineering.naturalSoil(old) || !editable(p)) return false;
            local.removedJobs.add(p.asLong());
            BlockState actual = currentState(p);
            if (!actual.isAir() && !actual.isReplaceable()) {
                if (!BeaverEngineering.naturalSoil(actual)) return false;
                var cut = new BeaverEngineering.WorkTarget(
                        p, BeaverEngineering.WorkKind.EXCAVATE, Blocks.AIR.getDefaultState());
                local.cuts.put(p.asLong(), cut);
                local.order.add(cut);
            }
        }
        for (int y = ground + 1; y <= target; y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState old = plannedState(p);
            if (!replaceable(old) || old.isIn(BlockTags.LOGS) || old.hasBlockEntity() || !editable(p)) return false;
            boolean water = currentState(p).getFluidState().isIn(FluidTags.WATER);
            var bank = new BeaverEngineering.WorkTarget(
                    p,
                    water ? BeaverEngineering.WorkKind.DAM : BeaverEngineering.WorkKind.BANK,
                    water
                            ? BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.WATERLOGGED, true)
                            : Blocks.MUD.getDefaultState());
            local.replacements.put(p.asLong(), bank);
            local.order.add(bank);
        }
        // A cut cannot undercut a trunk or leave a solid overhang over the future route.
        for (int y = target + 1; y <= Math.max(target + 2, ground + 1); y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState old = localState(local, p);
            if (!clearableLodgeVegetation(old) || !editable(p)) return false;
            if (!old.isAir()) {
                var clear = new BeaverEngineering.WorkTarget(
                        p, BeaverEngineering.WorkKind.BANK, Blocks.AIR.getDefaultState());
                local.replacements.put(p.asLong(), clear);
                local.order.add(clear);
            }
        }
        local.ground.put(k, target);
        return local.workCount() <= MAX_LOCAL_EARTHWORK;
    }

    private boolean editable(BlockPos pos) {
        return !pos.equals(proposedForage)
                && !BeaverEngineering.knownPlayerBuild(world, pos)
                && BeaverEngineering.permitted(world, pos, colony.id);
    }

    private BlockState localState(LocalEarthwork local, BlockPos pos) {
        var job = local.replacements.get(pos.asLong());
        if (job != null) return job.state();
        if (local.cuts.containsKey(pos.asLong()) || local.removedJobs.contains(pos.asLong()))
            return Blocks.AIR.getDefaultState();
        return plannedState(pos);
    }

    private boolean routeAvoidsChangedCells(long start, Map<Long, Long> parents, Set<Long> changed) {
        long current = start;
        for (int steps = 0; steps < MAX_ROUTE_STEPS; steps++) {
            if (changed.contains(current)) return false;
            Long parent = parents.get(current);
            if (parent == null) return false;
            if (parent == current) return true;
            current = parent;
        }
        return false;
    }

    private void addRoutePreparation(LocalEarthwork local, long endpoint) {
        List<Long> route = new ArrayList<>();
        long current = endpoint;
        for (int n = 0; n < MAX_ROUTE_STEPS; n++) {
            route.add(current);
            long parent = dryParents.get(current);
            if (parent == current) break;
            current = parent;
        }
        Collections.reverse(route);
        // Only the chosen concrete route is a prerequisite. Unrelated dams must wait until
        // the short approach is opened and the workers can gather timber from the bank.
        for (long k : route) {
            Column col = columns.get(k);
            int top = futureGround.getOrDefault(k, col.ground);
            for (int y = col.ground + 1; y <= top; y++) {
                var existing = jobs.get(new BlockPos(x(k), y, z(k)).asLong());
                if (existing != null) local.routeOrder.add(existing);
            }
        }
    }

    private void commitAdaptive(LodgeSite site, BlockPos center, LocalEarthwork local) {
        adaptiveSnapshot = new AdaptiveSnapshot(
                new LinkedHashMap<>(jobs),
                new HashMap<>(futureGround),
                new ArrayList<>(fill),
                new LinkedHashSet<>(wetColumns),
                new LinkedHashSet<>(plannedBoundary),
                new LinkedHashSet<>(plannedDam),
                new HashSet<>(reservedDamColumns),
                new HashMap<>(dryAccess),
                new HashMap<>(filledAccess),
                new HashMap<>(dryParents),
                new HashMap<>(filledParents),
                new HashMap<>(dryHeights),
                new HashMap<>(filledHeights),
                cursor);
        adaptiveAttempts++;
        pendingLodge = site;
        local.removedJobs.forEach(jobs::remove);
        jobs.putAll(local.replacements);
        excavations.putAll(local.cuts);
        futureGround.putAll(local.ground);
        for (var job : local.replacements.values())
            if (job.state().isOf(BeaverStructures.DAM)) {
                plannedDam.add(job.pos().asLong());
                reservedDamColumns.add(key(job.pos().getX(), job.pos().getZ()));
            }
        adaptivePreparation.addAll(local.routeOrder);
        adaptivePreparation.addAll(local.order);
        fill.removeIf(value -> local.ground.containsKey(
                key(BlockPos.fromLong(value).getX(), BlockPos.fromLong(value).getZ())));
        for (var entry : local.ground.entrySet()) {
            long k = entry.getKey();
            int ground = entry.getValue();
            if (ground >= colony.surfaceY) {
                wetColumns.remove(k);
                continue;
            }
            wetColumns.add(k);
            for (int y = Math.max(ground + 1, colony.anchor.getY() - MAX_BANK_DEPTH); y <= colony.surfaceY; y++) {
                BlockPos p = new BlockPos(x(k), y, z(k));
                BlockState state = plannedState(p);
                if (!state.getFluidState().isIn(FluidTags.WATER) && replaceable(state)) fill.add(p.asLong());
            }
        }
        selectedLodge = center;
        add(
                center,
                BeaverEngineering.WorkKind.LODGE,
                BeaverStructures.LODGE.getDefaultState().with(BeaverLodgeBlock.FACING, site.entrance));
        dryAccess.clear();
        filledAccess.clear();
        dryParents.clear();
        filledParents.clear();
        dryHeights.clear();
        filledHeights.clear();
        frontier.clear();
        visited.clear();
        if (accessStart == null || !wetColumns.contains(accessStart)) {
            fail("The shore platform would block the original river entrance");
            return;
        }
        frontier.add(accessStart);
        visited.add(accessStart);
        stage = 7;
    }

    private boolean lodgeAccessible(LodgeSite site, BlockPos center) {
        if (site == null || center == null) return false;
        BlockPos approach = center.offset(site.entrance, 2);
        long k = key(approach.getX(), approach.getZ());
        Integer before = dryAccess.get(k), after = filledAccess.get(k);
        return before != null
                && after != null
                && Math.abs(before - center.getY()) <= 1
                && Math.abs(after - center.getY()) <= 1
                && approachAvoidsFootprint(k, dryParents, site)
                && approachAvoidsFootprint(k, filledParents, site);
    }

    private void restoreAdaptiveCandidate() {
        AdaptiveSnapshot old = adaptiveSnapshot;
        jobs.clear();
        jobs.putAll(old.jobs);
        excavations.clear();
        adaptivePreparation.clear();
        futureGround.clear();
        futureGround.putAll(old.ground);
        fill.clear();
        fill.addAll(old.fill);
        wetColumns.clear();
        wetColumns.addAll(old.wet);
        plannedBoundary.clear();
        plannedBoundary.addAll(old.boundary);
        plannedDam.clear();
        plannedDam.addAll(old.dam);
        reservedDamColumns.clear();
        reservedDamColumns.addAll(old.reserved);
        dryAccess.clear();
        dryAccess.putAll(old.before);
        filledAccess.clear();
        filledAccess.putAll(old.after);
        dryParents.clear();
        dryParents.putAll(old.beforeParents);
        filledParents.clear();
        filledParents.putAll(old.afterParents);
        dryHeights.clear();
        dryHeights.putAll(old.beforeHeights);
        filledHeights.clear();
        filledHeights.putAll(old.afterHeights);
        frontier.clear();
        visited.clear();
        selectedLodge = null;
        pendingLodge = null;
        adaptiveSnapshot = null;
        boundaryColumns = null;
        cursor = old.cursor;
        stage = 5;
        done = false;
        failed = false;
        reason = "";
        colony.phase = BeaverEngineeringState.Phase.PLANNING;
    }

    private static final class LocalEarthwork {
        final Map<Long, Integer> ground = new LinkedHashMap<>();
        final LinkedHashMap<Long, BeaverEngineering.WorkTarget> replacements = new LinkedHashMap<>(),
                cuts = new LinkedHashMap<>();
        final List<BeaverEngineering.WorkTarget> order = new ArrayList<>(), routeOrder = new ArrayList<>();
        final Set<Long> removedJobs = new HashSet<>();

        int workCount() {
            return replacements.size() + cuts.size();
        }
    }

    private record AdaptiveSnapshot(
            LinkedHashMap<Long, BeaverEngineering.WorkTarget> jobs,
            Map<Long, Integer> ground,
            List<Long> fill,
            Set<Long> wet,
            Set<Long> boundary,
            Set<Long> dam,
            Set<Long> reserved,
            Map<Long, Integer> before,
            Map<Long, Integer> after,
            Map<Long, Long> beforeParents,
            Map<Long, Long> afterParents,
            Map<Long, Integer> beforeHeights,
            Map<Long, Integer> afterHeights,
            int cursor) {}

    private boolean approachAvoidsFootprint(long start, Map<Long, Long> parents, LodgeSite site) {
        long current = start;
        // Parent links are a concrete, previously checked route. Keeping that route outside
        // the footprint prevents the finished rear wall from cutting off its own entrance.
        for (int steps = 0; steps < MAX_ROUTE_STEPS; steps++) {
            if (Math.abs(x(current) - site.x) <= 1 && Math.abs(z(current) - site.z) <= 1) return false;
            Long parent = parents.get(current);
            if (parent == null) return false;
            if (parent == current) return true;
            current = parent;
        }
        return false;
    }

    private boolean clearableLodgeVegetation(BlockState state) {
        return state.isAir() || BeaverEngineering.isLightVegetation(state);
    }

    private BlockState plannedState(BlockPos pos) {
        var job = jobs.get(pos.asLong());
        return job != null
                ? job.state()
                : excavations.containsKey(pos.asLong())
                        ? Blocks.AIR.getDefaultState()
                        : BeaverEngineering.loaded(world, pos) ? currentState(pos) : Blocks.BARRIER.getDefaultState();
    }

    private BlockState currentState(BlockPos pos) {
        return pos.equals(proposedForage) ? BeaverContent.FORAGE_CACHE.getDefaultState() : world.getBlockState(pos);
    }

    private boolean terrainReady(long k) {
        return terrainReady(new BlockPos(x(k), colony.anchor.getY(), z(k)));
    }

    private boolean terrainReady(BlockPos pos) {
        if (BeaverEngineering.loaded(world, pos)) return true;
        waitingForTerrain = pos.toImmutable();
        return false;
    }

    private boolean knownNeighborhoodReady(int x, int z, int radius) {
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                long k = key(x + dx, z + dz);
                if (columns.containsKey(k) && !terrainReady(k)) return false;
            }
        return true;
    }

    private int groundFor(long k) {
        Column col = columns.get(k);
        return futureGround.getOrDefault(k, col == null ? Integer.MIN_VALUE : col.ground);
    }

    private long distanceFromAnchor(long k) {
        return squaredHorizontal(x(k), z(k), colony.anchor);
    }

    private static long squaredHorizontal(int x, int z, BlockPos pos) {
        long dx = (long) x - pos.getX(), dz = (long) z - pos.getZ();
        return dx * dx + dz * dz;
    }

    private void finish() {
        if (wetColumns.size() < 8 || plannedDam.isEmpty()) {
            fail("This site needs at least eight connected water columns and a buildable dam");
            return;
        }
        if (fill.size() > BeaverEngineeringState.MAX_POOL) {
            fail("The engineered pool exceeds the colony's bounded working capacity");
            return;
        }
        if (plannedDam.size() > MAX_BOUNDARY) {
            fail("This pool needs more submerged retaining work than one colony can maintain");
            return;
        }
        if (jobs.size() + excavations.size() > BeaverEngineeringState.MAX_WORK) {
            fail("This basin needs too much earthwork for one colony");
            return;
        }
        if (selectedLodge == null) {
            fail("No safe lodge site was selected for this pool");
            return;
        }
        for (long reserved : plannedDam) {
            var job = jobs.get(reserved);
            if (job == null || !job.state().isOf(BeaverStructures.DAM)) {
                fail("The proposed lodge would obstruct a reserved dam passage");
                return;
            }
        }
        Comparator<BeaverEngineering.WorkTarget> constructionOrder = Comparator.comparingInt(
                        (BeaverEngineering.WorkTarget w) -> w.kind().ordinal())
                .thenComparingInt(w -> w.pos().getY())
                .thenComparingDouble(w -> w.pos().getSquaredDistance(colony.anchor));
        List<BeaverEngineering.WorkTarget> ordered = new ArrayList<>();
        Set<BeaverEngineering.WorkTarget> emitted = new HashSet<>();
        if (adaptiveSnapshot != null) {
            // Build only support on the concrete original-river approach, then open/grade
            // local rows from that reachable endpoint toward the pad. Other work follows.
            for (var job : adaptivePreparation) if (emitted.add(job)) ordered.add(job);
        }
        List<BeaverEngineering.WorkTarget> construction = new ArrayList<>(jobs.values());
        construction.sort(constructionOrder);
        for (var job : construction) if (emitted.add(job)) ordered.add(job);
        if (ordered.size() > BeaverEngineeringState.MAX_WORK) {
            fail("This basin needs too much earthwork for one colony");
            return;
        }
        colony.work.clear();
        colony.work.addAll(ordered);
        fill.sort(Comparator.comparingInt((Long p) -> BlockPos.fromLong(p).getY())
                .thenComparingDouble(p -> BlockPos.fromLong(p).getSquaredDistance(colony.anchor)));
        colony.fill.clear();
        colony.fill.addAll(fill);
        colony.dam.clear();
        colony.dam.addAll(plannedDam);
        colony.boundary.clear();
        colony.boundary.addAll(plannedBoundary);
        colony.boundaryIndex = 0;
        colony.lodge = selectedLodge;
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.notice = excavations.isEmpty()
                ? "Building graded banks, a porous dam and a lodge"
                : "Cutting a short access channel, grading the lodge bank and building the dam";
        done = true;
    }

    private void fail(String message) {
        failed = true;
        done = true;
        reason = message;
        colony.notice = message;
        colony.phase = BeaverEngineeringState.Phase.ABANDONED;
    }

    private void add(BlockPos p, BeaverEngineering.WorkKind kind, BlockState state) {
        jobs.put(p.asLong(), new BeaverEngineering.WorkTarget(p.toImmutable(), kind, state));
        if (kind == BeaverEngineering.WorkKind.DAM) reservedDamColumns.add(key(p.getX(), p.getZ()));
    }

    private boolean replaceable(BlockState state) {
        return state.isAir()
                || BeaverEngineering.isLightVegetation(state)
                || state.getFluidState().isIn(FluidTags.WATER);
    }

    private int waterWidth(Direction d) {
        int count = 1;
        for (Direction side : new Direction[] {d, d.getOpposite()})
            for (int i = 1; i <= 14; i++) {
                BlockPos p = colony.anchor.offset(side, i);
                if (!BeaverEngineering.loaded(world, p)
                        || !world.getFluidState(p).isIn(FluidTags.WATER)) break;
                count++;
            }
        return count;
    }

    private int along(int x, int z) {
        return (x - colony.anchor.getX()) * colony.upstream.getOffsetX()
                + (z - colony.anchor.getZ()) * colony.upstream.getOffsetZ();
    }

    private int across(int x, int z) {
        Direction d = colony.upstream.rotateYClockwise();
        return (x - colony.anchor.getX()) * d.getOffsetX() + (z - colony.anchor.getZ()) * d.getOffsetZ();
    }

    private double width(double t) {
        double phase = (colony.anchor.asLong() & 255) * .03125;
        return 18 + 3 * Math.sin(t * .19 + phase) + 2 * Math.sin(t * .43 + phase * .7);
    }

    private double edge(int x, int z) {
        if (profile().followsTerrain) return profile().margin - shoreDistance.getOrDefault(key(x, z), 1000);
        int t = along(x, z), s = across(x, z);
        return Math.min(
                Math.min(t - 1, 38 - t),
                Math.min(width(t) - Math.abs(s), 40 - Math.hypot(x - colony.anchor.getX(), z - colony.anchor.getZ())));
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static int x(long k) {
        return (int) (k >> 32);
    }

    private static int z(long k) {
        return (int) k;
    }

    private record Column(int ground, boolean protectedColumn, boolean wasWater, int waterTop, boolean grounded) {}

    private record LodgeSite(int x, int z, Direction entrance) {}
}
