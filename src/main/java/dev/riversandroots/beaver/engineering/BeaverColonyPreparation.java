package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverTreeFelling;
import java.util.*;
import net.minecraft.block.BlockState;
import net.minecraft.entity.ai.pathing.LandPathNodeMaker;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.Heightmap;
import org.jetbrains.annotations.Nullable;

/** Incremental staging and whole-enclosure tree clearance, shared by every worker in a colony. */
final class BeaverColonyPreparation {
    private static final List<BlockPos> OFFSETS = offsets();

    private BeaverColonyPreparation() {}

    private static List<BlockPos> offsets() {
        List<BlockPos> result = new ArrayList<>();
        for (int x = -20; x <= 20; x++)
            for (int z = -20; z <= 20; z++) if (x * x + z * z <= 20 * 20) result.add(new BlockPos(x, 0, z));
        result.sort(Comparator.comparingInt(p -> p.getX() * p.getX() + p.getZ() * p.getZ()));
        return List.copyOf(result);
    }

    static int step(ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony c, int budget) {
        if (c.phase != BeaverEngineeringState.Phase.BUILDING
                        && c.phase != BeaverEngineeringState.Phase.FILLING
                        && c.phase != BeaverEngineeringState.Phase.ESTABLISHED
                || budget <= 0) return 0;
        int used = 0;
        if (c.phase != BeaverEngineeringState.Phase.BUILDING) return stageStockpile(world, data, c, budget);
        if (c.clearanceWorkSize != c.work.size()) {
            c.clearanceWorkSize = c.work.size();
            c.clearanceScanIndex = c.workIndex;
            c.clearanceComplete = false;
            c.clearanceRoots.clear();
            c.clearanceColumns.clear();
            c.clearanceColumnIndex = 0;
            c.clearanceAreaRevision = 0;
            c.clearanceAreaPending = null;
            c.clearanceColumnLookup = null;
            c.clearanceBuiltWork = null;
            c.preparationFootprint = null;
            data.markDirty();
        }
        boolean blocked = false;
        while (c.clearanceScanIndex < c.work.size() && used < budget) {
            BlockPos pos = c.work.get(c.clearanceScanIndex).pos();
            if (!BeaverEngineering.loaded(world, pos)) {
                c.notice = "Tree clearance is waiting for the construction area to load";
                blocked = true;
                break;
            }
            used++;
            if (requiresTreeClearance(world, pos)) {
                BlockPos root = BeaverTreeFelling.rootForWorkCell(world, pos);
                if (root == null) {
                    c.notice = "A protected or unsupported tree obstructs the construction footprint at "
                            + pos.toShortString();
                    blocked = true;
                    break;
                }
                if (c.clearanceRoots.size() >= 512 && !c.clearanceRoots.contains(root.asLong())) {
                    c.notice = "The tree-clearance area is too large; construction is paused";
                    break;
                }
                c.clearanceRoots.add(root.asLong());
            }
            c.clearanceScanIndex++;
            data.markDirty();
        }
        if (c.clearanceAreaRevision != BeaverClearanceArea.REVISION && !c.clearanceAreaInvalid && used < budget) {
            if (c.clearanceAreaPending == null) c.clearanceAreaPending = new BeaverClearanceArea.Pending(c);
            used += c.clearanceAreaPending.step(budget - used);
            if (c.clearanceAreaPending.done()) {
                c.clearanceAreaInvalid = c.clearanceAreaPending.invalid();
                c.clearanceColumns.clear();
                c.clearanceColumns.addAll(c.clearanceAreaPending.columns());
                c.clearanceColumnIndex = 0;
                c.clearanceAreaRevision = BeaverClearanceArea.REVISION;
                c.clearanceAreaPending = null;
                c.clearanceColumnLookup = null;
                c.preparationFootprint = null;
                data.markDirty();
            }
        }
        // One budget unit inspects one already-loaded vertical terrain column.
        // Heightmap reads do not load chunks. We start above the highest solid
        // terrain and inspect roots down to the planner's bounded substrate range;
        // this catches trees above low walls as well as dry islands with no work cell.
        while (c.clearanceAreaRevision == BeaverClearanceArea.REVISION
                && !c.clearanceAreaInvalid
                && c.clearanceColumnIndex < c.clearanceColumns.size()
                && used < budget) {
            long key = c.clearanceColumns.get(c.clearanceColumnIndex);
            BlockPos column = new BlockPos(BeaverClearanceArea.x(key), c.anchor.getY(), BeaverClearanceArea.z(key));
            if (!BeaverEngineering.loaded(world, column)) {
                c.notice = "Tree clearance is waiting for the enclosed colony area to load";
                blocked = true;
                break;
            }
            used++;
            if (!scanColumn(world, c, column)) {
                blocked = true;
                break;
            }
            c.clearanceColumnIndex++;
            data.markDirty();
        }
        c.clearanceRoots.removeIf(p -> BeaverEngineering.loaded(world, BlockPos.fromLong(p))
                && !treeCell(world.getBlockState(BlockPos.fromLong(p))));
        boolean complete = c.clearanceScanIndex >= c.work.size()
                && c.clearanceRoots.isEmpty()
                && c.clearanceAreaRevision == BeaverClearanceArea.REVISION
                && !c.clearanceAreaInvalid
                && c.clearanceColumnIndex >= c.clearanceColumns.size();
        if (c.clearanceComplete != complete) {
            c.clearanceComplete = complete;
            data.markDirty();
        }
        // The empty staging pile is the only preparatory placement. It is kept
        // outside the complete enclosure, and accepts physical timber deliveries.
        // No structural construction or access ramp is released by setting it up.
        if (c.clearanceAreaRevision == BeaverClearanceArea.REVISION && !c.clearanceAreaInvalid && used < budget)
            used += stageStockpile(world, data, c, budget - used);
        if (c.clearanceAreaInvalid) {
            c.notice = "The saved colony outline exceeds its bounded clearance capacity; construction is paused";
            return used;
        }
        if (blocked) return used;
        if (!c.clearanceRoots.isEmpty())
            c.notice = "Clearing " + c.clearanceRoots.size() + " tree" + (c.clearanceRoots.size() == 1 ? "" : "s")
                    + " from the whole colony enclosure; timber goes to the stockpile";
        else if (c.clearanceScanIndex < c.work.size())
            c.notice = "Checking construction tree obstructions (" + c.clearanceScanIndex + "/" + c.work.size() + ")";
        else if (c.clearanceAreaRevision != BeaverClearanceArea.REVISION)
            c.notice = "Tracing the colony enclosure and its dry islands before tree clearance";
        else if (c.clearanceColumnIndex < c.clearanceColumns.size())
            c.notice = "Checking the whole colony enclosure for trees (" + c.clearanceColumnIndex + "/"
                    + c.clearanceColumns.size() + " columns)";
        else if (c.stockpile == null) c.notice = "Choosing a clear bank staging spot for the stockpile";
        return used;
    }

