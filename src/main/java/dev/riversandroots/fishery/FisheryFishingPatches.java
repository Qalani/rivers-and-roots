package dev.riversandroots.fishery;

import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.ai.pathing.PathNode;
import net.minecraft.entity.ai.pathing.PathNodeType;
import net.minecraft.entity.passive.CodEntity;
import net.minecraft.entity.passive.FishEntity;
import net.minecraft.entity.passive.SalmonEntity;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/**
 * A scanner models plausible fishing habitat from the existing river assessment.
 * It does not claim to count fish, and neither the model nor its yield requires
 * fish entities. Candidate positions come exclusively from the caller's live,
 * connected, navigable route graph; this class never performs a second survey.
 */
public final class FisheryFishingPatches {
    public static final int MAX_REACHABLE_COLUMNS = 32_768;
    public static final int MAX_PATCHES = 6;
    public static final int MIN_SPACING = 8;
    private static final int LOCAL_RADIUS = 3;
    private static final int MAX_FISH_NUDGES = 8;
    private static final int FISH_COOLDOWN = 100;
    private static final int MAX_TRACKED_FISH = 2048;
    private static final Map<ServerWorld, AttractionState> ATTRACTION = new WeakHashMap<>();

    private FisheryFishingPatches() {}

    public record Patch(BlockPos pos, int score, int radius, int multiplierPermille) {
        public Patch {
            pos = pos.toImmutable();
            score = Math.clamp(score, 0, 100);
            radius = Math.clamp(radius, 2, 5);
            multiplierPermille = Math.clamp(multiplierPermille, 1250, 1500);
        }
    }

    /**
     * Deterministic for identical terrain and launch, independent of input order.
     * At most 32,768 cached nodes are indexed. A spatial grid reduces them to at
     * most 17 x 17 local habitat evaluations, each reading only 49 cached cells.
     * A reach too small for several separated patches receives fewer patches.
     */
    public static List<Patch> find(
            Map<Long, RiverSection.WaterCell> assessedWater, Collection<BlockPos> reachableSurface, BlockPos launch) {
        if (reachableSurface.size() > MAX_REACHABLE_COLUMNS || reachableSurface.isEmpty()) return List.of();
        Map<Long, RiverSection.WaterCell> reachable = new HashMap<>();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos pos : reachableSurface) {
            RiverSection.WaterCell cell = assessedWater.get(column(pos));
            if (cell == null || !cell.pos().equals(pos) || pos.getY() != launch.getY() || cell.depth() < 1) continue;
            reachable.put(column(pos), cell);
            minX = Math.min(minX, pos.getX());
            maxX = Math.max(maxX, pos.getX());
            minZ = Math.min(minZ, pos.getZ());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        if (reachable.size() < 8) return List.of();
        int span = Math.max(maxX - minX, maxZ - minZ);
        int gridSize = Math.max(4, (span + 16) / 16);
        Map<Long, RiverSection.WaterCell> representatives = new HashMap<>();
        for (var cell : reachable.values()) {
            if (horizontalSquared(cell.pos(), launch) < 16) continue;
            long bucket = column(
                    Math.floorDiv(cell.pos().getX(), gridSize),
                    Math.floorDiv(cell.pos().getZ(), gridSize));
            var previous = representatives.get(bucket);
            if (previous == null
                    || baseScore(cell) > baseScore(previous)
                    || baseScore(cell) == baseScore(previous) && stableOrder(cell.pos()) < stableOrder(previous.pos()))
                representatives.put(bucket, cell);
        }
        List<Patch> candidates = new ArrayList<>();
        for (var cell : representatives.values()) {
            Patch candidate = evaluate(cell, reachable, assessedWater);
            if (candidate != null) candidates.add(candidate);
        }
        candidates.sort(Comparator.comparingInt(Patch::score).reversed().thenComparingLong(p -> stableOrder(p.pos())));
        int wanted = Math.min(Math.clamp(1 + span / 14, 1, MAX_PATCHES), Math.max(1, reachable.size() / 12));
        int separation = Math.clamp(span / Math.max(3, wanted * 2), MIN_SPACING, 18);
        List<Patch> chosen = new ArrayList<>();
        while (chosen.size() < wanted) {
            Patch best = null;
            double bestMerit = -1;
            for (Patch candidate : candidates) {
                double distance = chosen.isEmpty()
                        ? 0
                        : chosen.stream()
                                .mapToDouble(p -> Math.sqrt(horizontalSquared(p.pos(), candidate.pos())))
                                .min()
                                .orElse(0);
                if (!chosen.isEmpty() && distance < separation) continue;
                double merit = candidate.score() + Math.min(18, distance * .65);
                if (merit > bestMerit
                        || merit == bestMerit
                                && best != null
                                && stableOrder(candidate.pos()) < stableOrder(best.pos())) {
                    best = candidate;
                    bestMerit = merit;
                }
            }
            if (best == null) break;
            chosen.add(best);
            candidates.remove(best);
        }
        // A stable geographic order also makes per-fish assignments stable.
        chosen.sort(Comparator.comparingLong(p -> column(p.pos())));
        return List.copyOf(chosen);
    }

