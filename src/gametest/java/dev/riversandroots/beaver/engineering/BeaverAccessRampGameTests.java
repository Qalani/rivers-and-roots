package dev.riversandroots.beaver.engineering;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** Real planner output: optional access must have support and leave pool seals intact. */
public final class BeaverAccessRampGameTests implements FabricGameTest {
    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_planned_access_ramps",
            skyAccess = true,
            tickLimit = 200)
    public void actualRiverPlanAddsSpacedSupportedAccessWithoutOpeningThePool(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos anchor = new BlockPos(4_826_000, 64, 4_826_000);
        BeaverPoolRiseGameTests.prepare(world, anchor, 2, 1, false);
        var colony = BeaverPoolRiseGameTests.plan(context, world, anchor, Direction.NORTH);
        Map<Long, BlockState> finalBlocks = new HashMap<>();
        for (var job : colony.work) finalBlocks.put(job.pos().asLong(), job.state());
        Set<Long> wetColumns = new HashSet<>();
        for (long cell : colony.fill) wetColumns.add(BeaverAccessRamps.column(BlockPos.fromLong(cell)));
        Set<BlockPos> wallTops = new HashSet<>();
        int ramps = 0;
        boolean ordinaryWorkStarted = false;
        for (var job : colony.work) {
            if (job.kind() != BeaverEngineering.WorkKind.ACCESS) {
                ordinaryWorkStarted = true;
                continue;
            }
            context.assertFalse(
                    ordinaryWorkStarted, "Dry access precedes ordinary wall construction on this non-excavated site");
            context.assertFalse(
                    wetColumns.contains(BeaverAccessRamps.column(job.pos())),
                    "An access addition never occupies the planned pool");
            context.assertFalse(
                    colony.dam.contains(job.pos().asLong())
                            || colony.boundary.contains(job.pos().asLong()),
                    "An access addition never replaces a retaining face or dam opening");
            if (!job.state().isOf(BeaverStructures.ACCESS_RAMP)) continue;
            ramps++;
            Direction uphill = job.state().get(BeaverAccessRampBlock.FACING);
            BlockPos next = job.pos().offset(uphill);
            BlockState level = finalBlocks.getOrDefault(next.asLong(), world.getBlockState(next));
            BlockState upper = finalBlocks.get(next.up().asLong());
            if (upper != null && upper.isOf(BeaverStructures.ACCESS_RAMP)) {
                context.assertTrue(
                        upper.get(BeaverAccessRampBlock.FACING) == uphill,
                        "The lower ramp climbs onto the upper ramp, in the same direction");
            } else {
                context.assertTrue(BeaverAccessRamps.wall(level), "The upper ramp reaches an actual managed wall");
                wallTops.add(next);
                context.assertTrue(
                        BeaverAccessRamps.wall(
                                finalBlocks.getOrDefault(next.down().asLong(), world.getBlockState(next.down()))),
                        "The upper ramp reaches a real two-high wall");
            }
            BlockState support = finalBlocks.getOrDefault(
                    job.pos().down().asLong(), world.getBlockState(job.pos().down()));
            context.assertTrue(
                    BeaverAccessRamps.foundation(world, job.pos().down(), support),
                    "Every ramp has a real solid footing");
        }
        context.assertTrue(
                ramps >= 2
                        && ramps % 2 == 0
                        && ramps == wallTops.size() * 2
                        && wallTops.size() <= BeaverAccessRamps.MAX_PLANNED,
                "This actual planned river has bounded two-ramp access groups; ramps=" + ramps);
        for (BlockPos a : wallTops)
            for (BlockPos b : wallTops)
                if (!a.equals(b))
                    context.assertFalse(
                            BeaverAccessRamps.close(a, b, BeaverAccessRamps.SPACING),
                            "Ramps are occasional rather than repeating on every wall column");
        BeaverPoolRiseGameTests.build(context, world, colony);
        colony.phase = BeaverEngineeringState.Phase.FILLING;
        BeaverPoolRiseGameTests.finishFill(context, world, BeaverEngineering.state(world), colony, 17);
        BeaverPoolRiseGameTests.assertFilled(context, world, colony);
        System.out.println("RR_BEAVER_ACCESS_RAMPS_PASS actualPlanner=true ramps=" + ramps
                + " spaced=true earlyConstruction=true supports=true retainedPool=true");
        context.complete();
    }
}
