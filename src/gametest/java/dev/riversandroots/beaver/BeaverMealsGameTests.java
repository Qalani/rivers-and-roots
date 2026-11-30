package dev.riversandroots.beaver;

import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameRules;

/** Production pickup, amphibious return, save/reload and meal/sleep state transitions. */
public final class BeaverMealsGameTests implements FabricGameTest {
    private static void shore(TestContext c) {
        c.setTime(18000);
        c.getWorld().resetWeather();
        for (int x = 6; x <= 40; x++)
            for (int z = 6; z <= 38; z++) {
                c.setBlockState(x, 1, z, Blocks.DIRT);
                c.setBlockState(x, 2, z, Blocks.GRASS_BLOCK);
                for (int y = 3; y <= 7; y++) c.setBlockState(x, y, z, Blocks.AIR);
            }
        for (int x = 8; x <= 38; x++) for (int z = 24; z <= 28; z++) c.setBlockState(x, 2, z, Blocks.WATER);
        c.getWorld()
                .getGameRules()
                .get(GameRules.DO_MOB_GRIEFING)
                .set(true, c.getWorld().getServer());
    }

    private static BeaverEntity beaver(TestContext c, int x, int z) {
        var b = c.spawnEntity(BeaverContent.BEAVER, x + .5f, 3, z + .5f);
        b.setPersistent();
        return b;
    }