    private static int baseScore(RiverSection.WaterCell cell) {
        int depth = cell.depth() == 2 || cell.depth() == 3 ? 22 : cell.depth() == 1 ? 10 : 14;
        return depth
                + Integer.bitCount(cell.plantMask() & 15) * 4
                + (cell.woodyCover() ? 8 : 0)
                + (cell.open() ? 5 : 0)
                + (cell.riffleBed() ? 4 : 0)
                - Math.min(16, cell.barrierEdges() * 4);
    }

    private static @Nullable Patch evaluate(
            RiverSection.WaterCell center,
            Map<Long, RiverSection.WaterCell> water,
            Map<Long, RiverSection.WaterCell> assessedWater) {
        int count = 0, mask = 0, green = 0, woody = 0, riffles = 0, shallow = 0, deep = 0, barriers = 0, open = 0;
        int minDepth = 9, maxDepth = 0;
        for (int dx = -LOCAL_RADIUS; dx <= LOCAL_RADIUS; dx++)
            for (int dz = -LOCAL_RADIUS; dz <= LOCAL_RADIUS; dz++) {
                var cell =
                        water.get(column(center.pos().getX() + dx, center.pos().getZ() + dz));
                if (cell == null || cell.pos().getY() != center.pos().getY()) continue;
                count++;
                mask |= cell.plantMask();
                if ((cell.plantMask() & 15) != 0) green++;
                if (cell.woodyCover()) woody++;
                if (cell.riffleBed()) riffles++;
                if (cell.open()) open++;
                if (cell.depth() == 1) shallow++;
                if (cell.depth() >= 2) deep++;
                minDepth = Math.min(minDepth, cell.depth());
                maxDepth = Math.max(maxDepth, cell.depth());
                barriers += cell.barrierEdges();
            }
        if (count < 5) return null;
        int bankEdges = 0;
        for (Direction direction : Direction.Type.HORIZONTAL)
            if (!assessedWater.containsKey(column(center.pos().offset(direction)))) bankEdges++;
        int score = 10
                + baseScore(center)
                + Integer.bitCount(mask & 15) * 3
                + Math.min(6, green * 12 / count)
                + Math.min(8, woody * 2)
                + (shallow > 0 && deep > 0 ? 8 : 0)
                + Math.min(10, (maxDepth - minDepth) * 5)
                + (riffles > 0 && deep > 0 ? 6 : 0)
                + (bankEdges == 1 || bankEdges == 2 ? 8 : 0)
                + Math.min(8, count / 3)
                + open * 6 / count
                - Math.min(18, barriers * 6 / count);
        score = Math.clamp(score, 0, 100);
        if (score < 36) return null;
        int multiplier = 1250 + Math.clamp(score - 40, 0, 60) * 250 / 60;
        return new Patch(center.pos(), score, score >= 70 ? 4 : 3, multiplier);
    }

