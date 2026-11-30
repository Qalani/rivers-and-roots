package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.ItemEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ChunkLevelType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/** Real full-width collision, unobstructed entrances, safe legacy expansion and one-item teardown. */
public final class BeaverLodgeMultiblockGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final Set<BlockPos> DENIED = new HashSet<>();
    private static boolean permissionsInstalled;

    private static void permissions() {
        if (permissionsInstalled) return;
        permissionsInstalled = true;
        BeaverEngineering.ALLOW_CHANGE.register((world, pos, colony) -> !DENIED.contains(pos));
    }

    private static void site(TestContext context, BlockPos core, Direction facing) {
        var world = context.getWorld();
        for (int x = -5; x <= 5; x++)
            for (int z = -5; z <= 5; z++)
                for (int y = -1; y <= 3; y++)
                    world.setBlockState(core.add(x, y, z), (y < 0 ? Blocks.DIRT : Blocks.AIR).getDefaultState(), FLAGS);
        world.setBlockState(
                core, BeaverStructures.LODGE.getDefaultState().with(BeaverLodgeBlock.FACING, facing), FLAGS);
    }

    private static BlockPos side(BlockPos core, Direction facing) {
        for (int part = 1; part < BeaverLodgeGeometry.PART_COUNT; part++) {
            BlockPos offset = BeaverLodgeGeometry.offset(part, facing);
            if (BeaverLodgeGeometry.hasPart(part) && offset.getY() == 0 && offset.getX() != 0) return core.add(offset);
        }
        throw new IllegalStateException("The fitted lodge needs real side-wall cells");
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_fitted_cells",
            skyAccess = true,
            tickLimit = 40)
    public void fittedLiningUsesRealNeighbourCellsAndLeavesAllFourEntrancesWalkable(TestContext context) {
        var world = context.getWorld();
        int index = 0;
        for (Direction facing : Direction.Type.HORIZONTAL) {
            BlockPos core = context.getAbsolutePos(new BlockPos(10 + (index % 2) * 16, 4, 10 + (index++ / 2) * 16));
            site(context, core, facing);
            context.assertTrue(
                    BeaverLodgeBlock.tryAssemble(world, core, null), "A clear loaded footprint assembles in " + facing);
            context.assertTrue(
                    world.getBlockState(core).get(BeaverLodgeBlock.ASSEMBLED),
                    "The original core records completed expansion");
            int pieces = 0;
            for (int part = 0; part < BeaverLodgeGeometry.PART_COUNT; part++)
                if (BeaverLodgeGeometry.hasPart(part)) {
                    BlockPos pos = core.add(BeaverLodgeGeometry.offset(part, facing));
                    var state = world.getBlockState(pos);
                    context.assertTrue(
                            state.isOf(BeaverStructures.LODGE)
                                    && state.get(BeaverLodgeBlock.PART) == part
                                    && BeaverLodgeBlock.corePos(state, pos).equals(core),
                            "Each placed cell resolves to the correct core");
                    Box box = state.getCollisionShape(world, pos).getBoundingBox();
                    context.assertTrue(
                            box.minX >= 0
                                    && box.maxX <= 1
                                    && box.minY >= 0
                                    && box.maxY <= 1
                                    && box.minZ >= 0
                                    && box.maxZ <= 1,
                            "Every collision partition is entirely in its actual host block");
                    pieces++;
                }
            context.assertTrue(
                    pieces == BeaverLodgeGeometry.physicalPartCount() && pieces > 9,
                    "Walls and the upper vault occupy multiple genuine blocks");
            var worker = BeaverContent.BEAVER.create(world);
            Vec3d center = Vec3d.of(core).add(.5, 1 / 16.0, .5);
            for (int step = 0; step <= 48; step++) {
                Vec3d feet = center.add(Vec3d.of(facing.getVector()).multiply(2.4 - step * .05));
                worker.setPosition(feet);
                context.assertTrue(
                        world.isSpaceEmpty(worker),
                        "The adult body crosses the expanded " + facing + " entrance without clipping");
            }
            Vec3d eye = center.add(0, .4, 0);
            for (var type : new RaycastContext.ShapeType[] {
                RaycastContext.ShapeType.COLLIDER, RaycastContext.ShapeType.VISUAL, RaycastContext.ShapeType.OUTLINE
            }) {
                var exit = world.raycast(new RaycastContext(
                        eye,
                        eye.add(Vec3d.of(facing.getVector()).multiply(2.4)),
                        type,
                        RaycastContext.FluidHandling.NONE,
                        ShapeContext.absent()));
                context.assertTrue(
                        exit.getType() == HitResult.Type.MISS,
                        "Camera and collision queries can leave the open doorway");
                for (Direction wall : new Direction[] {
                    facing.rotateYClockwise(), facing.rotateYCounterclockwise(), facing.getOpposite()
                }) {
                    var hit = world.raycast(new RaycastContext(
                            eye,
                            eye.add(Vec3d.of(wall.getVector()).multiply(2)),
                            type,
                            RaycastContext.FluidHandling.NONE,
                            ShapeContext.absent()));
                    context.assertTrue(
                            hit.getType() == HitResult.Type.BLOCK
                                    && !hit.getBlockPos().equals(core)
                                    && world.getBlockState(hit.getBlockPos()).isOf(BeaverStructures.LODGE)
                                    && BeaverLodgeBlock.corePos(
                                                    world.getBlockState(hit.getBlockPos()), hit.getBlockPos())
                                            .equals(core),
                            "The " + wall + " mud wall follows the broad timber shell, beyond the old center block");
                    context.assertTrue(
                            hit.getPos().distanceTo(eye) > .52, "The former vertical center walls are absent");
                }
            }
            worker.discard();
        }
        System.out.println("RR_BEAVER_LODGE_MULTIBLOCK facings=4 parts=" + BeaverLodgeGeometry.physicalPartCount()
                + " localCollision=true openEntrances=true centralWallsRemoved=true");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_safe_migration",
            skyAccess = true,
            tickLimit = 40)
    public void oldLodgesWaitForAnUnprotectedLoadedFootprintAndKeepTheSameColony(TestContext context) {
        permissions();
        var world = context.getWorld();
        BlockPos core = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, core, Direction.NORTH);
        var data = BeaverEngineering.state(world);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), core.north(6), null, world.getTime());
        colony.lodge = core;
        colony.phase = BeaverEngineeringState.Phase.ESTABLISHED;
        colony.workIndex = 7;
        colony.engineeringStarted = true;
        data.colonies.put(colony.id, colony);
        BlockPos blocked = side(core, Direction.NORTH);
        world.setBlockState(blocked, Blocks.OBSIDIAN.getDefaultState(), FLAGS);
        try {
            context.assertFalse(
                    BeaverLodgeBlock.tryAssemble(world, core, colony.id),
                    "A player block prevents migration instead of being overwritten");
            context.assertTrue(
                    !world.getBlockState(core).get(BeaverLodgeBlock.ASSEMBLED)
                            && world.getBlockState(blocked).isOf(Blocks.OBSIDIAN),
                    "The existing usable legacy room and the exact obstructing block remain intact");
            world.setBlockState(blocked, Blocks.AIR.getDefaultState(), FLAGS);
            DENIED.add(blocked);
            context.assertFalse(
                    BeaverLodgeBlock.tryAssemble(world, core, colony.id),
                    "A protection veto on one companion prevents the complete transition");
            context.assertTrue(
                    world.getBlockState(blocked).isAir()
                            && !world.getBlockState(core).get(BeaverLodgeBlock.ASSEMBLED),
                    "A rejected preflight leaves no partial walls");
            DENIED.remove(blocked);
            context.assertTrue(
                    BeaverLodgeBlock.tryAssemble(world, core, colony.id),
                    "The same saved lodge expands after the obstacle and permission denial are removed");
            context.assertTrue(
                    colony.lodge.equals(core)
                            && colony.workIndex == 7
                            && colony.phase == BeaverEngineeringState.Phase.ESTABLISHED
                            && colony.engineeringStarted
                            && BeaverEngineering.lodge(world, colony.id).equals(core),
                    "Migration preserves colony identity, progress, phase and the inhabited room's position");
            // Explicitly prepare one distant fixture chunk. The production migration
            // itself must not acquire the absent neighbour across its eastern edge.
            int cx = (core.getX() >> 4) + 512, cz = (core.getZ() >> 4) + 512;
            world.getChunk(cx, cz);
            BlockPos edge = new BlockPos((cx << 4) + 15, core.getY(), (cz << 4) + 8);
            world.setBlockState(edge, BeaverStructures.LODGE.getDefaultState(), FLAGS);
            context.assertTrue(
                    world.getChunkManager().getWorldChunk(cx + 1, cz) == null,
                    "The adjacent fixture chunk starts unavailable");
            context.assertFalse(
                    BeaverLodgeBlock.tryAssemble(world, edge, null),
                    "A lodge straddling an unloaded chunk waits for it");
            context.assertTrue(
                    world.getChunkManager().getWorldChunk(cx + 1, cz) == null
                            && !world.getBlockState(edge).get(BeaverLodgeBlock.ASSEMBLED),
                    "The migration check does not synchronously load its neighbour or partially expand");
            world.setBlockState(edge, Blocks.AIR.getDefaultState(), FLAGS);
            BlockPos justInside = edge.west();
            world.setBlockState(justInside, BeaverStructures.LODGE.getDefaultState(), FLAGS);
            context.assertTrue(
                    BeaverLodgeBlock.tryAssemble(world, justInside, null),
                    "A complete available footprint can assemble immediately inside the chunk boundary");
            context.assertTrue(
                    world.getChunkManager().getWorldChunk(cx + 1, cz) == null,
                    "The lodge's own part writes notify loaded neighbors without fetching the absent chunk just beyond its footprint");
            world.setBlockState(justInside, Blocks.AIR.getDefaultState(), FLAGS);
            context.assertTrue(
                    world.getChunkManager().getWorldChunk(cx + 1, cz) == null,
                    "Cleaning the same real companion cells also leaves the absent neighboring chunk unloaded");
            System.out.println(
                    "RR_BEAVER_LODGE_MIGRATION playerBlocksPreserved=true permissionsHonoured=true sameColony=true noChunkLoads=true");
            context.complete();
        } finally {
            DENIED.remove(blocked);
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_single_drop",
            skyAccess = true,
            tickLimit = 40)
    public void breakingACompanionDropsOneLodgeAndCleansOnlyItsOwnParts(TestContext context) {
        var world = context.getWorld();
        BlockPos core = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, core, Direction.WEST);
        context.assertTrue(
                BeaverLodgeBlock.tryAssemble(world, core, null), "The complete lodge is present before teardown");
        BlockPos wall = side(core, Direction.WEST), outside = core.east(3);
        world.setBlockState(outside, Blocks.GOLD_BLOCK.getDefaultState(), FLAGS);
        context.assertTrue(world.breakBlock(wall, true), "Normal world breaking can target the real side wall");
        context.assertTrue(world.getBlockState(core).isAir(), "Breaking a wall removes its owning core");
        for (int part = 1; part < BeaverLodgeGeometry.PART_COUNT; part++) {
            BlockPos pos = core.add(BeaverLodgeGeometry.offset(part, Direction.WEST));
            context.assertFalse(
                    world.getBlockState(pos).isOf(BeaverStructures.LODGE),
                    "The original structure leaves no detached collision parts");
        }
        int count = world
                .getEntitiesByClass(
                        ItemEntity.class,
                        new Box(core).expand(4),
                        e -> e.isAlive() && e.getStack().isOf(BeaverStructures.LODGE.asItem()))
                .stream()
                .mapToInt(e -> e.getStack().getCount())
                .sum();
        context.assertTrue(
                count == 1 && world.getBlockState(outside).isOf(Blocks.GOLD_BLOCK),
                "Exactly one lodge item drops and unrelated blocks survive");
        System.out.println("RR_BEAVER_LODGE_TEARDOWN drops=1 allOwnedPartsRemoved=true unrelatedBlockPreserved=true");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_multiblock_navigation",
            skyAccess = true,
            tickLimit = 500)
    public void injuredResidentsNavigateAcrossTheActualFittedFloorBeforeEnteringAndResting(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        var workers = new ArrayList<BeaverEntity>();
        var colonies = new ArrayList<BeaverEngineeringState.Colony>();
        int index = 0;
        for (Direction facing : Direction.Type.HORIZONTAL) {
            BlockPos core = context.getAbsolutePos(new BlockPos(10 + (index % 2) * 16, 4, 10 + (index++ / 2) * 16));
            site(context, core, facing);
            context.assertTrue(
                    BeaverLodgeBlock.tryAssemble(world, core, null),
                    "The complete fitted lodge exists before its resident approaches");
            var colony =
                    new BeaverEngineeringState.Colony(UUID.randomUUID(), core.offset(facing, 5), null, world.getTime());
            colony.lodge = core;
            colony.phase = BeaverEngineeringState.Phase.ABANDONED;
            data.colonies.put(colony.id, colony);
            colonies.add(colony);
            var worker = BeaverContent.BEAVER.create(world);
            worker.setColony(colony.id);
            worker.setHealth(1);
            Vec3d start = Vec3d.of(core)
                    .add(.5, 0, .5)
                    .add(Vec3d.of(facing.getVector()).multiply(4.0))
                    .add(Vec3d.of(facing.rotateYClockwise().getVector()).multiply(.6));
            worker.setPosition(start);
            context.assertTrue(
                    world.isSpaceEmpty(worker) && world.spawnEntity(worker),
                    "A real injured resident starts beyond direct doorway steering");
            workers.add(worker);
        }
        context.addInstantFinalTask(() -> {
            for (int n = 0; n < workers.size(); n++) {
                var worker = workers.get(n);
                BlockPos core = colonies.get(n).lodge;
                context.assertTrue(
                        worker.getPos().squaredDistanceTo(Vec3d.of(core).add(.5, 1 / 16.0, .5)) < .22 * .22
                                && worker.activity() == BeaverEntity.RESTING
                                && worker.getHealth() > 1
                                && world.isSpaceEmpty(worker),
                        "Real A* and movement cross the multi-cell floor and reach the unchanged resting position: "
                                + worker.getPos() + ", activity=" + worker.activity());
            }
            workers.forEach(BeaverEntity::discard);
            colonies.forEach(colony -> data.colonies.remove(colony.id));
            System.out.println(
                    "RR_BEAVER_FITTED_LODGE_ENTRY facings=4 physicalNavigation=true enteredAndHealing=true noTeleports=true");
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_neighbour_ownership",
            skyAccess = true,
            tickLimit = 40)
    public void replacingAWallPreservesThePlayerReplacementAndAnAdjacentIndependentLodge(TestContext context) {
        var world = context.getWorld();
        BlockPos core = context.getAbsolutePos(new BlockPos(18, 4, 20));
        site(context, core, Direction.NORTH);
        BlockPos neighbour = core.east(3);
        world.setBlockState(neighbour, BeaverStructures.LODGE.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverLodgeBlock.tryAssemble(world, core, null) && BeaverLodgeBlock.tryAssemble(world, neighbour, null),
                "Two touching but disjoint lodge footprints assemble independently");
        context.assertFalse(
                BeaverLodgeBlock.canAssembleAt(world, core.east(2), Direction.NORTH, null),
                "An overlapping third footprint cannot adopt another lodge's parts");
        BlockPos replaced = side(core, Direction.NORTH);
        world.setBlockState(replaced, Blocks.GOLD_BLOCK.getDefaultState(), Block.NOTIFY_ALL);
        context.assertTrue(
                world.getBlockState(replaced).isOf(Blocks.GOLD_BLOCK)
                        && world.getBlockState(core).isAir(),
                "Replacing a wall removes its original lodge while retaining the exact new player block");
        for (int part = 0; part < BeaverLodgeGeometry.PART_COUNT; part++)
            if (BeaverLodgeGeometry.hasPart(part)) {
                BlockPos pos = neighbour.add(BeaverLodgeGeometry.offset(part, Direction.NORTH));
                var actual = world.getBlockState(pos);
                context.assertTrue(
                        actual.isOf(BeaverStructures.LODGE)
                                && BeaverLodgeBlock.corePos(actual, pos).equals(neighbour),
                        "The neighbouring lodge keeps every one of its own parts");
            }
        int drops = world
                .getEntitiesByClass(
                        ItemEntity.class,
                        new Box(core).expand(4),
                        e -> e.isAlive() && e.getStack().isOf(BeaverStructures.LODGE.asItem()))
                .stream()
                .mapToInt(e -> e.getStack().getCount())
                .sum();
        context.assertTrue(drops == 1, "Only the dismantled lodge drops an item");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_deferred_teardown",
            skyAccess = true,
            tickLimit = 240)
    public void aWallBrokenAcrossAnUnloadedBoundaryPersistsOneDeferredDismantleWithoutLoadingTheCore(
            TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        int cx = (origin.getX() >> 4) + 640, cz = (origin.getZ() >> 4) + 640;
        world.getChunk(cx, cz);
        BlockPos core = new BlockPos((cx + 1) << 4, 80, (cz << 4) + 8);
        int west = -1;
        for (int part = 1; part < BeaverLodgeGeometry.PART_COUNT; part++)
            if (BeaverLodgeGeometry.offset(part, Direction.NORTH).equals(new BlockPos(-1, 0, 0))) west = part;
        context.assertTrue(
                west >= 0 && world.getChunkManager().getWorldChunk(cx + 1, cz) == null,
                "Only the companion's fixture chunk is loaded");
        BlockPos piece = core.west();
        world.setBlockState(
                piece,
                BeaverStructures.LODGE
                        .getDefaultState()
                        .with(BeaverLodgeBlock.PART, west)
                        .with(BeaverLodgeBlock.ASSEMBLED, true),
                FLAGS);
        // Ordinary World.breakBlock unconditionally performs vanilla six-neighbor
        // notifications, which themselves fetch an absent edge chunk. The separate
        // survival break test covers normal drops; this controlled replacement
        // isolates our lifecycle callback and its no-chunk-loading obligation.
        context.assertTrue(
                world.setBlockState(piece, Blocks.AIR.getDefaultState(), FLAGS),
                "A controlled removal invokes the loaded companion's ordinary lifecycle callback");
        context.assertTrue(
                world.getChunkManager().getWorldChunk(cx + 1, cz) == null
                        && data.pendingLodgeDismantles.containsKey(core.asLong()),
                "Breaking does not load the core chunk and records one deferred structural removal");
        var restored = BeaverEngineeringState.readNbt(
                data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
        context.assertTrue(
                restored.pendingLodgeDismantles
                        .get(core.asLong())
                        .equals(data.pendingLodgeDismantles.get(core.asLong())),
                "The exact facing and one-drop intention survive saved-world reload");
        context.assertTrue(
                restored.pendingLodgeDismantles.get(core.asLong()).drop(),
                "The saved survival removal requests its one real drop");
        data.pendingLodgeDismantles.put(core.asLong(), restored.pendingLodgeDismantles.get(core.asLong()));
        // A merely FULL remote fixture chunk is not entity-tracked. Explicitly
        // activate it only after the production no-load checks, so an actual
        // dropped item can enter the world's queryable entity collection.
        world.setChunkForced(cx + 1, cz, true);
        // Minecraft's entity-ticking future requires the surrounding radius-two
        // region. Prepare that test-only region now, never during the no-load phase.
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) world.getChunk(cx + 1 + dx, cz + dz);
        world.setBlockState(core.down(), Blocks.DIRT.getDefaultState(), FLAGS);
        boolean[] removed = {false};
        context.addInstantFinalTask(() -> {
            var loaded = world.getChunkManager().getWorldChunk(cx + 1, cz);
            context.assertTrue(
                    loaded != null
                            && loaded.getLevelType() == ChunkLevelType.ENTITY_TICKING
                            && world.isChunkLoaded(ChunkPos.toLong(cx + 1, cz)),
                    "The explicitly activated fixture is ready to track actual item entities before teardown: chunk="
                            + (loaded == null ? "absent" : loaded.getLevelType()));
            if (!removed[0]) {
                world.setBlockState(
                        core, BeaverStructures.LODGE.getDefaultState().with(BeaverLodgeBlock.ASSEMBLED, true), FLAGS);
                context.assertFalse(
                        BeaverLodgeBlock.tryAssemble(world, core, null),
                        "When the original core loads it is dismantled instead of recreating the broken wall");
                context.assertTrue(
                        world.getBlockState(core).isAir() && !data.pendingLodgeDismantles.containsKey(core.asLong()),
                        "The completed request retires after its actual removal");
                BeaverLodgeBlock.tryAssemble(world, core, null);
                removed[0] = true;
            }
            int drops = world
                    .getEntitiesByClass(
                            ItemEntity.class,
                            new Box(core).expand(3),
                            e -> e.isAlive() && e.getStack().isOf(BeaverStructures.LODGE.asItem()))
                    .stream()
                    .mapToInt(e -> e.getStack().getCount())
                    .sum();
            context.assertTrue(
                    drops == 1,
                    "A repeated load/assembly request cannot duplicate the one delayed lodge drop: drops=" + drops
                            + ", core=" + world.getBlockState(core) + ", pending="
                            + data.pendingLodgeDismantles.containsKey(core.asLong())
                            + ", allVisibleItems="
                            + world.getEntitiesByClass(ItemEntity.class, new Box(core).expand(8), e -> e.isAlive())
                                    .size()
                            + ", tileDrops="
                            + world.getGameRules().getBoolean(net.minecraft.world.GameRules.DO_TILE_DROPS));
            world.setChunkForced(cx + 1, cz, false);
            System.out.println(
                    "RR_BEAVER_LODGE_DEFERRED_TEARDOWN coreNotLoadedByRemoval=true savedRequest=true realDrops=" + drops
                            + " requestRetired=true");
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_assembled_repair",
            skyAccess = true,
            tickLimit = 40)
    public void rotatingAnAlreadyAssembledCoreRebuildsItsExactPartsWithoutDroppingOrLosingTheLodge(
            TestContext context) {
        var world = context.getWorld();
        BlockPos core = context.getAbsolutePos(new BlockPos(20, 4, 20));
        site(context, core, Direction.NORTH);
        context.assertTrue(
                BeaverLodgeBlock.tryAssemble(world, core, null), "The original facing is completely assembled");
        var rotated = world.getBlockState(core).with(BeaverLodgeBlock.FACING, Direction.EAST);
        context.assertTrue(
                world.setBlockState(core, rotated, FLAGS)
                        && world.getBlockState(core).get(BeaverLodgeBlock.ASSEMBLED),
                "A real same-block facing change retains the saved assembled flag and retires old-facing parts");
        context.assertTrue(
                BeaverLodgeBlock.tryAssemble(world, core, null),
                "Repairing an already-assembled core succeeds without requiring a changed core write");
        for (int part = 0; part < BeaverLodgeGeometry.PART_COUNT; part++)
            if (BeaverLodgeGeometry.hasPart(part)) {
                BlockPos pos = core.add(BeaverLodgeGeometry.offset(part, Direction.EAST));
                var state = world.getBlockState(pos);
                context.assertTrue(
                        state.isOf(BeaverStructures.LODGE)
                                && state.get(BeaverLodgeBlock.PART) == part
                                && state.get(BeaverLodgeBlock.FACING) == Direction.EAST
                                && BeaverLodgeBlock.corePos(state, pos).equals(core),
                        "Every repaired piece belongs to the unchanged core in its new facing");
            }
        context.assertTrue(
                BeaverLodgeBlock.tryAssemble(world, core, null), "A subsequent scheduled repair is idempotent");
        context.assertTrue(
                world.getEntitiesByClass(
                                ItemEntity.class,
                                new Box(core).expand(4),
                                e -> e.isAlive() && e.getStack().isOf(BeaverStructures.LODGE.asItem()))
                        .isEmpty(),
                "A facing repair never destroys or duplicates the lodge item");
        context.complete();
    }
}