    static boolean ready(BeaverEngineeringState.Colony c) {
        return c.clearanceComplete
                && c.clearanceWorkSize == c.work.size()
                && c.clearanceRoots.isEmpty()
                && c.clearanceAreaRevision == BeaverClearanceArea.REVISION
                && !c.clearanceAreaInvalid
                && c.clearanceColumnIndex == c.clearanceColumns.size();
    }

    private static int stageStockpile(
            ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony c, int budget) {
        int used = 0;
        if (c.stockpile == null
                || BeaverEngineering.loaded(world, c.stockpile) && !validStockpileOrSite(world, c, c.stockpile)) {
            c.stockpile = null;
            if (world.getTime() >= c.nextStockpileSearch || world.getTime() < c.nextStockpileSearch - 100) {
                int limit = Math.min(12, budget);
                while (used < limit && c.stockpile == null) {
                    findStagingColumn(world, c);
                    used++;
                }
                data.markDirty();
            }
        }
        return used;
    }

    private static boolean scanColumn(ServerWorld world, BeaverEngineeringState.Colony c, BlockPos column) {
        int top = Math.min(
                world.getTopY() - 1,
                world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ()));
        int bottom = Math.max(world.getBottomY() + 1, c.anchor.getY() - 20);
        for (int y = top; y >= bottom; y--) {
            BlockPos p = new BlockPos(column.getX(), y, column.getZ());
            BlockState state = world.getBlockState(p);
            if (!state.isIn(BlockTags.LOGS) || !BeaverEngineering.isNaturalSubstrate(world.getBlockState(p.down())))
                continue;
            // Structural/player logs are protected, not treated as natural trees.
            // If they obstruct an actual build cell the stricter work scan above
            // pauses that job instead of granting permission to destroy them.
            if (BeaverEngineering.knownPlayerBuild(world, p)) continue;
            if (state.contains(net.minecraft.state.property.Properties.AXIS)
                    && state.get(net.minecraft.state.property.Properties.AXIS) != Direction.Axis.Y) continue;
            String id = net.minecraft.registry.Registries.BLOCK
                    .getId(state.getBlock())
                    .getPath();
            if (id.startsWith("stripped_")) continue;
            if (!state.isOf(BeaverContent.GNAWED_LOG)
                    && !BeaverTreeFelling.hasLivingCanopy(world, p)
                    && !world.getBlockState(p.up()).isIn(BlockTags.LOGS)) continue;
            BlockPos root = BeaverTreeFelling.rootForWorkCell(world, p);
            if (root == null) {
                c.notice = "A protected or unsupported tree inside the colony enclosure needs attention at "
                        + p.toShortString();
                return false;
            }
            if (c.clearanceRoots.size() >= 512 && !c.clearanceRoots.contains(root.asLong())) {
                c.notice = "The enclosed tree-clearance area is too large; construction is paused";
                return false;
            }
            c.clearanceRoots.add(root.asLong());
        }
        return true;
    }

    static boolean treeCell(BlockState state) {
        return state.isIn(BlockTags.LOGS) || state.isIn(BlockTags.LEAVES);
    }

    static boolean requiresTreeClearance(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.isIn(BlockTags.LOGS)
                || state.isIn(BlockTags.LEAVES)
                        && (BeaverEngineering.wasPlayerPlaced(world, pos)
                                || BeaverTreeFelling.attachedToAnyLog(world, pos));
    }

    static @Nullable BlockPos nearestTree(ServerWorld world, BeaverEngineeringState.Colony c, BlockPos worker) {
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        for (long key : c.clearanceRoots) {
            BlockPos p = BlockPos.fromLong(key);
            if (!BeaverEngineering.loaded(world, p) || !treeCell(world.getBlockState(p))) continue;
            double d = p.getSquaredDistance(worker);
            if (d < distance) {
                best = p;
                distance = d;
            }
        }
        return best;
    }

    static void invalidateForTree(
            ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony c, BlockPos pos) {
        BlockPos root = BeaverTreeFelling.rootForWorkCell(world, pos);
        c.clearanceComplete = false;
        c.clearanceScanIndex = Math.min(c.clearanceScanIndex, c.workIndex);
        if (root != null) c.clearanceRoots.add(root.asLong());
        data.markDirty();
    }

    private static void findStagingColumn(ServerWorld world, BeaverEngineeringState.Colony c) {
        List<BlockPos> centers = c.forage == null ? List.of(c.lodge, c.anchor) : List.of(c.forage, c.lodge, c.anchor);
        int total = OFFSETS.size() * centers.size();
        if (c.stockpileSearchIndex >= total) {
            c.stockpileSearchIndex = 0;
            c.nextStockpileSearch = world.getTime() + 100;
            return;
        }
        int index = c.stockpileSearchIndex++;
        BlockPos center = centers.get(index % centers.size());
        BlockPos offset = OFFSETS.get(index / centers.size());
        for (int dy = 5; dy >= -4; dy--) {
            BlockPos p = center.add(offset.getX(), dy, offset.getZ());
            long dx = (long) p.getX() - c.anchor.getX(), dz = (long) p.getZ() - c.anchor.getZ();
            if (dx * dx + dz * dz > 52 * 52) continue;
            if (validStockpileOrSite(world, c, p)) {
                c.stockpile = p.toImmutable();
                return;
            }
        }
    }

    static boolean validStockpileOrSite(ServerWorld world, BeaverEngineeringState.Colony c, BlockPos p) {
        if (!BeaverEngineering.loaded(world, p)) return false;
        boolean existing = world.getBlockEntity(p) instanceof BeaverStockpileBlockEntity;
        if (existing) {
            var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(p);
            // A real owned inventory is never abandoned or relocated merely
            // because access or a protection rule changed around it.
            if (c.id.equals(pile.colony())) return true;
            if (pile.colony() != null
                    || !world.getWorldBorder().contains(p)
                    || !BeaverEngineering.ALLOW_CHANGE.invoker().allow(world, p, c.id)) return false;
        }
        if (c.preparationFootprint == null || c.preparationFootprintSize != c.work.size()) {
            Set<Long> footprint = new HashSet<>();
            for (long cell : c.fill) footprint.add(column(BlockPos.fromLong(cell)));
            for (long cell : c.dam) footprint.add(column(BlockPos.fromLong(cell)));
            for (long cell : c.boundary) footprint.add(column(BlockPos.fromLong(cell)));
            for (var work : c.work) footprint.add(column(work.pos()));
            footprint.addAll(c.poolColumns);
            footprint.addAll(c.clearanceColumns);
            c.preparationFootprint = footprint;
            c.preparationFootprintSize = c.work.size();
        }
        if (!existing) {
            if (!BeaverEngineering.loaded(world, p.down())) return false;
            BlockState floor = world.getBlockState(p.down());
            var support = floor.getCollisionShape(world, p.down());
            if (!BeaverEngineering.naturalSoil(floor)
                    || support.isEmpty()
                    || support.getMax(Direction.Axis.Y) < .85
                    || !world.getFluidState(p.down()).isEmpty()) return false;
        }
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++)
                for (int y = 0; y < 2; y++) {
                    BlockPos q = p.add(x, y, z);
                    if (!BeaverEngineering.loaded(world, q)
                            || !world.getWorldBorder().contains(q)
                            || c.preparationFootprint.contains(column(q))) return false;
                    if (existing) continue;
                    if (!BeaverEngineering.canAlterNaturalBlock(world, q, c.id)) return false;
                    BlockState old = world.getBlockState(q);
                    if (!old.getFluidState().isEmpty() || !BeaverEngineering.isLightVegetation(old) || treeCell(old))
                        return false;
                }
        // A new pile cannot occupy another colony's staging space.
        for (var other : BeaverEngineering.state(world).colonies.values())
            if (!other.id.equals(c.id)
                    && other.stockpile != null
                    && Math.abs(other.stockpile.getX() - p.getX()) < 3
                    && Math.abs(other.stockpile.getZ() - p.getZ()) < 3
                    && Math.abs(other.stockpile.getY() - p.getY()) < 2) return false;
        if (hasApproach(world, p, Set.of())) return true;
        // Only already queued, tree-safe removal jobs can make an approach.
        // Never assume that a bank, dam or other support will be built first.
        Set<Long> cuts = safeLeadingAccessCuts(world, c, p);
        return !cuts.isEmpty() && hasApproach(world, p, cuts);
    }

    private static Set<Long> safeLeadingAccessCuts(ServerWorld world, BeaverEngineeringState.Colony c, BlockPos pile) {
        Set<Long> cuts = new HashSet<>();
        // Workers can execute approved access cuts even before a pile is chosen.
        // Preview only a small prefix; later jobs become visible as that queue moves.
        for (int i = c.workIndex; i < Math.min(c.work.size(), c.workIndex + 64); i++) {
            var target = c.work.get(i);
            BlockPos p = target.pos();
            if (target.kind() != BeaverEngineering.WorkKind.EXCAVATE
                    || !target.state().isAir()
                    || !BeaverEngineering.loaded(world, p)
                    || !BeaverEngineering.canAlterNaturalBlock(world, p, c.id)) break;
            BlockState old = world.getBlockState(p);
            if (old.isAir()) continue;
            if (!BeaverEngineering.naturalSoil(old)) break;
            boolean treeSafe = true;
            for (int y = 1; y <= BeaverTreeFelling.MAX_HEIGHT; y++) {
                BlockPos above = p.up(y);
                if (!BeaverEngineering.loaded(world, above)
                        || world.getBlockState(above).isIn(BlockTags.LOGS)) {
                    treeSafe = false;
                    break;
                }
            }
            if (!treeSafe) break;
            if (Math.abs(p.getX() - pile.getX()) <= 3
                    && Math.abs(p.getZ() - pile.getZ()) <= 3
                    && Math.abs(p.getY() - pile.getY()) <= 3) cuts.add(p.asLong());
        }
        return cuts;
    }

    private static boolean hasApproach(ServerWorld world, BlockPos pile, Set<Long> cuts) {
        Vec3d target = Vec3d.ofCenter(pile);
        Box reserved = new Box(
                pile.getX() - .5,
                pile.getY(),
                pile.getZ() - .5,
                pile.getX() + 1.5,
                pile.getY() + 1.75,
                pile.getZ() + 1.5);
        // Match the adult worker's actual stand-off goals, ignoring temporary
        // animal congestion. One usable bank ledge is enough; no flat pad is needed.
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                for (int y = -2; y <= 2; y++) {
                    if (x == 0 && z == 0) continue;
                    BlockPos p = pile.add(x, y, z);
                    if (!world.isInBuildLimit(p)
                            || !BeaverEngineering.loaded(world, p)
                            || !world.getWorldBorder().contains(p)) continue;
                    Vec3d feet;
                    if (!cuts.contains(p.asLong()) && world.getFluidState(p).isIn(FluidTags.WATER))
                        feet = new Vec3d(p.getX() + .5, p.getY() + .05, p.getZ() + .5);
                    else {
                        BlockPos below = p.down();
                        if (cuts.contains(below.asLong()) || !BeaverEngineering.loaded(world, below)) continue;
                        var floor = world.getBlockState(below).getCollisionShape(world, below);
                        if (floor.isEmpty() || floor.getMax(Direction.Axis.Y) < .25) continue;
                        feet = new Vec3d(p.getX() + .5, LandPathNodeMaker.getFeetY(world, p) + .01, p.getZ() + .5);
                    }
                    if (feet.squaredDistanceTo(target) > 6.25) continue;
                    Box body = BeaverContent.BEAVER.getDimensions().getBoxAt(feet.x, feet.y, feet.z);
                    if (body.expand(.45, 0, .45).intersects(reserved)) continue;
                    VoxelShape removed = VoxelShapes.empty();
                    for (long key : cuts) {
                        Box cut = new Box(BlockPos.fromLong(key));
                        if (cut.intersects(body)) removed = VoxelShapes.union(removed, VoxelShapes.cuboid(cut));
                    }
                    boolean clear = true;
                    VoxelShape bodyShape = VoxelShapes.cuboid(body);
                    for (VoxelShape obstacle : world.getBlockCollisions(null, body)) {
                        VoxelShape overlap = VoxelShapes.combineAndSimplify(obstacle, bodyShape, BooleanBiFunction.AND);
                        if (!overlap.isEmpty()
                                && (cuts.isEmpty()
                                        || VoxelShapes.matchesAnywhere(
                                                overlap, removed, BooleanBiFunction.ONLY_FIRST))) {
                            clear = false;
                            break;
                        }
                    }
                    if (clear) return true;
                }
        return false;
    }

    private static long column(BlockPos p) {
        return ((long) p.getX() << 32) ^ (p.getZ() & 0xffffffffL);
    }
}
