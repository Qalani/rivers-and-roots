package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverTreeFelling;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Finite alternatives for one settlement; only a fully checked plan is committed. */
final class BeaverSettlementPlanner {
    private final ServerWorld world;
    private final BeaverEngineeringState.Colony target;
    private final @Nullable BlockPos forage;
    private final BlockPos water;
    private final boolean live;
    private final List<BeaverEngineering.RiverSite> sites;
    private final List<String> rejected = new ArrayList<>();
    private final Map<Long, BlockState> changed = new HashMap<>();
    private final Map<Long, Boolean> clearableTrees = new HashMap<>();
    private @Nullable BeaverEngineeringState.Colony trial;
    private @Nullable BeaverPondPlanner pond;
    private @Nullable BlockPos missing;
    private int attempt, stage, cursor;
    private boolean done, failed, unexplored;
    private String reason = "", lastFailure = "No workable river entrance was found";

    BeaverSettlementPlanner(ServerWorld world, BeaverEngineeringState.Colony colony) {
        this(world, colony, colony.forage, true);
    }

    BeaverSettlementPlanner(
            ServerWorld world, BeaverEngineeringState.Colony colony, @Nullable BlockPos proposedForage) {
        this(world, colony, proposedForage, false);
    }

    private BeaverSettlementPlanner(
            ServerWorld world, BeaverEngineeringState.Colony colony, @Nullable BlockPos proposedForage, boolean live) {
        this.world = world;
        this.target = colony;
        this.forage = proposedForage == null ? null : proposedForage.toImmutable();
        this.live = live;
        this.water = colony.entrance == null ? colony.anchor : colony.entrance;
        List<BeaverEngineering.RiverSite> options = new ArrayList<>();
        // Legacy, untouched plans without a cache retain their original first choice.
        if (forage == null && colony.directionChosen)
            options.add(new BeaverEngineering.RiverSite(colony.anchor, colony.upstream));
        for (var site : BeaverRiverSites.candidates(world, water, forage))
            if (!options.contains(site) && options.size() < BeaverRiverSites.MAX_ANCHORS) options.add(site);
        this.sites = List.copyOf(options);
    }

    boolean done() {
        return done;
    }

    boolean failed() {
        return failed;
    }

    boolean exploratoryFailure() {
        return failed && unexplored;
    }

    String reason() {
        return reason;
    }

    @Nullable
    BlockPos waitingForTerrain() {
        return missing;
    }

    BlockPos planningAnchor() {
        return trial == null ? target.anchor : trial.anchor;
    }

    int attempts() {
        return attempt + (trial == null ? 0 : 1);
    }

    String diagnostics() {
        return progressNotice() + "; rejected=" + String.join(" | ", rejected);
    }

    String progressNotice() {
        if (done) return failed ? reason : target.notice;
        String detail = pond == null
                ? "Choosing a bank"
                : stage == 0 ? pond.progressNotice() : "Checking the complete work plan";
        return "Colony option " + Math.min(attempt + 1, sites.size()) + "/" + sites.size() + " · " + detail;
    }

    int step(int budget) {
        if (done || budget <= 0) return 0;
        int used = 0;
        missing = null;
        while (!done && used < budget) {
            if (trial == null) {
                used++;
                if (attempt >= sites.size()) {
                    finishFailure();
                    break;
                }
                var site = sites.get(attempt);
                if (BeaverEngineering.settlementOverlaps(world, site.pos(), target.id)) {
                    lastFailure = "Another colony already occupies this part of the river";
                    attempt++;
                    continue;
                }
                trial = new BeaverEngineeringState.Colony(target.id, site.pos(), target.owner, target.createdAt);
                trial.entrance = water;
                trial.forage = forage;
                trial.upstream = site.upstream();
                trial.directionChosen = true;
                pond = new BeaverPondPlanner(world, trial, forage);
                stage = 0;
                cursor = 0;
                changed.clear();
            } else if (stage == 0) {
                int allowance = Math.min(64, budget - used), spent = pond.step(allowance);
                used += Math.max(1, spent);
                if (!pond.done()) {
                    if (pond.waitingForTerrain() != null) {
                        missing = pond.waitingForTerrain();
                        unexplored = true;
                        if (live) break;
                        discard("Some nearby terrain is not loaded; explore it before retrying");
                    } else if (spent < allowance) break;
                    continue;
                }
                if (pond.failed()) {
                    String why = pond.reason();
                    if (why.toLowerCase(java.util.Locale.ROOT).contains("unload")) unexplored = true;
                    discard(why);
                    continue;
                }
                if (BeaverEngineering.planOverlaps(world, trial, target.id)) {
                    discard("The proposed work overlaps an existing colony; trying another bank");
                    continue;
                }
                stage = 1;
                cursor = 0;
            } else if (stage == 1) {
                if (cursor >= trial.work.size()) {
                    stage = 2;
                    cursor = 0;
                    continue;
                }
                var work = trial.work.get(cursor++);
                used++;
                if (!BeaverEngineering.loaded(world, work.pos())) {
                    unexplored = true;
                    discard("A construction position is not loaded");
                    continue;
                }
                BlockState old = changed.getOrDefault(work.pos().asLong(), world.getBlockState(work.pos()));
                if (!BeaverEngineering.permitted(world, work.pos(), trial.id)
                        || BeaverEngineering.knownPlayerBuild(world, work.pos())
                        || !canWork(work, afterTreeClearance(work.pos(), old))) {
                    discard("A protected structure or solid obstruction crosses this construction plan");
                    continue;
                }
                changed.put(work.pos().asLong(), work.state());
            } else if (stage == 2) {
                if (cursor >= trial.fill.size()) {
                    commit();
                    break;
                }
                BlockPos p = BlockPos.fromLong(trial.fill.get(cursor++));
                used++;
                if (!BeaverEngineering.loaded(world, p)) {
                    unexplored = true;
                    discard("Part of the proposed pool is not loaded");
                    continue;
                }
                BlockState old = afterTreeClearance(p, changed.getOrDefault(p.asLong(), world.getBlockState(p)));
                if (!BeaverEngineering.permitted(world, p, trial.id)
                        || BeaverEngineering.knownPlayerBuild(world, p)
                        || !(old.isAir()
                                || old.isReplaceable()
                                || BeaverEngineering.isLightVegetation(old)
                                || old.getFluidState().isIn(FluidTags.WATER)))
                    discard("A protected structure or solid obstruction crosses this pool");
            }
        }
        return Math.min(used, budget);
    }

