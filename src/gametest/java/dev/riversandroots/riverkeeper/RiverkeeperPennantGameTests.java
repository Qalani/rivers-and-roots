package dev.riversandroots.riverkeeper;

import dev.riversandroots.fishery.FisheryContent;
import dev.riversandroots.fishery.FisheryEntities;
import dev.riversandroots.fishery.FisherySkiffEntity;
import java.util.HashSet;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.DyeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameMode;

/** Public entity interactions, vanilla recipe matching and actual world drops exercise item custody. */
public final class RiverkeeperPennantGameTests implements FabricGameTest {
    private static FisherySkiffEntity skiff(TestContext test) {
        var boat = FisheryEntities.SKIFF.create(test.getWorld());
        test.assertTrue(boat != null, "The registered fishing boat creates successfully");
        BlockPos at = test.getAbsolutePos(new BlockPos(20, 8, 20));
        boat.refreshPositionAndAngles(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
        test.assertTrue(test.getWorld().spawnEntity(boat), "The real boat enters the world entity lookup");
        return boat;
    }

    private static PlayerEntity survival(TestContext test, FisherySkiffEntity boat) {
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.refreshPositionAndAngles(boat.getX() + .8, boat.getY(), boat.getZ(), 0, 0);
        return player;
    }

    private static ItemStack named(int color, String name, int count) {
        ItemStack stack = new ItemStack(RiverkeeperPennants.BOAT_PENNANT, count);
        stack.set(DataComponentTypes.DYED_COLOR, new DyedColorComponent(color, true));
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal(name));
        return stack;
    }

    private static void install(TestContext test, FisherySkiffEntity boat, PlayerEntity player, ItemStack pennant) {
        player.setStackInHand(Hand.MAIN_HAND, pennant);
        test.assertTrue(
                boat.interact(player, Hand.MAIN_HAND).isAccepted(), "The boat's actual hitbox accepts a pennant");
    }

