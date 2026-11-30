package dev.riversandroots.beaver.engineering;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;

/** Bounded application of a preflighted legacy layout; an opening is established before closing old sills. */
final class BeaverDamMigration {
    private BeaverDamMigration() {}

    static final class Pending {
        final BeaverDamUpgrade survey;
        final int workSize;
        int cursor;
        boolean approved;

        Pending(ServerWorld world, BeaverEngineeringState.Colony colony) {
            survey = new BeaverDamUpgrade(world, colony);
            workSize = colony.work.size();
        }
    }

    static boolean needed(BeaverEngineeringState.Colony c) {
        return c.damLayoutRevision < BeaverDamUpgrade.REVISION;
    }

    static int step(ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony c, int budget) {
        if (!needed(c)
                || budget <= 0
                || BeaverLodgeLayout.needsUpgrade(c)
                || c.phase == BeaverEngineeringState.Phase.BUILDING && !BeaverColonyPreparation.ready(c)) return 0;
        Pending p = c.damUpgradePending;
        if (p == null || p.workSize != c.work.size()) {
            p = new Pending(world, c);
            c.damUpgradePending = p;
        }
        int used = p.survey.step(Math.min(32, budget));
        if (!p.survey.done()) {
            c.notice = p.survey.waitingForTerrain() == null
                    ? "Updating the saved dam and its underwater passage"
                    : "Waiting for the saved dam area to load";
            return used;
        }
        if (p.survey.failed()) {
            // Failed geometry never becomes an endless planning loop or closes the old passage.
            c.notice = p.survey.reason();
            finish(data, c);
            return used;
        }
        var plan = p.survey.plan();
        if (plan == null) {
            finish(data, c);
            return used;
        }
        if (!p.approved) {
            // The survey already bounded/preflighted permissions. Recheck one mutation per
            // budget unit below; no changed player cell is ever overwritten.
            p.approved = true;
        }
        int mutations = 0;
        while (p.cursor < plan.changes().size() && used < budget && mutations < 8) {
            var change = plan.changes().get(p.cursor);
            var pos = change.pos();
            if (!BeaverEngineering.loaded(world, pos)) break;
            BlockState actual = world.getBlockState(pos);
            used++;
            if (actual.equals(change.after())) {
                p.cursor++;
                continue;
            }
            if (!equivalentRecorded(actual, change.before())
                    || BeaverEngineering.wasPlayerPlaced(world, pos)
                    || !BeaverEngineering.permitted(world, pos, c.id)) {
                c.notice = "A changed or protected saved structure keeps its existing layout";
                finish(data, c);
                return used;
            }
            if (!change.after().isOf(BeaverStructures.DAM_OPENING)) {
                // A player may alter a newly opened cell between ticks. Never close
                // the remaining old passages after that happens.
                boolean open = true;
                for (var opening : plan.passage().entrySet()) {
                    var cell = net.minecraft.util.math.BlockPos.fromLong(opening.getKey());
                    if (!BeaverEngineering.loaded(world, cell)
                            || !world.getBlockState(cell).equals(opening.getValue())) {
                        open = false;
                        break;
                    }
                }
                if (!open) {
                    c.notice =
                            "The revised underwater opening must remain clear before the saved dam can be solidified";
                    finish(data, c);
                    return used;
                }
            }
            var target = new BeaverEngineering.WorkTarget(pos, BeaverEngineering.WorkKind.DAM, change.after());
            if (!world.getEntitiesByClass(
                            LivingEntity.class,
                            new Box(pos).expand(1),
                            e -> e.isAlive() && BeaverEngineering.wouldCollide(world, target, e))
                    .isEmpty()) {
                c.notice = "Waiting for animals to leave the saved dam before updating its timbers";
                break;
            }
            if (!world.setBlockState(pos, change.after(), Block.NOTIFY_ALL)) break;
            p.cursor++;
            mutations++;
            data.markDirty();
        }
        if (p.cursor >= plan.changes().size()) {
            c.work.clear();
            c.work.addAll(plan.work());
            c.dam.clear();
            c.dam.addAll(plan.dam());
            c.workIndex = plan.workIndex();
            c.fillIndex = plan.fillIndex();
            c.boundaryIndex = plan.boundaryIndex();
            c.clearanceWorkSize = -1;
            c.preparationFootprint = null;
            finish(data, c);
        }
        return used;
    }

    private static boolean equivalentRecorded(BlockState actual, BlockState expected) {
        if (actual.equals(expected)) return true;
        // Neighbour updates may only reorient the decorative abutment after an opening is installed.
        return actual.isOf(BeaverStructures.DAM)
                && expected.isOf(BeaverStructures.DAM)
                && actual.with(BeaverDamBlock.BORDER, expected.get(BeaverDamBlock.BORDER))
                        .with(BeaverDamBlock.FACING, expected.get(BeaverDamBlock.FACING))
                        .equals(expected);
    }

    private static void finish(BeaverEngineeringState data, BeaverEngineeringState.Colony c) {
        c.damLayoutRevision = BeaverDamUpgrade.REVISION;
        c.damUpgradePending = null;
        data.markDirty();
    }
}