    private void discard(String why) {
        if (rejected.size() < BeaverRiverSites.MAX_ANCHORS)
            rejected.add((attempt + 1) + "@" + (trial == null ? "?" : trial.anchor.toShortString()) + " "
                    + (stage == 0 ? "pond" : stage == 1 ? "work" : "fill") + ": " + why);
        lastFailure = why;
        attempt++;
        trial = null;
        pond = null;
        changed.clear();
        stage = 0;
        cursor = 0;
    }

    private void finishFailure() {
        done = true;
        failed = true;
        reason = (unexplored ? "Explore the nearby river: " : "The available banks need more space: ") + lastFailure
                + ". Checked " + attempt + " different dam positions.";
        target.phase = BeaverEngineeringState.Phase.ABANDONED;
        target.notice = reason;
    }

    private void commit() {
        if (target.engineeringStarted || target.workIndex > 0 || target.fillIndex > 0 || !target.addedWater.isEmpty()) {
            done = true;
            failed = true;
            reason = "An existing built habitat cannot be replaced by a new plan";
            return;
        }
        target.anchor = trial.anchor;
        target.entrance = water;
        target.forage = forage;
        target.upstream = trial.upstream;
        target.directionChosen = true;
        target.surfaceY = trial.surfaceY;
        target.lodge = trial.lodge;
        target.work.clear();
        target.work.addAll(trial.work);
        target.workIndex = 0;
        target.fill.clear();
        target.fill.addAll(trial.fill);
        target.fillIndex = 0;
        target.dam.clear();
        target.dam.addAll(trial.dam);
        target.boundary.clear();
        target.boundary.addAll(trial.boundary);
        target.boundaryIndex = 0;
        target.phase = BeaverEngineeringState.Phase.BUILDING;
        target.notice = trial.notice;
        done = true;
    }
    /** Planning may promise a separate, validated felling operation; construction never overwrites a trunk. */
    private BlockState afterTreeClearance(BlockPos pos, BlockState state) {
        if ((state.isIn(BlockTags.LOGS) || state.isIn(BlockTags.LEAVES))
                && clearableTrees.computeIfAbsent(
                        pos.asLong(), ignored -> BeaverTreeFelling.clearableTreeCell(world, pos)))
            return Blocks.AIR.getDefaultState();
        return state;
    }
    /** The real work transition remains strict even for a tree accepted by the preceding planning stage. */
    static boolean canWork(BeaverEngineering.WorkTarget target, BlockState old) {
        if (old.equals(target.state())) return true;
        if (BeaverEngineering.isProtectedMaterial(old)) return false;
        if (target.kind() == BeaverEngineering.WorkKind.BANK && target.state().isAir())
            return BeaverEngineering.isLightVegetation(old);
        if (target.kind() == BeaverEngineering.WorkKind.EXCAVATE) return BeaverEngineering.naturalSoil(old);
        return !old.isOf(BeaverStructures.POND_WATER)
                && (old.isAir()
                        || old.isReplaceable()
                        || BeaverEngineering.isLightVegetation(old)
                        || old.getFluidState().isIn(FluidTags.WATER));
    }
}
