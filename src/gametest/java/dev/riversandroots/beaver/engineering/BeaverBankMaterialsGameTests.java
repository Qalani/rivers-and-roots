package dev.riversandroots.beaver.engineering;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** The two-block water limits are measured against the original bed and bank. */
public final class BeaverBankMaterialsGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_bank_two_block_limits", skyAccess = true)
    public void bothDepthAndHorizontalDistanceIndependentlyLimitMud(TestContext context) {
        BeaverBankMaterials.Survey shallow =
                (x, z) -> new BeaverBankMaterials.Column(true, x <= 0 ? 64 : 62, x > 0, 64);
        BeaverBankMaterials.Survey deep = (x, z) -> new BeaverBankMaterials.Column(true, x <= 0 ? 64 : 61, x > 0, 64);
        context.assertTrue(BeaverBankMaterials.allowsMud(0, 0, shallow), "A grounded dry bank can use reinforced mud");
        context.assertTrue(
                BeaverBankMaterials.allowsMud(1, 0, shallow) && BeaverBankMaterials.allowsMud(2, 0, shallow),
                "One- and two-column shallow edge reclamation use reinforced mud");
        context.assertFalse(
                BeaverBankMaterials.allowsMud(3, 0, shallow),
                "Even shallow water three blocks from the original bank requires structural dam blocks");
        context.assertFalse(
                BeaverBankMaterials.allowsMud(1, 0, deep),
                "Three-deep water requires dam blocks even directly beside the original bank");
        var offshore = BeaverBankMaterials.state(3, 0, true, Direction.EAST, shallow);
        var deepState = BeaverBankMaterials.state(1, 0, false, Direction.SOUTH, deep);
        context.assertTrue(
                offshore.isOf(BeaverStructures.DAM)
                        && offshore.get(BeaverDamBlock.SOLID)
                        && offshore.get(BeaverDamBlock.WATERLOGGED),
                "The underwater replacement is a solid waterlogged dam block");
        context.assertTrue(
                deepState.isOf(BeaverStructures.DAM) && deepState.get(BeaverDamBlock.SOLID),
                "A block above the old waterline still uses timber when its original water column was deep");
        context.assertFalse(
                BeaverBankMaterials.allowsMud(0, 0, (x, z) -> null),
                "Unknown terrain never becomes an invented shallow shore");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_bank_snapshot", skyAccess = true)
    public void aSnapshotPreventsNewMudFromMovingTheOriginalShorelineOutward(TestContext context) {
        var world = context.getWorld();
        BlockPos base = new BlockPos(4_730_000, 64, 4_730_000);
        for (int x = -3; x <= 8; x++)
            for (int z = -4; z <= 4; z++)
                for (int y = -13; y <= 12; y++) {
                    var state = (y <= -1 || x <= 0 && y == 0)
                            ? Blocks.DIRT.getDefaultState()
                            : x > 0 && y == 0 ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
                    world.setBlockState(base.add(x, y, z), state, FLAGS);
                }
        var original = BeaverBankMaterials.liveSurvey(world, base.getY());
        context.assertTrue(
                BeaverBankMaterials.allowsMud(base.getX() + 1, base.getZ(), original),
                "The first wet column is originally a valid shallow edge");
        world.setBlockState(base.east(), BeaverStructures.REINFORCED_MUD.getDefaultState(), FLAGS);
        context.assertFalse(
                BeaverBankMaterials.allowsMud(base.getX() + 3, base.getZ(), original),
                "Placing the first mud column does not make the third original water column eligible");
        var job = new BeaverEngineering.WorkTarget(
                base.east(3), BeaverEngineering.WorkKind.BANK, Blocks.MUD.getDefaultState());
        var converted = BeaverBankMaterials.normalizeBankWork(world, job, Direction.NORTH, original);
        context.assertTrue(
                converted.pos().equals(job.pos())
                        && converted.kind() == BeaverEngineering.WorkKind.DAM
                        && converted.state().isOf(BeaverStructures.DAM)
                        && converted.state().get(BeaverDamBlock.SOLID),
                "Old offshore mud jobs retain their position but become real solid timber work");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_bank_real_depth", skyAccess = true)
    public void realWaterDepthIsMeasuredBelowAnOverhangAndLegacyWetSills(TestContext context) {
        var world = context.getWorld();
        BlockPos base = new BlockPos(4_732_000, 64, 4_732_000);
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++)
                for (int y = -13; y <= 12; y++) {
                    var state = y <= -4
                            ? Blocks.DIRT.getDefaultState()
                            : x <= 0 && y <= 0
                                    ? Blocks.DIRT.getDefaultState()
                                    : x > 0 && y <= 0 ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
                    world.setBlockState(base.add(x, y, z), state, FLAGS);
                }
        world.setBlockState(
                base.east().down(),
                BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.WATERLOGGED, true),
                FLAGS);
        world.setBlockState(base.east().up(), Blocks.DIRT.getDefaultState(), FLAGS);
        var original = BeaverBankMaterials.liveSurvey(world, base.getY());
        context.assertFalse(
                BeaverBankMaterials.allowsMud(base.getX() + 1, base.getZ(), original),
                "Neither an overhang above the water nor an old submerged sill masquerades as a shallow river bed");
        var untouched = new BeaverEngineering.WorkTarget(
                base.west(), BeaverEngineering.WorkKind.EXCAVATE, Blocks.AIR.getDefaultState());
        context.assertTrue(
                BeaverBankMaterials.normalizeBankWork(world, untouched, Direction.WEST, original)
                        .equals(untouched),
                "Bank conversion leaves excavation and unrelated work unchanged");
        context.complete();
    }
}
