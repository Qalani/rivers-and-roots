package dev.riversandroots.performance;

import dev.riversandroots.RiversAndRoots;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class AiPerformanceGameTests implements FabricGameTest {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "ai_performance_revisions")
    public void regionalEpochsInvalidateOnLocalEditsAndStaySafeWhenBounded(TestContext context) {
        var world = context.getWorld();
        AiWorldRevision.clear(world);
        BlockPos from = context.getAbsolutePos(new BlockPos(1, 2, 1)), to = from.add(3, 0, 3);
        long original = AiWorldRevision.areaRevision(world, from, to, 1);
        AiWorldRevision.blockChanged(world, from.east(96));
        context.assertTrue(
                original == AiWorldRevision.areaRevision(world, from, to, 1),
                "Distant edits preserve a local route's failure hint");
        world.setBlockState(from, Blocks.STONE.getDefaultState());
        long changed = AiWorldRevision.areaRevision(world, from, to, 1);
        context.assertTrue(changed > original, "The actual block-change hook invalidates local route decisions");
        for (int n = 0; n < 4100; n++) AiWorldRevision.chunkChanged(world, 10000 + n, 10000);
        context.assertTrue(
                AiWorldRevision.areaRevision(world, from, to, 1) > changed,
                "Evicting bounded geometry history invalidates older hints safely");
        long beforeReload = AiWorldRevision.at(world, from);
        AiWorldRevision.invalidateAll();
        context.assertTrue(
                AiWorldRevision.at(world, from) > beforeReload, "Reloads invalidate all outstanding geometry stamps");
        AiWorldRevision.clear(world);
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "ai_performance_diagnostics")
    public void disabledDiagnosticsDoNoSamplingAndWorldBudgetsAreIndependent(TestContext context) {
        var world = context.getWorld();
        boolean old = AiDiagnostics.enabled(world);
        int limit = RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick;
        var other = world.getServer().getWorld(World.NETHER);
        try {
            AiDiagnostics.setEnabled(world, false);
            AiDiagnostics.reset(world);
            AiDiagnostics.increment(world, "test.counter");
            context.assertTrue(
                    AiDiagnostics.start(world) == 0
                            && AiDiagnostics.snapshot(world).counters().isEmpty(),
                    "Disabled counters neither record samples nor read a timer");
            AiDiagnostics.setEnabled(world, true);
            RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = 2;
            AiWorkBudget.clear(world);
            context.assertTrue(
                    AiWorkBudget.tryAcquire(world, new UUID(0, 1)) && AiWorkBudget.tryAcquire(world, new UUID(0, 2)),
                    "Two world-local searches are allowed");
            context.assertFalse(AiWorkBudget.tryAcquire(world, new UUID(0, 3)), "Excess search is deferred");
            if (other != null) {
                AiWorkBudget.clear(other);
                context.assertTrue(AiWorkBudget.tryAcquire(other, new UUID(0, 3)), "Another world keeps its own quota");
            }
            var snapshot = AiDiagnostics.snapshot(world);
            context.assertTrue(
                    snapshot.counters().getOrDefault("path.requests", 0L) == 3
                            && snapshot.counters().getOrDefault("path.accepted", 0L) == 2
                            && snapshot.counters().getOrDefault("path.deferred", 0L) == 1,
                    "Counters distinguish granted requests from deferral");
            long started = AiDiagnostics.start(world);
            AiDiagnostics.finish(world, "test.timer", started);
            context.assertTrue(
                    AiDiagnostics.snapshot(world).timers().get("test.timer").count() == 1,
                    "Timing is opt-in and aggregated");
            context.complete();
        } finally {
            RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = limit;
            AiWorkBudget.clear(world);
            if (other != null) AiWorkBudget.clear(other);
            AiDiagnostics.reset(world);
            AiDiagnostics.setEnabled(world, old);
        }
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "ai_performance_threading")
    public void workerNotificationsAreCoalescedBeforeServerAiUsesAnEpoch(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1));
        long before = AiWorldRevision.at(world, pos);
        // A notification only; the test never writes Minecraft terrain from a worker.
        Thread worker = new Thread(
                () -> {
                    for (int i = 0; i < 100; i++) AiPerformance.blockChanged(world, pos);
                },
                "riversandroots-invalidation-test");
        worker.start();
        try {
            worker.join(2000);
        } catch (InterruptedException exception) {
            throw new RuntimeException(exception);
        }
        context.assertFalse(worker.isAlive(), "Worker notification finishes without touching server-owned cache maps");
        context.assertTrue(
                AiWorldRevision.at(world, pos) > before, "The next server AI read flushes coalesced worker changes");
        context.complete();
    }
}
