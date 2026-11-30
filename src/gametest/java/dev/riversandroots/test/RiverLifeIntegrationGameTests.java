package dev.riversandroots.test;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.content.RiverCreativeInventory;
import dev.riversandroots.fishery.FisheryEntities;
import dev.riversandroots.journal.FieldJournalState;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.riverkeeper.RiverkeeperBuildings;
import dev.riversandroots.vole.WaterVoleContent;
import dev.riversandroots.vole.WaterVoleEntity;
import dev.riversandroots.vole.WaterVoleHabitat;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameRules;

/** Tests the feature where players meet it: existing planted banks, recipes and saved field notes. */
public final class RiverLifeIntegrationGameTests implements FabricGameTest {
    @GameTest(templateName = "riversandroots-test:habitat", batchId = "riverlife_baskets", skyAccess = true)
    public void plantedRewardBasketsConnectLiveHabitatAndAttractVolesIntoExistingTerrain(TestContext context) {
        var world = context.getWorld();
        for (int x = 7; x <= 16; x++)
            for (int z = 8; z <= 13; z++) {
                BlockPos ground = context.getAbsolutePos(new BlockPos(x, 1, z));
                world.setBlockState(ground.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
                world.setBlockState(
                        ground,
                        z == 9 ? Blocks.WATER.getDefaultState() : Blocks.DIRT.getDefaultState(),
                        Block.NOTIFY_LISTENERS);
                for (int h = 1; h <= 3; h++)
                    world.setBlockState(ground.up(h), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        BlockPos bank = context.getAbsolutePos(new BlockPos(10, 2, 10));
        context.assertTrue(
                WaterVoleHabitat.connectedCover(world, bank, 4) == 0,
                "A bare bank cannot satisfy the covered-corridor condition");
        for (int x : new int[] {9, 10, 11, 12})
            world.setBlockState(
                    context.getAbsolutePos(new BlockPos(x, 2, 11)),
                    RiverkeeperBuildings.HABITAT_BASKET.getDefaultState(),
                    Block.NOTIFY_ALL);
        context.assertTrue(
                WaterVoleHabitat.connectedCover(world, bank, 4) == 4,
                "The planted baskets already available as restoration rewards connect four living cover blocks beside a traversable bank");
        boolean enabled = RiversAndRoots.CONFIG.waterVolesEnabled,
                spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        int cap = RiversAndRoots.CONFIG.waterVoleLocalPopulationCap;
        Box area = new Box(bank).expand(16, 5, 16);
        try {
            RiversAndRoots.CONFIG.waterVolesEnabled = true;
            RiversAndRoots.CONFIG.waterVoleLocalPopulationCap = 6;
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            boolean arrived = false;
            for (int attempt = 0; attempt < 12 && !arrived; attempt++)
                arrived = WaterVoleContent.replenish(world, bank.north().down());
            context.assertTrue(
                    arrived
                            && !world.getEntitiesByClass(WaterVoleEntity.class, area, e -> e.isAlive())
                                    .isEmpty(),
                    "The real bounded wildlife replenisher can populate a newly restored bank in existing loaded chunks");
            for (int x : new int[] {9, 10, 11, 12})
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 2, 11)), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            context.assertTrue(
                    WaterVoleHabitat.connectedCover(world, bank, 4) == 0,
                    "Removing the cover immediately removes its habitat eligibility; no stale positive cache survives");
            context.complete();
        } finally {
            world.getEntitiesByClass(WaterVoleEntity.class, area, e -> true).forEach(WaterVoleEntity::discard);
            RiversAndRoots.CONFIG.waterVolesEnabled = enabled;
            RiversAndRoots.CONFIG.waterVoleLocalPopulationCap = cap;
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "riverlife_journal")
    public void meetingNewWildlifeAndCrewAddsPersistentFieldJournalDiscoveries(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockCreativeServerPlayerInWorld();
        var vole = WaterVoleContent.WATER_VOLE.create(world);
        var boat = FisheryEntities.SKIFF.create(world);
        BlockPos pos = context.getAbsolutePos(new BlockPos(14, 2, 14));
        try {
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
            vole.refreshPositionAndAngles(pos.getX() + 2.5, pos.getY(), pos.getZ() + .5, 0, 0);
            vole.setAiDisabled(true);
            boat.refreshPositionAndAngles(pos.getX() - 2.5, pos.getY(), pos.getZ() + .5, 0, 0);
            boat.setAiDisabled(true);
            world.spawnEntity(vole);
            world.spawnEntity(boat);
            world.setBlockState(pos.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
            world.setBlockState(pos, WaterVoleContent.BURROW.getDefaultState(), Block.NOTIFY_LISTENERS);
            RiverJournal.survey(player, pos, false);
            var saved = RiverJournal.state(world);
            var notes = saved.existing(player.getUuid());
            context.assertTrue(
                    notes != null
                            && notes.discoveries.containsAll(List.of("water_vole", "water_vole_burrow", "river_crews")),
                    "Actual nearby entities and the targeted shelter unlock their own field notes");
            var restored = FieldJournalState.readNbt(
                    saved.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
            context.assertTrue(
                    restored.existing(player.getUuid()).discoveries.containsAll(notes.discoveries),
                    "New discoveries survive the existing journal format alongside earlier achievements and reward receipts");
            context.complete();
        } finally {
            vole.discard();
            boat.discard();
            player.networkHandler.disconnect(Text.literal("River life journal fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "riverlife_crafting")
    public void shelterRecipeAndBothNewItemsAreAvailableThroughRealRegistries(TestContext context) {
        var world = context.getWorld();
        var input = CraftingRecipeInput.create(
                2,
                3,
                List.of(
                        new ItemStack(ModBlocks.REED_BED),
                        new ItemStack(ModBlocks.REED_BED),
                        new ItemStack(Items.STICK),
                        new ItemStack(Items.STICK),
                        new ItemStack(Items.DIRT),
                        new ItemStack(Items.DIRT)));
        var recipe = world.getRecipeManager().getFirstMatch(RecipeType.CRAFTING, input, world);
        context.assertTrue(recipe.isPresent(), "Two reeds, two sticks and two dirt match the installed shelter recipe");
        ItemStack result = recipe.orElseThrow().value().craft(input, world.getRegistryManager());
        context.assertTrue(
                result.isOf(WaterVoleContent.BURROW_ITEM) && result.getCount() == 1,
                "The real recipe returns one usable Water Vole Burrow");
        var creative = RiverCreativeInventory.currentItems();
        context.assertTrue(
                creative.contains(WaterVoleContent.BURROW_ITEM)
                        && creative.contains(WaterVoleContent.WATER_VOLE_SPAWN_EGG),
                "Both new building and wildlife are discoverable in the complete creative catalogue");
        context.complete();
    }
}
