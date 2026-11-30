package dev.riversandroots.fishery;

import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Actual registered hull interaction, damage, persistence and lossless cargo handling. */
public final class FisherySkiffGameTests implements FabricGameTest {
    private static FisherySkiffEntity skiff(TestContext test, int x) {
        FisherySkiffEntity skiff = FisheryEntities.SKIFF.create(test.getWorld());
        test.assertTrue(skiff != null, "Registered skiff creates a real entity");
        BlockPos at = test.getAbsolutePos(new BlockPos(x, 8, 20));
        skiff.refreshPositionAndAngles(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
        test.assertTrue(test.getWorld().spawnEntity(skiff), "A real skiff enters the world's entity lookup");
        return skiff;
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_skiff_interaction", tickLimit = 80)
    public void rightClickOpensRealCargoAndPlanksRepairActualDamage(TestContext test) {
        FisherySkiffEntity skiff = skiff(test, 20);
        var player = test.createMockCreativeServerPlayerInWorld();
        player.refreshPositionAndAngles(skiff.getX() + 1, skiff.getY(), skiff.getZ(), 0, 0);
        skiff.setStack(0, new ItemStack(Items.SALMON, 7));
        test.assertTrue(skiff.interact(player, Hand.MAIN_HAND).isAccepted(), "Right-click accepts the skiff hitbox");
        test.assertTrue(
                player.currentScreenHandler instanceof GenericContainerScreenHandler menu
                        && menu.getInventory() == skiff
                        && menu.getInventory().size() == 9,
                "The actual entity inventory backs the nine-slot screen");
        player.currentScreenHandler.getSlot(0).takeStack(3);
        test.assertTrue(
                skiff.getStack(0).getCount() == 4, "Taking cargo through the screen changes the real hull inventory");
        player.closeHandledScreen();
        test.assertTrue(
                skiff.canHit() && skiff.getBoundingBox().contains(skiff.getPos().add(0, .2, 0)),
                "The boat has a raycastable physical hull hitbox");
        test.assertTrue(
                skiff.damage(test.getWorld().getDamageSources().generic(), 6), "Damage reaches real skiff health");
        test.assertTrue(skiff.getHealth() == 14, "A skiff starts with twenty health points");
        var survival = test.createMockPlayer(GameMode.SURVIVAL);
        survival.setSneaking(true);
        survival.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.OAK_PLANKS, 2));
        test.assertTrue(
                skiff.interact(survival, Hand.MAIN_HAND).isAccepted(), "Sneak-use planks repairs a damaged hull");
        test.assertTrue(
                skiff.getHealth() == 18 && survival.getMainHandStack().getCount() == 1,
                "Each repair consumes one plank and restores four health");
        player.refreshPositionAndAngles(skiff.getX() + 20, skiff.getY(), skiff.getZ(), 0, 0);
        test.assertFalse(skiff.canPlayerUse(player), "A skiff that has sailed out of reach closes its cargo screen");
        skiff.discard();
        player.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_skiff_save", tickLimit = 80)
    public void boundCargoComponentsHealthAndClaimIdentitySurviveSaving(TestContext test) {
        FisherySkiffEntity original = skiff(test, 20);
        BlockPos owner = original.getBlockPos().south(3), berth = owner.north().down();
        UUID fleet = UUID.randomUUID();
        original.configure(owner, berth, fleet, 3);
        ItemStack named = new ItemStack(Items.SALMON, 64);
        named.set(DataComponentTypes.CUSTOM_NAME, Text.literal("River catch"));
        test.assertTrue(original.insertCargo(named).isEmpty(), "Named stacks insert without losing components");
        original.insertCargo(new ItemStack(Items.COD, 17));
        original.insertCargo(new ItemStack(Items.OAK_PLANKS, 13));
        original.setHealth(11);
        test.assertTrue(original.claimCatch(12345), "The first catch claim is accepted");
        NbtCompound saved = new NbtCompound();
        original.writeNbt(saved);
        FisherySkiffEntity copy = FisheryEntities.SKIFF.create(test.getWorld());
        copy.readNbt(saved);
        test.assertTrue(
                copy.ownerPos().equals(owner)
                        && copy.berthPos().equals(berth)
                        && copy.fleetId().equals(fleet)
                        && copy.fleetSlot() == 3
                        && copy.getHealth() == 11,
                "Owner generation, berth identity and actual hull health survive a world save");
        test.assertTrue(
                count(copy) == 94 && ItemStack.areItemsAndComponentsEqual(copy.getStack(0), named),
                "All player cargo and exact fish components survive entity NBT");
        test.assertFalse(copy.claimCatch(12345), "Reloading cannot grant the same completed trip twice");
        test.assertTrue(copy.claimCatch(12346), "A later distinct trip can earn a catch");
        ItemStack taken = copy.removeFish(8);
        test.assertTrue(
                taken.getCount() == 8 && ItemStack.areItemsAndComponentsEqual(taken, named) && count(copy) == 86,
                "A dockhand takes an exact real stack, leaving player cargo intact");
        original.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_skiff_destroy", tickLimit = 80)
    public void destroyingHullDropsItsActualCargoOnlyOnce(TestContext test) {
        FisherySkiffEntity skiff = skiff(test, 20);
        skiff.insertCargo(new ItemStack(Items.SALMON, 64));
        skiff.insertCargo(new ItemStack(Items.COD, 17));
        skiff.insertCargo(new ItemStack(Items.OAK_PLANKS, 13));
        Box area = skiff.getBoundingBox().expand(3);
        var damage = test.getWorld().getDamageSources().genericKill();
        test.assertTrue(skiff.damage(damage, 1000), "A real damaging hit destroys a hull");
        skiff.onDeath(damage);
        skiff.onDeath(damage);
        int dropped = test
                .getWorld()
                .getEntitiesByClass(
                        ItemEntity.class,
                        area,
                        item -> item.getStack().isOf(Items.SALMON)
                                || item.getStack().isOf(Items.COD)
                                || item.getStack().isOf(Items.OAK_PLANKS))
                .stream()
                .mapToInt(item -> item.getStack().getCount())
                .sum();
        test.assertTrue(
                dropped == 94 && skiff.isEmpty(),
                "Death scatters every cargo item once; repeated callbacks drop nothing extra (" + dropped + ")");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_skiff_entity_motion", tickLimit = 80)
    public void serverPoseMovesHitboxAndAnUnownedLoadedBoatKeepsCargo(TestContext test) {
        FisherySkiffEntity empty = skiff(test, 18), loaded = skiff(test, 22);
        Vec3d target = loaded.getPos().add(.32, -.09, .27);
        loaded.drivePose(new FisheryAnimation.Pose(target, 45, -30, 18, false, true, .2F, 1), true);
        test.assertTrue(
                loaded.getPos().distanceTo(target) < .000001
                        && loaded.docked()
                        && loaded.getBoundingBox().contains(target.add(0, .2, 0)),
                "Movement updates the physical entity and its hitbox, not just its renderer");
        loaded.insertCargo(new ItemStack(Items.COD, 3));
        loaded.releaseFromFishery();
        empty.releaseFromFishery();
        NbtCompound emptySave = new NbtCompound(), loadedSave = new NbtCompound();
        empty.writeCustomDataToNbt(emptySave);
        loaded.writeCustomDataToNbt(loadedSave);
        emptySave.putInt("ReleasedEmptyTicks", 599);
        loadedSave.putInt("ReleasedEmptyTicks", 599);
        empty.readCustomDataFromNbt(emptySave);
        loaded.readCustomDataFromNbt(loadedSave);
        test.runAtTick(6, () -> {
            test.assertTrue(
                    empty.isAlive() && !empty.isRemoved(),
                    "An empty old hull now remains a reclaimable physical possession after its old retirement countdown");
            test.assertTrue(
                    loaded.isAlive()
                            && !loaded.isRemoved()
                            && loaded.getStack(0).getCount() == 3,
                    "Retirement never deletes a loaded orphan's real cargo");
            test.assertTrue(
                    loaded.getPos().distanceTo(target) < .0001,
                    "A paused hull stays at its saved water position without gravity or mob AI drift");
            loaded.discard();
            test.complete();
        });
    }

    private static int count(FisherySkiffEntity entity) {
        int n = 0;
        for (int i = 0; i < entity.size(); i++) n += entity.getStack(i).getCount();
        return n;
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_skiff_mixed_cargo", tickLimit = 80)
    public void mixedCargoUsesTwoDistinctVisibleSlotsAndUpdatesWithoutInventingFish(TestContext test) {
        var boat = skiff(test, 20);
        ItemStack salmon = new ItemStack(Items.SALMON, 7);
        salmon.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Careful catch"));
        boat.insertCargo(salmon);
        boat.insertCargo(new ItemStack(Items.COD, 5));
        boat.insertCargo(new ItemStack(Items.DIAMOND, 3));
        test.assertTrue(
                boat.visibleCargoFish(0).isOf(Items.SALMON)
                        && boat.visibleCargoFish(1).isOf(Items.COD)
                        && boat.visibleCargoFish(0).getCount() == 1
                        && boat.visibleCargoFish(1).getCount() == 1
                        && count(boat) == 15,
                "Two distinct cargo representatives occupy separate renderer slots without changing actual stack counts");
        NbtCompound saved = new NbtCompound();
        boat.writeNbt(saved);
        var copy = FisheryEntities.SKIFF.create(test.getWorld());
        copy.readNbt(saved);
        test.assertTrue(
                ItemStack.areItemsAndComponentsEqual(copy.visibleCargoFish(0), salmon)
                        && copy.visibleCargoFish(1).isOf(Items.COD)
                        && count(copy) == 15,
                "Reload rebuilds both display slots from the exact persisted inventory, including named components");
        var removed = copy.removeFish(16);
        test.assertTrue(
                removed.getCount() == 7
                        && copy.visibleCargoFish(0).isOf(Items.COD)
                        && copy.visibleCargoFish(1).isOf(Items.DIAMOND)
                        && count(copy) == 8,
                "Dockhand collection removes the first representative and moves remaining cod to the first display slot");
        copy.removeFish(16);
        test.assertTrue(
                copy.visibleCargoFish(0).isOf(Items.DIAMOND)
                        && copy.visibleCargoFish(1).isEmpty()
                        && count(copy) == 3,
                "Removing all fish exposes the remaining real parcel cargo without losing or inventing items");
        boat.discard();
        test.complete();
    }
}
