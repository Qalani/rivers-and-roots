package dev.riversandroots.entity;

import dev.riversandroots.fishery.FisherySkiffEntity;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorkBudget;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.pathing.AmphibiousPathNodeMaker;
import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.ai.pathing.PathNode;
import net.minecraft.entity.ai.pathing.PathNodeNavigator;
import net.minecraft.entity.ai.pathing.PathNodeType;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkCache;

/** Rejects unsuitable intermediate nodes as well as unsuitable destinations. */
public final class HeronNavigation extends MobNavigation {
    private boolean lastSearchDeferred;

    public HeronNavigation(MobEntity entity, World world) {
        super(entity, world);
        setCanSwim(false);
    }

    @Override
    protected PathNodeNavigator createPathNodeNavigator(int range) {
        this.nodeMaker = new WadingNodeMaker();
        return new PathNodeNavigator(this.nodeMaker, range);
    }

    @Override
    protected boolean isAtValidPosition() {
        return entity.isOnGround() || entity.isTouchingWater() || super.isAtValidPosition();
    }

    @Override
    protected boolean canWalkOnPath(PathNodeType type) {
        return type == PathNodeType.WATER || type == PathNodeType.WATER_BORDER || super.canWalkOnPath(type);
    }

    @Override
    protected boolean canPathDirectlyThrough(Vec3d origin, Vec3d target) {
        // Vanilla straight-line shortcuts can cut across an inland corner.
        return false;
    }

    @Override
    public boolean canJumpToNext(PathNodeType type) {
        // Keep the filtered node sequence rather than diagonally skipping it.
        return false;
    }

    @Override
    public boolean isValidPosition(BlockPos pos) {
        return HeronHabitat.isWadingCell(world, pos);
    }

    /** A shared world budget governs decisions, never steering or animation ticks. */
    @Override
    protected Path findPathToAny(
            Set<BlockPos> positions, int range, boolean useHeadPos, int distance, float followRange) {
        lastSearchDeferred = false;
        if (positions.isEmpty() || entity.getY() < world.getBottomY() || !isAtValidPosition()) return null;
        if (currentPath != null
                && !currentPath.isFinished()
                && positions.contains(getTargetPos())
                && usableNextNode()) {
            if (world instanceof ServerWorld server) AiDiagnostics.increment(server, "heron.path.reused");
            return currentPath;
        }
        if (currentPath != null && !currentPath.isFinished() && !usableNextNode()) currentPath = null;
        if (!(world instanceof ServerWorld server))
            return super.findPathToAny(positions, range, useHeadPos, distance, followRange);
        if (!AiWorkBudget.tryAcquire(server, entity.getUuid())) {
            lastSearchDeferred = true;
            AiDiagnostics.increment(server, "heron.path.deferred");
            return null;
        }
        AiDiagnostics.increment(server, "heron.path.request");
        long started = AiDiagnostics.start(server);
        try {
            return super.findPathToAny(positions, range, useHeadPos, distance, followRange);
        } finally {
            AiDiagnostics.finish(server, "heron.path", started);
        }
    }

    public boolean wasLastSearchDeferred() {
        return lastSearchDeferred;
    }

    public void clearSearchDeferral() {
        lastSearchDeferred = false;
    }

    /** The body can still touch a dry bank after its centre crosses over lower water. */
    public boolean isSteppingIntoShallowWater() {
        if (currentPath == null || currentPath.isFinished()) return false;
        BlockPos feet = entity.getBlockPos(), next = currentPath.getCurrentNodePos();
        // Only preserve the immediate, already checked one-block descent into
        // real shallows. Deep water, inland displacement and stale routes still
        // use normal recovery; this does not broaden any path-node habitat rule.
        return feet.getY() == next.getY() + 1
                && Math.abs(feet.getX() - next.getX()) <= 1
                && Math.abs(feet.getZ() - next.getZ()) <= 1
                && HeronHabitat.isShallowWater(world, feet.down())
                && HeronHabitat.isShallowWater(world, next);
    }

    @Override
    public Path findPathTo(BlockPos target, int distance) {
        lastSearchDeferred = false;
        if (!world.isChunkLoaded(target)) return null;
        return super.findPathTo(target, distance);
    }

    @Override
    public Path findPathTo(Entity target, int distance) {
        lastSearchDeferred = false;
        if (!world.isChunkLoaded(target.getBlockPos())) return null;
        return super.findPathTo(target, distance);
    }

    @Override
    public boolean startMovingAlong(Path path, double speed) {
        // Vanilla clears the active route for null. An exhausted budget is not
        // an unreachable destination: keep following a usable existing route.
        if (path == null && lastSearchDeferred)
            return currentPath != null && !currentPath.isFinished() && usableNextNode();
        return super.startMovingAlong(path, speed);
    }

    @Override
    public void recalculatePath() {
        Path previous = currentPath;
        long previousRecalculation = lastRecalculateTime;
        lastSearchDeferred = false;
        super.recalculatePath();
        if (lastSearchDeferred) {
            currentPath = previous;
            if (!usableNextNode()) currentPath = null;
            lastRecalculateTime = previousRecalculation;
            inRecalculationCooldown = true;
        }
    }

    private boolean usableNextNode() {
        return currentPath == null
                || currentPath.isFinished()
                || !HeronHabitat.isWadingCell(world, entity.getBlockPos())
                || HeronHabitat.isWadingCell(world, currentPath.getCurrentNodePos());
    }

    @Override
    public void tick() {
        Path path = getCurrentPath();
        if (path != null
                && !path.isFinished()
                && HeronHabitat.isWadingCell(world, entity.getBlockPos())
                && !HeronHabitat.isWadingCell(world, path.getCurrentNodePos())) {
            // A player may remove water or add a wall after the path was found.
            stop();
        }
        super.tick();
    }