    /** No scanner reward is earned by an endpoint outside its selected habitat. */
    public static int bonusForDestination(List<Patch> patches, BlockPos destination) {
        int bonus = 1000;
        for (Patch patch : patches)
            if (patch.pos().getY() == destination.getY()
                    && horizontalSquared(patch.pos(), destination) <= patch.radius() * patch.radius())
                bonus = Math.max(bonus, patch.multiplierPermille());
        return bonus;
    }

    /**
     * Optional visual ecology: at most eight existing cod/salmon receive a short
     * ordinary swim path. No spawn, teleport, catch removal, persistent AI goal or
     * movement-force override is used. Busy, hurt or player-attended fish retain
     * their own behaviour, and each fish can be nudged only once per 100 ticks
     * across every scanner in this world. The caller also schedules this method
     * no more than once per 100 ticks per station.
     */
    public static int attract(
            ServerWorld world, List<Patch> patches, Collection<BlockPos> reachableSurface, long stationSalt) {
        if (patches.isEmpty() || reachableSurface.size() > MAX_REACHABLE_COLUMNS) return 0;
        Map<Long, BlockPos> reachable = new HashMap<>();
        for (BlockPos pos : reachableSurface) reachable.put(column(pos), pos);
        AttractionState runtime = ATTRACTION.computeIfAbsent(world, ignored -> new AttractionState());
        long now = world.getTime();
        runtime.prune(now);
        Map<UUID, FishEntity> candidates = new LinkedHashMap<>();
        Map<Patch, Integer> residents = new IdentityHashMap<>();
        for (Patch patch : patches.stream().limit(MAX_PATCHES).toList()) {
            if (!loaded(world, patch.pos()) || !waterCell(world, patch.pos(), reachable)) continue;
            var nearby = world.getEntitiesByClass(
                    FishEntity.class,
                    new Box(patch.pos()).expand(11, 5, 11),
                    fish -> fish instanceof CodEntity || fish instanceof SalmonEntity);
            residents.put(patch, (int) nearby.stream()
                    .filter(f -> f.isAlive()
                            && horizontalSquared(f.getBlockPos(), patch.pos()) <= patch.radius() * patch.radius())
                    .count());
            for (FishEntity fish : nearby) if (candidates.size() < 96) candidates.putIfAbsent(fish.getUuid(), fish);
        }
        List<FishEntity> ordered = new ArrayList<>(candidates.values());
        long turn = now / FISH_COOLDOWN;
        ordered.sort(Comparator.comparingLong(f -> mix(f.getUuid().getLeastSignificantBits() ^ turn ^ stationSalt)));
        Map<Patch, Integer> nudges = new IdentityHashMap<>();
        int changed = 0, attempted = 0;
        for (FishEntity fish : ordered) {
            if (changed >= MAX_FISH_NUDGES || attempted >= 16 || runtime.lastNudge.size() >= MAX_TRACKED_FISH) break;
            Long previous = runtime.lastNudge.get(fish.getUuid());
            if (previous != null && now - previous < FISH_COOLDOWN) continue;
            if (!fish.isAlive()
                    || fish.isAiDisabled()
                    || !fish.isTouchingWater()
                    || fish.hasVehicle()
                    || fish.hasPassengers()
                    || fish.hurtTime > 0
                    || fish.getAttacker() != null
                    || fish.getTarget() != null
                    || !fish.getNavigation().isIdle()
                    || world.getClosestPlayer(fish, 8) != null) continue;
            if (!world.getEntitiesByClass(
                            FishingBobberEntity.class, fish.getBoundingBox().expand(10), e -> !e.isRemoved())
                    .isEmpty()) continue;
            List<Patch> local = patches.stream()
                    .filter(p -> residents.containsKey(p)
                            && residents.get(p) < 4
                            && nudges.getOrDefault(p, 0) < 2
                            && horizontalSquared(fish.getBlockPos(), p.pos()) <= 12 * 12
                            && horizontalSquared(fish.getBlockPos(), p.pos()) > p.radius() * p.radius())
                    .toList();
            if (local.isEmpty()) continue;
            // UUID chooses among all local patches rather than sending every fish
            // to the strongest score. Existing schools can still follow normally.
            int index = Math.floorMod(
                    mix(fish.getUuid().getMostSignificantBits() ^ fish.getUuid().getLeastSignificantBits()),
                    local.size());
            Patch target = local.get(index);
            attempted++;
            Path path = shortWaterPath(world, fish, target.pos(), reachable);
            runtime.lastNudge.remove(fish.getUuid());
            runtime.lastNudge.put(fish.getUuid(), now);
            if (path != null && fish.getNavigation().startMovingAlong(path, .65)) {
                nudges.merge(target, 1, Integer::sum);
                changed++;
            }
        }
        return changed;
    }

