package dev.riversandroots.test;

import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.RiverkeeperRewardService;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.riverkeeper.RiverkeeperBuildings;
import dev.riversandroots.riverkeeper.RiverkeeperPennants;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** Exercises the actual task wallet, authenticated shop and shared habitat classification. */
public final class RiverkeeperCollectionGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "riverkeeper_shop")
    public void oneCompletedTaskBuysAUsefulBuildingBundle(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
            NbtCompound saved = new NbtCompound(), plan = new NbtCompound(), goal = new NbtCompound();
            NbtList goals = new NbtList();
            saved.putInt("SurveySchema", 2);
            saved.putInt("SelectedRange", 50);
            plan.putLong("Seed", seed.asLong());
            plan.putInt("Range", 50);
            goal.putString("Key", "collection_riffle");
            goal.putString("Kind", "RIFFLE");
            goal.putLong("Anchor", seed.east().asLong());
            goal.putInt("Radius", 3);
            goal.putInt("Required", 8);
            goals.add(goal);
            plan.put("Goals", goals);
            saved.put("Plan", plan);
            table.read(saved, world.getRegistryManager());
            var water = new ArrayList<RiverSection.WaterCell>();
            for (int x = 0; x <= 22; x++)
                for (int z = 0; z < 3; z++) {
                    boolean riffle = x < 4 && z < 2;
                    water.add(new RiverSection.WaterCell(
                            seed.add(x, 0, z), x + z, riffle ? 1 : 3, true, 0, false, 0, riffle, world.getTime()));
                }
            table.accept(new RiverSection(seed, water, List.of(), false, false, world.getTime()), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 5,
                    "A freshly verified local task must fund the collection");
            context.assertTrue(
                    RestorationManager.redeemReward(player, table, "boardwalk"),
                    "Eight boardwalks must be affordable after one task");
            context.assertTrue(
                    RestorationManager.redeemReward(player, table, "habitat_basket"),
                    "Two planted baskets must fit the same five-Mark budget");
            context.assertTrue(
                    RestorationManager.redeemReward(player, table, "boat_pennant"),
                    "A personal pennant must complete the starter bundle");
            context.assertTrue(RestorationManager.marks(player) == 0, "The three purchases cost exactly five Marks");
            context.assertTrue(
                    player.getInventory().count(RiverkeeperBuildings.BOARDWALK.asItem()) == 8
                            && player.getInventory().count(RiverkeeperBuildings.HABITAT_BASKET.asItem()) == 2
                            && player.getInventory().count(RiverkeeperPennants.BOAT_PENNANT) == 1,
                    "The promised bundle quantities must arrive in the actual inventory");
            context.assertFalse(
                    RestorationManager.redeemReward(player, table, "boat_pennant"),
                    "A repeated request cannot spend an empty wallet");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Spending the task payment must not reset the completion receipt");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Building reward fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "riverkeeper_shop")
    public void everyBuildingOfferDeliversTheDisplayedQuantityAndRejectsRemoteUse(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1));
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        record Bundle(String key, Item item, int quantity, int cost) {}
        var bundles = List.of(
                new Bundle("boardwalk", RiverkeeperBuildings.BOARDWALK.asItem(), 8, 2),
                new Bundle("boardwalk_corner", RiverkeeperBuildings.BOARDWALK_CORNER.asItem(), 4, 2),
                new Bundle("boardwalk_steps", RiverkeeperBuildings.BOARDWALK_STEPS.asItem(), 4, 2),
                new Bundle("footbridge", RiverkeeperBuildings.FOOTBRIDGE.asItem(), 1, 4),
                new Bundle("viewing_hide", RiverkeeperBuildings.VIEWING_HIDE.asItem(), 1, 8),
                new Bundle("marker_sign", RiverkeeperBuildings.MARKER_SIGN.asItem(), 2, 1),
                new Bundle("habitat_basket", RiverkeeperBuildings.HABITAT_BASKET.asItem(), 2, 2),
                new Bundle("lantern", RiverkeeperBuildings.LANTERN.asItem(), 2, 2),
                new Bundle("boat_pennant", RiverkeeperPennants.BOAT_PENNANT, 1, 1));
        try {
            var notes = RiverJournal.state(world).notes(player.getUuid());
            notes.restorationMarks = 24;
            player.refreshPositionAndAngles(pos.getX() + 50, pos.getY(), pos.getZ(), 0, 0);
            context.assertFalse(
                    RestorationManager.redeemReward(player, table, "viewing_hide"),
                    "New building rewards obey the same local table authority as equipment");
            context.assertTrue(notes.restorationMarks == 24, "Rejected remote purchases cannot debit the wallet");
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
            for (var bundle : bundles) {
                var offer = RiverkeeperRewardService.OFFERS.stream()
                        .filter(o -> o.key().equals(bundle.key()))
                        .findFirst()
                        .orElseThrow();
                context.assertTrue(
                        offer.cost() == bundle.cost(),
                        "The visible price must agree with the collection's attainable price: " + bundle.key());
                int before = notes.restorationMarks;
                context.assertTrue(
                        RestorationManager.redeemReward(player, table, bundle.key()),
                        "Registered building reward must be redeemable: " + bundle.key());
                context.assertTrue(
                        notes.restorationMarks == before - bundle.cost()
                                && player.getInventory().count(bundle.item()) == bundle.quantity(),
                        "Actual reward and debit must match the displayed offer: " + bundle.key());
            }
            context.assertTrue(notes.restorationMarks == 0, "One of every bundle costs twenty-four Marks");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Collection shop fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "riverkeeper_ecology")
    public void onlyPlantedBasketsContributeHabitatAndTheyDoNotInventPlantDiversity(TestContext context) {
        context.assertTrue(
                RiverEcology.plantMask(RiverkeeperBuildings.HABITAT_BASKET.getDefaultState()) == RiverSection.REEDS,
                "The visible rush planting must count as one real reed habitat group");
        for (var block : List.of(
                RiverkeeperBuildings.BOARDWALK,
                RiverkeeperBuildings.BOARDWALK_CORNER,
                RiverkeeperBuildings.BOARDWALK_STEPS,
                RiverkeeperBuildings.FOOTBRIDGE,
                RiverkeeperBuildings.VIEWING_HIDE,
                RiverkeeperBuildings.MARKER_SIGN,
                RiverkeeperBuildings.LANTERN)) {
            context.assertTrue(
                    RiverEcology.plantMask(block.getDefaultState()) == 0
                            && !RiverEcology.woody(block.getDefaultState()),
                    "Decorative construction cannot masquerade as planting or natural woody river cover");
        }
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "riverkeeper_observation")
    public void quietHideChangesTheHeronsRealPlayerThreatQueryOnlyWhileInside(TestContext context) throws Exception {
        var world = context.getWorld();
        BlockPos core = context.getAbsolutePos(new BlockPos(3, 2, 3));
        context.assertTrue(
                RiverkeeperBuildings.VIEWING_HIDE.placeStructure(
                        world, core, net.minecraft.util.math.Direction.NORTH, null),
                "The observation fixture needs a complete real hide");
        var player = context.createMockCreativeServerPlayerInWorld();
        var heron = dev.riversandroots.entity.ModEntities.HERON.create(world);
        try {
            player.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
            player.refreshPositionAndAngles(core.getX() + .5, core.getY() + 1, core.getZ() + .2, 0, 0);
            heron.refreshPositionAndAngles(core.getX() + .5, core.getY() + 1, core.getZ() - .9, 0, 0);
            world.spawnEntity(heron);
            // This is a mod-owned method name, so production remapping cannot rename it.
            var threat = dev.riversandroots.entity.HeronEntity.class.getDeclaredMethod("nearbyThreat");
            threat.setAccessible(true);
            context.assertTrue(
                    threat.invoke(heron) == player,
                    "An ordinary standing visitor this close must still startle a heron");
            player.setSneaking(true);
            context.assertTrue(
                    threat.invoke(heron) == null,
                    "Crouching inside the actual hide suppresses the ordinary startle query");
            player.refreshPositionAndAngles(core.getX() + .5, core.getY() + 1, core.getZ() - 1.8, 0, 0);
            context.assertTrue(
                    threat.invoke(heron) == player,
                    "A crouched visitor outside the hide at close range must still be a normal threat");
            context.complete();
        } finally {
            if (heron != null) heron.discard();
            player.networkHandler.disconnect(Text.literal("Quiet observation fixture complete"));
        }
    }
}