    private static ItemEntity drop(TestContext c, double x, double y, double z, ItemStack stack) {
        var pos = c.getAbsolutePos(new BlockPos((int) x, (int) y, (int) z));
        var item = new ItemEntity(
                c.getWorld(),
                pos.getX() + x - Math.floor(x),
                pos.getY() + y - Math.floor(y),
                pos.getZ() + z - Math.floor(z),
                stack);
        item.setVelocity(0, 0, 0);
        item.setPickupDelay(0);
        item.setNeverDespawn();
        c.assertTrue(c.getWorld().spawnEntity(item), "The meal uses a real dropped item");
        return item;
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_meal_rules", tickLimit = 20)
    public void naturalAndCraftedWoodIsFoodButLoadedContainersAreSafe(TestContext c) {
        for (var item : List.of(
                Items.OAK_LOG,
                Items.BIRCH_SAPLING,
                Items.STICK,
                Items.APPLE,
                Items.SPRUCE_PLANKS,
                Items.OAK_FENCE,
                Items.WOODEN_AXE,
                Items.BOWL,
                Items.OAK_BOAT,
                Items.CHEST)) c.assertTrue(BeaverMeals.isFood(new ItemStack(item)), "Food tags must include " + item);
        for (var item : List.of(Items.STONE, Items.IRON_INGOT, Items.SALMON))
            c.assertFalse(BeaverMeals.isFood(new ItemStack(item)), "Non-woody items must remain untouched: " + item);
        var chest = new ItemStack(Items.CHEST);
        chest.set(DataComponentTypes.CONTAINER, ContainerComponent.fromStacks(List.of(new ItemStack(Items.DIAMOND))));
        c.assertFalse(
                BeaverMeals.isFood(chest), "Eating wood must not destroy a dropped inventory of unrelated contents");
        c.assertTrue(
                BeaverMeals.mealSize(4, .24999f) == 4
                        && BeaverMeals.mealSize(4, .25f) == 1
                        && BeaverMeals.mealSize(3, 0) == 1,
                "Exactly the first 25 percent of a sitting draw requests four portions, only when four exist");
        c.assertTrue(
                BeaverMeals.napLength(3, 0) == 3600
                        && BeaverMeals.napLength(4, 1200) == 6000
                        && BeaverMeals.napLength(1, 1200) == 0,
                "The real sleep policy is three to five minutes and single snacks never force a nap");
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_meal_pickup",
            skyAccess = true,
            tickLimit = 450)
    public void physicalPickupSplitsOneItemAndPreservesItsComponentsAcrossReload(TestContext c) {
        shore(c);
        var b = beaver(c, 20, 22);
        var stack = new ItemStack(Items.OAK_LOG, 3);
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal("River snack"));
        var item = drop(c, 20.7, 3, 22.7, stack);
        c.addInstantFinalTask(() -> {
            c.assertTrue(
                    b.mealFood().getCount() == 1,
                    "Arrival picks up exactly one mouthful, never the complete stack; activity=" + b.activity()
                            + ", pos=" + b.getPos() + ", item=" + item.getPos() + ", onGround=" + item.isOnGround()
                            + ", food=" + BeaverMeals.isFood(item.getStack()));
            c.assertTrue(
                    item.isAlive() && item.getStack().getCount() == 2, "Two items remain physically on the ground");
            c.assertTrue(
                    Text.literal("River snack").equals(b.mealFood().get(DataComponentTypes.CUSTOM_NAME)),
                    "Pickup preserves item components");
            NbtCompound saved = new NbtCompound();
            b.writeCustomDataToNbt(saved);
            var restored = BeaverContent.BEAVER.create(c.getWorld());
            restored.readCustomDataFromNbt(saved);
            c.assertTrue(
                    restored.mealFood().getCount() == 1
                            && restored.mealFood().isOf(Items.OAK_LOG)
                            && Text.literal("River snack")
                                    .equals(restored.mealFood().get(DataComponentTypes.CUSTOM_NAME)),
                    "Reload retains the same uneaten item without a second pickup");
            b.discard();
            restored.discard();
            item.discard();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_meal_water",
            skyAccess = true,
            tickLimit = 1400)
    public void aFloatingAppleIsBroughtToDryShoreBeforeUprightEating(TestContext c) {
        shore(c);
        var b = beaver(c, 18, 22);
        var apple = drop(c, 24.5, 2.8, 26.5, new ItemStack(Items.APPLE));
        c.addInstantFinalTask(() -> {
            c.assertTrue(
                    b.isEating(),
                    "A reachable floating item leads to the actual upright eating state; activity=" + b.activity()
                            + ", pos=" + b.getPos());
            c.assertTrue(b.mealFood().isOf(Items.APPLE) && !apple.isAlive(), "The real apple is now in its paws");
            c.assertTrue(
                    b.isOnGround() && !b.isTouchingWater(),
                    "Eating begins on a reachable dry shoreline, never floating in the river");
            c.assertTrue(
                    b.getBlockPos().getZ()
                                    < c.getAbsolutePos(new BlockPos(0, 0, 24)).getZ()
                            || b.getBlockPos().getZ()
                                    > c.getAbsolutePos(new BlockPos(0, 0, 28)).getZ(),
                    "The beaver physically returns to a bank");
            b.discard();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_meal_four",
            skyAccess = true,
            tickLimit = 1800)
    public void fourSequentialRealPortionsEndInAPersistentFullBellyNap(TestContext c) {
        shore(c);
        var b = beaver(c, 20, 22);
        NbtCompound saved = new NbtCompound();
        b.writeCustomDataToNbt(saved);
        // Fix only the already-tested random choice; every pickup, route and chew
        // below is the production server behaviour, one actual item at a time.
        var items = drop(c, 21.3, 3, 22.5, new ItemStack(Items.STICK, 4));
        c.runAtTick(5, () -> {
            c.assertTrue(
                    items.isOnGround(), "The four-portion save fixture begins after its real dropped food has settled");
            b.writeCustomDataToNbt(saved);
            saved.putInt("MealPlanned", 4);
            saved.putInt("MealSearchDelay", 0);
            b.readCustomDataFromNbt(saved);
        });
        c.addInstantFinalTask(() -> {
            c.assertTrue(
                    b.isMealSleeping(),
                    "Four actual sequential meals must transition to sleep; activity=" + b.activity() + ", eaten="
                            + b.mealItemsEaten() + ", pos=" + b.getPos() + ", item=" + items.getPos() + ", count="
                            + items.getStack().getCount() + ", onGround=" + items.isOnGround() + ", alive="
                            + items.isAlive());
            c.assertTrue(
                    b.mealItemsEaten() == 4 && b.mealFood().isEmpty() && !items.isAlive(),
                    "The four portions were consumed individually, with no fifth mouthful");
            c.assertTrue(
                    b.mealSleepTicks() >= 4800 && b.mealSleepTicks() <= 6000,
                    "Four portions produce a four-to-five-minute nap within the requested three-to-five-minute range");
            NbtCompound nap = new NbtCompound();
            b.writeCustomDataToNbt(nap);
            var copy = BeaverContent.BEAVER.create(c.getWorld());
            copy.readCustomDataFromNbt(nap);
            c.assertTrue(
                    copy.mealSleepTicks() == b.mealSleepTicks() && copy.isMealSleeping(),
                    "A reload retains the remaining nap instead of restarting it");
            c.assertTrue(
                    copy.damage(c.getWorld().getDamageSources().generic(), 1),
                    "Actual damage reaches the sleeping animal");
            c.assertTrue(
                    copy.mealSleepTicks() == 0 && copy.activity() == BeaverEntity.FLEEING,
                    "Damage wakes a sleeping beaver immediately");
            b.discard();
            copy.discard();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_meal_wake",
            skyAccess = true,
            tickLimit = 45)
    public void theLastSavedSecondsOfANapExpireAndOrdinaryAiResumes(TestContext c) {
        shore(c);
        var original = beaver(c, 20, 22);
        NbtCompound saved = new NbtCompound();
        BeaverEntity[] loaded = {null};
        c.runAtTick(5, () -> {
            c.assertTrue(
                    original.isOnGround() && !original.isTouchingWater(),
                    "The save fixture first physically settles on dry ground");
            // A genuine entity save includes OnGround, Motion and Pos. Restoring
            // only custom meal fields into a zero-velocity new spawn fabricates
            // contact state and correctly trips the airborne-sleeper wake guard.
            original.writeNbt(saved);
            saved.putInt("MealSleepTicks", 12);
            saved.putInt("MealEaten", 4);
            original.discard();
        });
        c.runAtTick(7, () -> {
            var restored = BeaverContent.BEAVER.create(c.getWorld());
            c.assertTrue(restored != null, "The entity type recreates a real saved beaver");
            restored.readNbt(saved);
            loaded[0] = restored;
            c.assertTrue(
                    c.getWorld().spawnEntity(restored),
                    "The original has unloaded before its saved identity is restored");
        });
        c.runAtTick(12, () -> {
            var b = loaded[0];
            c.assertTrue(
                    b != null && b.isMealSleeping() && b.mealSleepTicks() > 0 && b.mealSleepTicks() < 12,
                    "A native entity reload counts down the saved nap without waking or restarting: "
                            + (b == null
                                    ? "missing entity"
                                    : "remaining=" + b.mealSleepTicks() + ", activity=" + b.activity() + ", onGround="
                                            + b.isOnGround() + ", water=" + b.isTouchingWater() + ", velocity="
                                            + b.getVelocity()));
        });
        c.runAtTick(29, () -> {
            var b = loaded[0];
            c.assertTrue(
                    b != null
                            && !b.isMealSleeping()
                            && b.mealSleepTicks() == 0
                            && b.mealFood().isEmpty(),
                    "The remaining nap expires and releases the entity to its ordinary AI");
            c.assertTrue(
                    b.activity() == BeaverEntity.WALKING
                            || b.activity() == BeaverEntity.SWIMMING
                            || b.activity() == BeaverEntity.IDLE
                            || b.activity() == BeaverEntity.GROOMING,
                    "Wake-up must produce an ordinary live activity, not a stale sleeping pose: " + b.activity());
            b.discard();
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_meal_payload",
            skyAccess = true,
            tickLimit = 70)
    public void aWorkerWithTimberInItsMouthNeverPicksUpFood(TestContext c) {
        shore(c);
        var b = beaver(c, 20, 22);
        NbtCompound saved = new NbtCompound();
        b.writeCustomDataToNbt(saved);
        saved.putInt("TimberLoad", BeaverEntity.BRANCH_TIMBER);
        saved.putInt("TimberMaterials", 12);
        b.readCustomDataFromNbt(saved);
        var items = drop(c, 20.7, 3, 22.7, new ItemStack(Items.STICK, 4));
        c.runAtTick(40, () -> {
            c.assertTrue(
                    b.haulingTimber()
                            && b.pendingTimberMaterials() == 12
                            && b.mealFood().isEmpty(),
                    "Engineering timber remains the only mouth payload");
            c.assertTrue(
                    items.isAlive() && items.getStack().getCount() == 4,
                    "All dropped food remains untouched while the worker carries wood");
            b.discard();
            items.discard();
            c.complete();
        });
    }
}