    private static int count(Inventory inventory, ItemStack exemplar) {
        int result = 0;
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (ItemStack.areItemsAndComponentsEqual(stack, exemplar)) result += stack.getCount();
        }
        return result;
    }

    private static int dropped(TestContext test, Box area, ItemStack exemplar) {
        return test
                .getWorld()
                .getEntitiesByClass(
                        ItemEntity.class, area, item -> ItemStack.areItemsAndComponentsEqual(item.getStack(), exemplar))
                .stream()
                .mapToInt(item -> item.getStack().getCount())
                .sum();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_install", tickLimit = 80)
    public void survivalInstallationUsesOneItemAndNoCargoSlots(TestContext test) {
        var boat = skiff(test);
        var player = survival(test, boat);
        for (int slot = 0; slot < boat.size(); slot++) boat.setStack(slot, new ItemStack(Items.COD, 64));
        ItemStack offered = named(0x3977A3, "Kingfisher crew", 3);
        ItemStack expected = offered.copyWithCount(1);
        install(test, boat, player, offered);
        test.assertTrue(
                offered.getCount() == 2
                        && boat.hasPennant()
                        && boat.pennantStack().getCount() == 1,
                "One survival item becomes one independent attachment even when every cargo slot is full");
        test.assertTrue(
                ItemStack.areItemsAndComponentsEqual(boat.pennantStack(), expected)
                        && boat.pennantColor() == 0x3977A3
                        && boat.size() == 9
                        && count(boat, new ItemStack(Items.COD)) == 576,
                "Colour, name and all nine original cargo slots remain exact");
        ItemStack snapshot = boat.pennantStack();
        snapshot.decrement(1);
        test.assertTrue(
                boat.pennantStack().getCount() == 1,
                "An external snapshot cannot silently remove or modify the tracked attachment");
        boat.clear();
        test.assertTrue(boat.isEmpty() && boat.hasPennant(), "Clearing cargo does not consume the pennant");
        boat.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_replace", tickLimit = 80)
    public void replacementAndShearsReturnTheExactPreviousColoursWithoutDuplicates(TestContext test) {
        var boat = skiff(test);
        var player = survival(test, boat);
        ItemStack blue = named(0x3977A3, "Blue crew", 1), red = named(0xA83F45, "Red crew", 1);
        install(test, boat, player, blue.copy());
        install(test, boat, player, red.copy());
        test.assertTrue(
                count(player.getInventory(), blue) == 1
                        && ItemStack.areItemsAndComponentsEqual(boat.pennantStack(), red),
                "Replacement returns the old named pennant and attaches the new one");
        player.getInventory().selectedSlot = 4;
        ItemStack duplicate = red.copy();
        player.setStackInHand(Hand.MAIN_HAND, duplicate);
        boat.interact(player, Hand.MAIN_HAND);
        test.assertTrue(
                duplicate.getCount() == 1 && count(player.getInventory(), red) == 1,
                "Using the identical pennant is a no-op, with no consumption or duplicate refund");
        // Keep the unused duplicate in slot four while choosing another slot for the shears.
        player.getInventory().selectedSlot = 5;
        ItemStack shears = new ItemStack(Items.SHEARS);
        player.setStackInHand(Hand.MAIN_HAND, shears);
        boat.interact(player, Hand.MAIN_HAND);
        test.assertTrue(
                !boat.hasPennant()
                        && count(player.getInventory(), red) == 2
                        && count(player.getInventory(), blue) == 1
                        && shears.getDamage() == 1,
                "Shears recover the actual named red pennant, leaving the unused duplicate untouched");
        boat.interact(player, Hand.MAIN_HAND);
        test.assertTrue(
                count(player.getInventory(), red) == 2 && shears.getDamage() == 1,
                "Using shears again cannot invent another item or damage shears when no attachment remains");
        boat.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_full_inventory", tickLimit = 80)
    public void removingWithAFullInventoryDropsTheSingleRecoveredItem(TestContext test) {
        var boat = skiff(test);
        // PlayerEntity's mock only constructs dropped items. The server subclass actually spawns them.
        var player = test.createMockCreativeServerPlayerInWorld();
        player.changeGameMode(GameMode.SURVIVAL);
        player.refreshPositionAndAngles(boat.getX() + .8, boat.getY(), boat.getZ(), 0, 0);
        ItemStack expected = named(0xE4BA52, "Golden reeds", 1);
        install(test, boat, player, expected.copy());
        for (int slot = 0; slot < 36; slot++) player.getInventory().setStack(slot, new ItemStack(Items.STONE, 64));
        player.setStackInHand(Hand.OFF_HAND, new ItemStack(Items.SHEARS));
        Box area = boat.getBoundingBox().expand(4);
        boat.interact(player, Hand.OFF_HAND);
        boat.interact(player, Hand.OFF_HAND);
        test.assertTrue(
                !boat.hasPennant() && dropped(test, area, expected) == 1 && count(player.getInventory(), expected) == 0,
                "A full inventory scatters one exact recovered pennant at the player instead of deleting or duplicating it");
        boat.discard();
        player.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_save", tickLimit = 80)
    public void saveReloadPreservesComponentsAndLegacyBoatsRemainBare(TestContext test) {
        var boat = skiff(test);
        ItemStack expected = named(0x8157A0, "Violet voyage", 1);
        install(test, boat, survival(test, boat), expected.copy());
        boat.setStack(0, new ItemStack(Items.SALMON, 11));
        boat.setStack(8, new ItemStack(RiverkeeperPennants.BOAT_PENNANT, 4));
        NbtCompound saved = new NbtCompound();
        boat.writeNbt(saved);
        var copy = FisheryEntities.SKIFF.create(test.getWorld());
        copy.readNbt(saved);
        test.assertTrue(
                copy.hasPennant()
                        && ItemStack.areItemsAndComponentsEqual(copy.pennantStack(), expected)
                        && copy.pennantColor() == 0x8157A0
                        && copy.pennantStack().getCount() == 1
                        && copy.getStack(0).getCount() == 11
                        && copy.getStack(8).getCount() == 4,
                "World save round-trips the exact installed item independently of spare pennants in cargo");
        copy.removeFish(11);
        copy.clear();
        test.assertTrue(
                copy.hasPennant(), "Dockhand collection and cargo clearing leave the attachment intact after loading");
        saved.remove("RiverkeeperPennant");
        copy.readNbt(saved);
        test.assertTrue(!copy.hasPennant(), "Old worlds with no attachment field load as bare boats");
        saved.put(
                "RiverkeeperPennant",
                new ItemStack(Items.DIAMOND).encode(test.getWorld().getRegistryManager()));
        copy.readNbt(saved);
        test.assertTrue(!copy.hasPennant(), "Malformed attachment data cannot turn an unrelated item into a pennant");
        boat.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_death", tickLimit = 80)
    public void destroyingABoatDropsAttachmentAndCargoExactlyOnce(TestContext test) {
        var boat = skiff(test);
        ItemStack attached = named(0x3C796D, "Heron haven", 1);
        ItemStack spares = named(0xD99B49, "Spare pennant", 3);
        install(test, boat, survival(test, boat), attached.copy());
        boat.setStack(0, new ItemStack(Items.COD, 7));
        boat.setStack(8, spares.copy());
        Box area = boat.getBoundingBox().expand(4);
        var source = test.getWorld().getDamageSources().genericKill();
        test.assertTrue(boat.damage(source, 1000), "An actual damaging hit destroys the boat");
        boat.onDeath(source);
        boat.onDeath(source);
        test.assertTrue(
                !boat.hasPennant()
                        && boat.isEmpty()
                        && dropped(test, area, attached) == 1
                        && dropped(test, area, spares) == 3
                        && dropped(test, area, new ItemStack(Items.COD)) == 7,
                "Repeated death callbacks drop the attachment once, separately from all exact cargo stacks");
        NbtCompound afterDeath = new NbtCompound();
        boat.writeNbt(afterDeath);
        test.assertFalse(
                afterDeath.contains("RiverkeeperPennant"),
                "A later save cannot resurrect an already dropped attachment");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_retirement", tickLimit = 80)
    public void decommissionedBoatsAndPennantsPersistUntilThePlayerRecoversThem(TestContext test) {
        var boat = skiff(test);
        var player = survival(test, boat);
        ItemStack expected = named(0x6B8247, "Last voyage", 1);
        install(test, boat, player, expected.copy());
        boat.releaseFromFishery();
        NbtCompound saved = new NbtCompound();
        boat.writeCustomDataToNbt(saved);
        saved.putInt("ReleasedEmptyTicks", 599);
        boat.readCustomDataFromNbt(saved);
        test.runAtTick(6, () -> {
            test.assertTrue(
                    !boat.isRemoved() && boat.isEmpty() && boat.hasPennant(),
                    "Decommissioning cannot silently delete an attached decoration when cargo is empty");
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.SHEARS));
            boat.interact(player, Hand.MAIN_HAND);
            NbtCompound bare = new NbtCompound();
            boat.writeCustomDataToNbt(bare);
            bare.putInt("ReleasedEmptyTicks", 599);
            boat.readCustomDataFromNbt(bare);
            test.runAtTick(12, () -> {
                test.assertTrue(
                        !boat.isRemoved() && count(player.getInventory(), expected) == 1,
                        "Recovering a decoration does not silently delete the separately crafted hull");
                player.setSneaking(true);
                player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.WOODEN_SHOVEL));
                boat.interact(player, Hand.MAIN_HAND);
                boat.interact(player, Hand.MAIN_HAND);
                int hulls = 0, workers = 0;
                for (int slot = 0; slot < player.getInventory().size(); slot++) {
                    var recovered = player.getInventory().getStack(slot);
                    if (recovered.isOf(FisheryContent.SKIFF_ITEM)) hulls += recovered.getCount();
                    if (recovered.isOf(FisheryContent.CREW_ITEM)) workers += recovered.getCount();
                }
                test.assertTrue(
                        boat.isRemoved() && hulls == 1 && workers == 1,
                        "An explicit empty-boat recovery returns its crafted hull and worker exactly once");
                test.complete();
            });
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_recipe", tickLimit = 80)
    public void craftingProducesTwoPennantsAndVanillaDyesPreserveNames(TestContext test) {
        var world = test.getWorld();
        var input = CraftingRecipeInput.create(
                2,
                2,
                List.of(
                        new ItemStack(Items.STICK),
                        new ItemStack(Items.BLUE_WOOL),
                        new ItemStack(Items.STRING),
                        new ItemStack(Items.COPPER_INGOT)));
        var recipe = world.getRecipeManager().getFirstMatch(RecipeType.CRAFTING, input, world);
        test.assertTrue(
                recipe.isPresent(), "The documented compact recipe is present in the actual loaded recipe manager");
        ItemStack made = recipe.get().value().craft(input, world.getRegistryManager());
        test.assertTrue(
                made.isOf(RiverkeeperPennants.BOAT_PENNANT)
                        && made.getCount() == 2
                        && made.isIn(ItemTags.DYEABLE)
                        && RiverkeeperPennants.color(made) == RiverkeeperPennants.DEFAULT_COLOR,
                "Any wool makes two forest-green pennants that join vanilla's dyeable item tag");
        made.set(DataComponentTypes.CUSTOM_NAME, Text.literal("My river crew"));
        var palette = new HashSet<Integer>();
        for (DyeColor color : DyeColor.values()) {
            var dyeInput = CraftingRecipeInput.create(
                    2, 1, List.of(made.copyWithCount(1), new ItemStack(DyeItem.byColor(color))));
            var dyeRecipe = world.getRecipeManager().getFirstMatch(RecipeType.CRAFTING, dyeInput, world);
            test.assertTrue(dyeRecipe.isPresent(), "Vanilla dye crafting accepts " + color + " for pennants");
            ItemStack dyed = dyeRecipe.get().value().craft(dyeInput, world.getRegistryManager());
            test.assertTrue(
                    dyed.isOf(RiverkeeperPennants.BOAT_PENNANT)
                            && dyed.getCount() == 1
                            && dyed.get(DataComponentTypes.DYED_COLOR) != null
                            && made.get(DataComponentTypes.CUSTOM_NAME)
                                    .equals(dyed.get(DataComponentTypes.CUSTOM_NAME)),
                    "Vanilla dyeing preserves the pennant identity and custom name for " + color);
            palette.add(RiverkeeperPennants.color(dyed));
        }
        test.assertTrue(
                palette.size() == 16 && made.get(DataComponentTypes.DYED_COLOR) == null && made.getCount() == 2,
                "All sixteen dye colours are distinct, and crafting does not mutate the source stack");
        var mixture = CraftingRecipeInput.create(
                3, 1, List.of(made.copyWithCount(1), new ItemStack(Items.RED_DYE), new ItemStack(Items.BLUE_DYE)));
        var mixedRecipe = world.getRecipeManager().getFirstMatch(RecipeType.CRAFTING, mixture, world);
        test.assertTrue(
                mixedRecipe.isPresent()
                        && mixedRecipe
                                        .get()
                                        .value()
                                        .craft(mixture, world.getRegistryManager())
                                        .get(DataComponentTypes.DYED_COLOR)
                                != null,
                "Vanilla mixed-dye crafting provides custom crew colours without sixteen special recipes");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_creative", tickLimit = 80)
    public void creativeOffhandPlacementKeepsItemsAndDoesNotWearShears(TestContext test) {
        var boat = skiff(test);
        // The light mock overrides isCreative(), but not the abilities used by vanilla item consumption.
        var player = test.createMockCreativeServerPlayerInWorld();
        player.changeGameMode(GameMode.CREATIVE);
        player.refreshPositionAndAngles(boat.getX() + .8, boat.getY(), boat.getZ(), 0, 0);
        ItemStack offered = named(0xC294CE, "Lilac crew", 5);
        player.setStackInHand(Hand.OFF_HAND, offered);
        boat.interact(player, Hand.OFF_HAND);
        test.assertTrue(
                offered.getCount() == 5 && boat.pennantStack().getCount() == 1,
                "Creative placement works from the offhand without consuming the held stack");
        ItemStack shears = new ItemStack(Items.SHEARS);
        player.setStackInHand(Hand.MAIN_HAND, shears);
        boat.interact(player, Hand.MAIN_HAND);
        test.assertTrue(
                !boat.hasPennant() && shears.getDamage() == 0,
                "Creative removal still recovers the attachment without tool durability loss");
        boat.discard();
        player.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "pennant_existing_actions", tickLimit = 80)
    public void decoratedBoatsKeepCargoScreensRepairsAndFishCollection(TestContext test) {
        var boat = skiff(test);
        ItemStack expected = named(0xA27042, "Copper crew", 1);
        install(test, boat, survival(test, boat), expected.copy());
        boat.setStack(0, new ItemStack(Items.SALMON, 9));
        var visitor = test.createMockCreativeServerPlayerInWorld();
        visitor.refreshPositionAndAngles(boat.getX() + .8, boat.getY(), boat.getZ(), 0, 0);
        boat.interact(visitor, Hand.MAIN_HAND);
        test.assertTrue(
                visitor.currentScreenHandler instanceof GenericContainerScreenHandler menu
                        && menu.getInventory() == boat
                        && menu.getInventory().size() == 9,
                "Ordinary right-click still opens the same real nine-slot cargo screen on a decorated hull");
        visitor.closeHandledScreen();
        var repairer = survival(test, boat);
        boat.setHealth(12);
        repairer.setSneaking(true);
        repairer.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.OAK_PLANKS, 2));
        boat.interact(repairer, Hand.MAIN_HAND);
        ItemStack collected = boat.removeFish(6);
        test.assertTrue(
                boat.getHealth() == 16
                        && repairer.getMainHandStack().getCount() == 1
                        && collected.getCount() == 6
                        && boat.getStack(0).getCount() == 3
                        && ItemStack.areItemsAndComponentsEqual(boat.pennantStack(), expected),
                "Plank repairs and real dockhand cargo transfers retain their previous behavior and leave the flag alone");
        boat.discard();
        visitor.discard();
        test.complete();
    }
}