    /** Six-neighbour search only inside up to 96 already-loaded water cells. */
    private static @Nullable Path shortWaterPath(
            ServerWorld world, FishEntity fish, BlockPos target, Map<Long, BlockPos> reachable) {
        BlockPos start = fish.getBlockPos();
        if (!waterCell(world, start, reachable)) return null;
        Map<BlockPos, BlockPos> parents = new LinkedHashMap<>();
        Map<BlockPos, Integer> distance = new HashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        parents.put(start, null);
        distance.put(start, 0);
        queue.add(start);
        BlockPos best = start;
        double closest = horizontalSquared(start, target);
        while (!queue.isEmpty() && parents.size() < 96) {
            BlockPos current = queue.removeFirst();
            int steps = distance.get(current);
            if (steps >= 4) continue;
            for (Direction direction : Direction.values()) {
                if (parents.size() >= 96) break;
                BlockPos next = current.offset(direction);
                if (parents.containsKey(next) || !waterCell(world, next, reachable)) continue;
                parents.put(next, current);
                distance.put(next, steps + 1);
                queue.addLast(next);
                double squared = horizontalSquared(next, target);
                if (squared < closest) {
                    closest = squared;
                    best = next;
                }
            }
        }
        if (best.equals(start)) return null;
        List<PathNode> nodes = new ArrayList<>();
        for (BlockPos pos = best; pos != null; pos = parents.get(pos)) {
            PathNode node = new PathNode(pos.getX(), pos.getY(), pos.getZ());
            node.type = PathNodeType.WATER;
            nodes.add(node);
        }
        Collections.reverse(nodes);
        return new Path(nodes, best, true);
    }

    private static boolean loaded(ServerWorld world, BlockPos pos) {
        return world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private static boolean waterCell(ServerWorld world, BlockPos pos, Map<Long, BlockPos> reachable) {
        BlockPos surface = reachable.get(column(pos));
        return surface != null
                && pos.getY() <= surface.getY()
                && pos.getY() >= surface.getY() - 7
                && loaded(world, pos)
                && world.getFluidState(pos).isIn(FluidTags.WATER)
                && world.getBlockState(pos).getCollisionShape(world, pos).isEmpty();
    }

    private static long column(BlockPos pos) {
        return column(pos.getX(), pos.getZ());
    }

    private static long column(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static double horizontalSquared(BlockPos a, BlockPos b) {
        double x = (double) a.getX() - b.getX(), z = (double) a.getZ() - b.getZ();
        return x * x + z * z;
    }

    private static long stableOrder(BlockPos pos) {
        return mix(column(pos));
    }

    private static long mix(long value) {
        value = (value ^ value >>> 30) * 0xbf58476d1ce4e5b9L;
        value = (value ^ value >>> 27) * 0x94d049bb133111ebL;
        return value ^ value >>> 31;
    }

    private static final class AttractionState {
        final LinkedHashMap<UUID, Long> lastNudge = new LinkedHashMap<>();

        void prune(long now) {
            var iterator = lastNudge.entrySet().iterator();
            int budget = 96;
            while (iterator.hasNext() && budget-- > 0) {
                var entry = iterator.next();
                if (now - entry.getValue() > 400) iterator.remove();
            }
        }
    }
}