    private static final class WadingNodeMaker extends AmphibiousPathNodeMaker {
        private boolean recovering;
        private final Long2ByteOpenHashMap suitability = new Long2ByteOpenHashMap();
        private final List<Box> boatObstacles = new ArrayList<>();

        WadingNodeMaker() {
            super(true);
            suitability.defaultReturnValue((byte) -1);
        }

        @Override
        public void init(ChunkCache cache, MobEntity entity) {
            super.init(cache, entity);
            suitability.clear();
            boatObstacles.clear();
            // The entity cannot move during this synchronous path search.
            // Rechecking its current habitat for every expanded node was redundant.
            recovering = !HeronHabitat.isWadingCell(entity.getWorld(), entity.getBlockPos());
            // Real skiffs are immovable living entities: their normal cramming
            // push displaces a bird even though generic A* ignores entity bodies.
            // Snapshot nearby hulls once per search, not at every expanded node.
            List<FisherySkiffEntity> boats = new ArrayList<>();
            double range = Math.min(128, entity.getAttributeValue(EntityAttributes.GENERIC_FOLLOW_RANGE) + 2);
            entity.getWorld()
                    .collectEntitiesByType(
                            TypeFilter.instanceOf(FisherySkiffEntity.class),
                            entity.getBoundingBox().expand(range),
                            FisherySkiffEntity::isAlive,
                            boats,
                            128);
            double halfWidth = entity.getWidth() / 2.0 + .025, height = entity.getHeight();
            for (FisherySkiffEntity boat : boats) {
                Box hull = boat.getBoundingBox();
                // Convert body intersection into a feet-point swept-volume test.
                // The asymmetric vertical expansion allows a genuine route above
                // a hull while refusing one whose bird body overlaps it.
                boatObstacles.add(new Box(
                        hull.minX - halfWidth,
                        hull.minY - height,
                        hull.minZ - halfWidth,
                        hull.maxX + halfWidth,
                        hull.maxY,
                        hull.maxZ + halfWidth));
            }
            if (entity.getWorld() instanceof ServerWorld world) {
                AiDiagnostics.increment(world, "heron.path.boat_snapshot");
                AiDiagnostics.add(world, "heron.path.boat_obstacles", boatObstacles.size());
            }
        }

        @Override
        public void clear() {
            suitability.clear();
            boatObstacles.clear();
            super.clear();
        }

        @Override
        public PathNode getStart() {
            if (entity.isTouchingWater() && !recovering) {
                BlockPos feet = BlockPos.ofFloored(entity.getX(), entity.getBoundingBox().minY + .5, entity.getZ());
                // Vanilla amphibious navigation starts at the bounding box's
                // north-west corner. A narrow bird can overlap deep water while
                // its actual feet are supported in the neighbouring shallow cell.
                // Starting in that deep corner makes the live habitat guard stop
                // every route immediately. Use its real permitted feet cell; all
                // subsequent node/corner/collision checks remain unchanged.
                if (wading(feet)) return getStart(feet);
            }
            return super.getStart();
        }

        private boolean wading(BlockPos pos) {
            byte known = suitability.get(pos.asLong());
            if (known != -1) return known == 1;
            boolean answer = HeronHabitat.isWadingCell(entity.getWorld(), pos);
            // Local to one synchronous A* search; never survives a block edit,
            // changes world, or grows with the lifetime of a bird.
            if (suitability.size() < 4096) suitability.put(pos.asLong(), (byte) (answer ? 1 : 0));
            return answer;
        }

        private boolean clearOfBoats(PathNode from, PathNode to) {
            if (boatObstacles.isEmpty()) return true;
            Vec3d start = new Vec3d(from.x + .5, from.y, from.z + .5);
            Vec3d end = new Vec3d(to.x + .5, to.y, to.z + .5);
            for (Box obstacle : boatObstacles) {
                if (obstacle.contains(end)) return false;
                // A newly placed boat may already overlap the bird. Let it leave
                // that body; otherwise both endpoints and the swept segment must
                // be clear, including diagonal shortcuts around a hull's corner.
                if (!obstacle.contains(start) && obstacle.raycast(start, end).isPresent()) return false;
            }
            return true;
        }

        @Override
        public int getSuccessors(PathNode[] successors, PathNode node) {
            int count = super.getSuccessors(successors, node);
            int accepted = 0;
            for (int i = 0; i < count; i++) {
                PathNode candidate = successors[i];
                if (candidate == null) continue;
                if (!clearOfBoats(node, candidate)) continue;
                BlockPos pos = new BlockPos(candidate.x, candidate.y, candidate.z);
                // Server-world entries are invalidated by edits and chunk events;
                // all cache misses check the entire loaded shore footprint first.
                boolean suitable = wading(pos);
                if (suitable && !recovering && candidate.x != node.x && candidate.z != node.z) {
                    // A diagonal must not cross an unsuitable inland corner.
                    suitable = wading(new BlockPos(node.x, candidate.y, candidate.z))
                            && wading(new BlockPos(candidate.x, candidate.y, node.z));
                }
                // Displacement recovery can cross ordinary land, but only while
                // the bird is outside its habitat. Normal wading never can.
                if (suitable
                        || (recovering
                                && candidate.type != PathNodeType.LAVA
                                && candidate.type != PathNodeType.DAMAGE_FIRE
                                && candidate.type != PathNodeType.DANGER_FIRE)) {
                    successors[accepted++] = candidate;
                }
            }
            return accepted;
        }
    }
}
