package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** Physical regressions for small adaptive pools, real footings and finite failed alternatives. */
public final class BeaverFlexiblePondGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_flexible_bend",
            skyAccess = true,
            tickLimit = 200)
    public void aSmallPoolFollowsTheExistingBendAndBuildsAContainedHome(TestContext context) {
        var world = context.getWorld();
        BlockPos anchor = new BlockPos(4_610_000, 64, 4_610_000);
        prepare(world, anchor, Fixture.BEND);
        var colony = colony(world, anchor);
        var planner = finish(context, world, colony);
        context.assertTrue(
                !planner.failed(), "An ordinary bending river admits a compact physical plan: " + planner.reason());
        context.assertTrue(
                planner.attemptCount() == 1 && colony.surfaceY == anchor.getY() + 1,
                "The preferred option uses a modest one-block rise rather than requiring a broad two-block reservoir");
        context.assertTrue(
                colony.fill.stream()
                        .map(BlockPos::fromLong)
                        .anyMatch(p -> p.getX() >= anchor.getX() + 5 && p.getZ() < anchor.getZ() - 12),
                "The new water follows the existing eastward river bend");
        context.assertTrue(
                colony.fill.stream().map(BlockPos::fromLong).allMatch(p -> p.getSquaredDistance(anchor) < 35L * 35),
                "The first useful habitat remains compact instead of demanding the full survey radius");
        assertBuildsPhysicalHome(context, world, colony);
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_flexible_existing_pool",
            skyAccess = true,
            tickLimit = 200)
    public void existingWaterCanBeUsedWhenRaisingItWouldIntersectAPlayerBank(TestContext context) {
        var world = context.getWorld();
        BlockPos anchor = new BlockPos(4_612_000, 64, 4_612_000);
        prepare(world, anchor, Fixture.LEVEL_BANK);
        BlockPos protectedBank = anchor.east(5).north(10);
        world.setBlockState(protectedBank, Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
        var colony = colony(world, anchor);
        var planner = finish(context, world, colony);
        context.assertTrue(
                !planner.failed(),
                "A protected spot in the flood margin still leaves a usable existing pool: " + planner.reason());
        context.assertTrue(
                planner.attemptCount() > 1 && colony.surfaceY == anchor.getY(),
                "Failed raised options must lead to a finite same-anchor option at the original river level");
        context.assertTrue(
                colony.fill.isEmpty(), "A useful connected pool does not need artificial extra water to qualify");
        context.assertTrue(
                colony.work.stream().noneMatch(w -> w.pos().equals(protectedBank)),
                "The successful lower option preserves the player's bank instead of demolishing the obstruction");
        assertBuildsPhysicalHome(context, world, colony);
        context.assertTrue(
                world.getBlockState(protectedBank).isOf(Blocks.OAK_PLANKS),
                "The existing player block is physically unchanged");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_flexible_deep_footings",
            skyAccess = true,
            tickLimit = 200)
    public void aRealDeepRiverBedSupportsTheDamAndSurvivesSavedPlanRoundTrip(TestContext context) {
        var world = context.getWorld();
        BlockPos anchor = new BlockPos(4_614_000, 64, 4_614_000);
        prepare(world, anchor, Fixture.DEEP_RIVER);
        var colony = colony(world, anchor);
        var planner = finish(context, world, colony);
        context.assertTrue(
                !planner.failed(),
                "An eight-block-deep actual bed must not be mistaken for missing terrain: " + planner.reason());
        context.assertTrue(
                colony.work.stream()
                        .anyMatch(w -> w.kind() == BeaverEngineering.WorkKind.DAM
                                && w.pos().getY() <= anchor.getY() - 7),
                "The deep dam starts on its measured bed rather than floating two blocks below the entrance");
        var data = BeaverEngineering.state(world);
        data.colonies.put(colony.id, colony);
        try {
            var restored = BeaverEngineeringState.readNbt(
                            data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager())
                    .colonies
                    .get(colony.id);
            context.assertTrue(
                    restored != null
                            && restored.work.equals(colony.work)
                            && restored.boundary.equals(colony.boundary)
                            && restored.dam.equals(colony.dam),
                    "Saving retains every deep footing, retaining face and ordered construction target");
        } finally {
            data.colonies.remove(colony.id);
        }
        assertBuildsPhysicalHome(context, world, colony);
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_flexible_bank_cavity",
            skyAccess = true,
            tickLimit = 200)
    public void aHiddenOpeningBelowAnIntactBankGetsASupportedMudSeal(TestContext context) {
        var world = context.getWorld();
        BlockPos anchor = new BlockPos(4_616_000, 64, 4_616_000);
        prepare(world, anchor, Fixture.HIGH_BANK);
        BlockPos opening = anchor.east(3).north(6);
        for (int x = 0; x <= 2; x++)
            for (int y = -1; y <= 0; y++)
                world.setBlockState(opening.east(x).up(y), Blocks.AIR.getDefaultState(), FLAGS);
        var colony = colony(world, anchor);
        var planner = finish(context, world, colony);
        context.assertTrue(
                !planner.failed(),
                "A bank with a repairable underside opening gets engineered instead of rejected: " + planner.reason());
        context.assertTrue(
                colony.work.stream()
                                .anyMatch(w ->
                                        w.pos().equals(opening) && w.state().isOf(BeaverStructures.REINFORCED_MUD))
                        && colony.work.stream()
                                .anyMatch(w -> w.pos().equals(opening.down())
                                        && w.state().isOf(BeaverStructures.REINFORCED_MUD)),
                "The planner fills both the wetted opening and its missing footing below the intact crest");
        assertBuildsPhysicalHome(context, world, colony);
        context.assertTrue(
                world.getBlockState(opening).isOf(BeaverStructures.REINFORCED_MUD)
                        && world.getBlockState(opening.down()).isOf(BeaverStructures.REINFORCED_MUD),
                "Both parts of the repair exist as real supported mud after construction");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_flexible_low_bank",
            skyAccess = true,
            tickLimit = 200)
    public void lowWetlandHollowsReceiveSupportedBanksAndAUsableLodgeApproach(TestContext context) {
        var world = context.getWorld();
        BlockPos anchor = new BlockPos(4_618_000, 64, 4_618_000);
        prepare(world, anchor, Fixture.LOW_HOLLOW);
        var colony = colony(world, anchor);
        var planner = finish(context, world, colony);
        context.assertTrue(
                !planner.failed(),
                "Beavers can raise a low wetland shoulder and grade its approach: " + planner.reason());
        Map<Long, Integer> banks = new HashMap<>();
        for (var work : colony.work)
            if (work.kind() == BeaverEngineering.WorkKind.BANK && work.state().isOf(BeaverStructures.REINFORCED_MUD))
                banks.merge(column(work.pos()), 1, Integer::sum);
        context.assertTrue(
                banks.values().stream().anyMatch(n -> n >= 4),
                "Acceptance includes several actual supported mud layers, rather than changing a label on an unusable low bank");
        assertBuildsPhysicalHome(context, world, colony);
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_flexible_tree_footprint",
            skyAccess = true,
            tickLimit = 200)
    public void removableNaturalTreesCanOverlapEarthworksWithoutBecomingAnInstantBlockReplacement(TestContext context) {
        var world = context.getWorld();
        BlockPos anchor = new BlockPos(4_622_000, 64, 4_622_000);
        prepare(world, anchor, Fixture.LEVEL_BANK);
        var baseline = colony(world, anchor);
        var initial = finish(context, world, baseline);
        context.assertFalse(initial.failed(), "The control river has a concrete supported plan");
        // Choose a required retaining job, not the new optional dry access brace:
        // a tree legitimately moves an optional ramp, but never excuses overwriting a trunk.
        BlockPos root = baseline.work.stream()
                .filter(w -> w.kind() != BeaverEngineering.WorkKind.ACCESS
                        && w.state().isOf(BeaverStructures.REINFORCED_MUD)
                        && world.getBlockState(w.pos()).isAir()
                        && world.getBlockState(w.pos().down()).isOf(Blocks.DIRT))
                .map(BeaverEngineering.WorkTarget::pos)
                .findFirst()
                .orElse(null);
        context.assertTrue(root != null, "The planned bank contains a real tree-growing soil column");
        for (int y = 0; y < 4; y++) world.setBlockState(root.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                world.setBlockState(
                        root.add(x, 4, z),
                        Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                        FLAGS);
        context.assertTrue(
                dev.riversandroots.beaver.BeaverTreeFelling.clearableTreeCell(world, root),
                "This is one safely removable natural rooted tree");
        context.assertTrue(
                root.equals(dev.riversandroots.beaver.BeaverTreeFelling.rootForWorkCell(world, root.add(2, 4, 2))),
                "A broad oak canopy corner five leaf links from its trunk is associated with the same rooted tree");
        BlockPos looseLeaf = root.add(6, 4, 0);
        world.setBlockState(looseLeaf, Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true), FLAGS);
        context.assertTrue(
                dev.riversandroots.beaver.BeaverTreeFelling.rootForWorkCell(world, looseLeaf) == null
                        && BeaverEngineering.isLightVegetation(world.getBlockState(looseLeaf)),
                "An isolated natural foliage remnant stays ordinary light clearance rather than becoming an impossible tree-felling prerequisite");
        var wooded = colony(world, anchor);
        var planner = finish(context, world, wooded);
        context.assertFalse(
                planner.failed(),
                "A natural tree inside real construction work is accepted for prior felling: " + planner.reason());
        var treeJob = wooded.work.stream()
                .filter(w -> w.pos().equals(root))
                .findFirst()
                .orElse(null);
        context.assertTrue(
                treeJob != null, "The committed construction footprint still includes the tree's actual position");
        context.assertFalse(
                BeaverSettlementPlanner.canWork(treeJob, world.getBlockState(root)),
                "The real executor cannot overwrite that trunk; it must first be felled through the separate prerequisite");
        context.assertTrue(
                world.getBlockState(root).isOf(Blocks.OAK_LOG),
                "Previewing the accepted wooded plan changes no tree blocks");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_flexible_finite_failure",
            skyAccess = true,
            tickLimit = 200)
    public void missingBedAndHardConstructionStillFailWithoutRestartingForever(TestContext context) {
        var world = context.getWorld();
        BlockPos anchor = new BlockPos(4_620_000, 64, 4_620_000);
        prepare(world, anchor, Fixture.NO_FOOTING);
        var colony = colony(world, anchor);
        var planner = finish(context, world, colony);
        context.assertTrue(
                planner.failed() && planner.attemptCount() == 6,
                "A river with no measured supporting bed exhausts exactly the finite profile list");
        context.assertTrue(
                colony.work.isEmpty() && colony.fill.isEmpty(),
                "Exhausted alternatives commit no partial construction or fill");
        context.assertTrue(
                world.getBlockState(anchor.down(7)).isOf(Blocks.WATER),
                "Planning never invents a solid fallback footing in the real water");
        context.assertTrue(
                planner.step(37) == 0 && planner.done(),
                "A completed failure cannot silently start another survey loop");
        BlockPos built = anchor.east(256);
        prepare(world, built, Fixture.LEVEL_BANK);
        BlockPos beam = built.east().up();
        world.setBlockState(beam, Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
        var protectedColony = colony(world, built);
        var protectedPlanner = finish(context, world, protectedColony);
        context.assertTrue(
                protectedPlanner.failed() && protectedColony.work.isEmpty() && protectedColony.fill.isEmpty(),
                "A hard player structure crossing this exact dam anchor is still rejected without work being committed");
        context.assertTrue(
                world.getBlockState(beam).isOf(Blocks.OAK_PLANKS), "The hard build remains physically intact");
        context.complete();
    }

    private static BeaverEngineeringState.Colony colony(ServerWorld world, BlockPos anchor) {
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        colony.directionChosen = true;
        colony.upstream = Direction.NORTH;
        return colony;
    }

    private static BeaverPondPlanner finish(
            TestContext context, ServerWorld world, BeaverEngineeringState.Colony colony) {
        var planner = new BeaverPondPlanner(world, colony);
        for (int n = 0; n < 8000 && !planner.done(); n++) {
            int used = planner.step(37);
            context.assertTrue(used >= 0 && used <= 37, "Each planning step respects its finite caller work allowance");
        }
        context.assertTrue(
                planner.done(),
                "All same-anchor alternatives terminate within the finite work allowance: " + planner.progressNotice());
        context.assertTrue(
                planner.attemptCount() >= 1 && planner.attemptCount() <= 6,
                "No hidden unbounded profile retry is allowed");
        return planner;
    }

    private static void assertBuildsPhysicalHome(
            TestContext context, ServerWorld world, BeaverEngineeringState.Colony colony) {
        context.assertTrue(
                colony.phase == BeaverEngineeringState.Phase.BUILDING
                        && !colony.dam.isEmpty()
                        && !colony.boundary.isEmpty(),
                "An accepted habitat has concrete dam, retaining boundary and construction work");
        Map<Long, BlockState> originalWater = new HashMap<>();
        var originalBank = BeaverBankMaterials.liveSurvey(world, colony.anchor.getY());
        Map<Long, Boolean> shallowReclamation = new HashMap<>();
        for (var work : colony.work)
            if (work.state().isOf(BeaverStructures.REINFORCED_MUD)) {
                boolean allowed = BeaverBankMaterials.allowsMud(
                        work.pos().getX(), work.pos().getZ(), originalBank);
                context.assertTrue(
                        allowed,
                        "Every planned mud layer, including layers above the old waterline, obeys original shoreline and water-depth limits");
                shallowReclamation.put(work.pos().asLong(), allowed);
            }
        for (var work : colony.work) {
            BlockState old = world.getBlockState(work.pos());
            if (old.getFluidState().isIn(FluidTags.WATER))
                originalWater.put(work.pos().asLong(), old);
            context.assertTrue(
                    BeaverSettlementPlanner.canWork(work, old),
                    "Every ordered transition is executable by the real work rules: " + work);
            context.assertTrue(
                    !BeaverEngineering.knownPlayerBuild(world, work.pos()),
                    "No construction target replaces a protected structure");
            world.setBlockState(work.pos(), work.state(), FLAGS);
        }
        for (long value : colony.fill) {
            BlockPos p = BlockPos.fromLong(value);
            BlockState old = world.getBlockState(p);
            context.assertTrue(
                    old.isAir() || old.isReplaceable() || old.getFluidState().isIn(FluidTags.WATER),
                    "Every new pool cell has actual space after the ordered build");
            if (!old.getFluidState().isIn(FluidTags.WATER))
                world.setBlockState(p, BeaverStructures.POND_WATER.getDefaultState(), FLAGS);
        }
        for (long value : colony.boundary) {
            BlockPos p = BlockPos.fromLong(value);
            BlockState state = world.getBlockState(p);
            context.assertTrue(
                    state.isSolidBlock(world, p) || BeaverDamLayout.retainsWater(state),
                    "Every saved wetted face is physically retained, including rows below a crest");
        }
        for (long value : originalWater.keySet()) {
            BlockPos p = BlockPos.fromLong(value);
            if (world.getBlockState(p).isOf(BeaverStructures.REINFORCED_MUD))
                context.assertTrue(
                        Boolean.TRUE.equals(shallowReclamation.get(value)),
                        "Original water is reclaimed only within two blocks of shore and two blocks of depth");
            else
                context.assertTrue(
                        world.getFluidState(p).isIn(FluidTags.WATER),
                        "Structural dam cells preserve original water, including the one real swimming opening");
        }
        context.assertTrue(
                world.getBlockState(colony.lodge).isOf(BeaverStructures.LODGE),
                "The work queue creates the actual lodge block");
        var resident = BeaverContent.BEAVER.create(world);
        context.assertTrue(resident != null, "A resident has its normal collision dimensions");
        resident.refreshPositionAndAngles(
                colony.lodge.getX() + .5, colony.lodge.getY() + 1.0 / 16, colony.lodge.getZ() + .5, 0, 0);
        context.assertTrue(world.isSpaceEmpty(resident), "The constructed chamber physically fits its resident");
        resident.discard();
    }

    private enum Fixture {
        BEND,
        LEVEL_BANK,
        DEEP_RIVER,
        HIGH_BANK,
        LOW_HOLLOW,
        NO_FOOTING
    }

    private static void prepare(ServerWorld world, BlockPos anchor, Fixture fixture) {
        for (int dx = -49; dx <= 49; dx++)
            for (int dz = -49; dz <= 49; dz++) {
                int center = fixture == Fixture.BEND && dz < -8 ? Math.min(9, (-dz - 8) / 2) : 0;
                boolean river = Math.abs(dx - center) <= 2;
                int ground = river
                        ? (fixture == Fixture.DEEP_RIVER ? -8 : fixture == Fixture.NO_FOOTING ? -20 : -1)
                        : fixture == Fixture.HIGH_BANK ? 1 : fixture == Fixture.LOW_HOLLOW && Math.abs(dx) > 3 ? -3 : 0;
                if (fixture == Fixture.NO_FOOTING && !river) ground = -20;
                for (int dy = -13; dy <= 12; dy++) {
                    BlockState state = dy <= ground
                            ? Blocks.DIRT.getDefaultState()
                            : river && dy <= 0 ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
                    world.setBlockState(anchor.add(dx, dy, dz), state, FLAGS);
                }
            }
    }

    private static long column(BlockPos p) {
        return ((long) p.getX() << 32) ^ (p.getZ() & 0xffffffffL);
    }
}
