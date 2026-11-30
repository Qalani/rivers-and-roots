package dev.riversandroots.fishery;

import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.Box;

/** Actual station/entity lifecycle checks: saved identities and real cargo are never replaced by render state. */
public final class FisheryFleetGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_fleet_saved_ids",
            skyAccess = true,
            tickLimit = 200)
    public void stationReloadReusesTheSameFiveHullsAndWorkerWithoutCopyingInventories(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 5);
        var station = fixture.fishery();
        final List<UUID>[] ids = new List[] {List.of()};
        final UUID[] worker = {null};
        test.runAtTick(60, () -> {
            test.assertTrue(
                    station.loadedSkiffs().size() == 5 && station.dockhand() != null,
                    "Five physical berths own five real hulls and one dockhand");
            ids[0] = station.loadedSkiffs().stream().map(Entity::getUuid).toList();
            worker[0] = station.dockhand().getUuid();
            station.loadedSkiffs().getFirst().insertCargo(new ItemStack(Items.DIAMOND, 7));
            NbtCompound saved = station.createNbt(test.getWorld().getRegistryManager());
            station.read(saved, test.getWorld().getRegistryManager());
            station.service(test.getWorld(), new FisheryManager.RuntimeState());
        });
        test.runAtTick(110, () -> {
            test.assertTrue(
                    station.loadedSkiffs().stream()
                                    .map(Entity::getUuid)
                                    .toList()
                                    .equals(ids[0])
                            && station.dockhand().getUuid().equals(worker[0]),
                    "Reloaded station references the same persistent crew instead of spawning duplicates");
            int diamonds = station.loadedSkiffs().stream()
                    .flatMap(skiff ->
                            java.util.stream.IntStream.range(0, skiff.size()).mapToObj(skiff::getStack))
                    .filter(stack -> stack.isOf(Items.DIAMOND))
                    .mapToInt(ItemStack::getCount)
                    .sum();
            test.assertTrue(
                    diamonds == 7, "The hull, rather than station NBT, remains sole owner of seven player cargo items");
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_fleet_unload",
            skyAccess = true,
            tickLimit = 240)
    public void anUnloadedHullIsNeverRespawnedAndItsSavedInventoryReconnects(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 1);
        var station = fixture.fishery();
        final NbtCompound[] saved = {null};
        final UUID[] original = {null};
        test.runAtTick(60, () -> {
            var skiff = station.loadedSkiffs().getFirst();
            original[0] = skiff.getUuid();
            skiff.insertCargo(new ItemStack(Items.EMERALD, 11));
            saved[0] = new NbtCompound();
            skiff.saveNbt(saved[0]);
            skiff.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        });
        test.runAtTick(130, () -> {
            test.assertTrue(
                    station.loadedSkiffs().isEmpty() && station.ownsSkiff(original[0]),
                    "An unloaded entity retains its UUID reservation; missing is not equivalent to destroyed");
            test.assertTrue(
                    FisheryCrewState.get(test.getWorld()).destroyedAt(original[0]) == Long.MIN_VALUE,
                    "Chunk unload cannot create a destruction receipt or a delayed duplicate");
            var reloaded = FisheryEntities.SKIFF.create(test.getWorld());
            reloaded.readNbt(saved[0]);
            test.assertTrue(
                    test.getWorld().spawnEntity(reloaded),
                    "The saved original entity can load again with its original UUID");
        });
        test.runAtTick(170, () -> {
            test.assertTrue(
                    station.loadedSkiffs().size() == 1
                            && station.loadedSkiffs().getFirst().getUuid().equals(original[0]),
                    "The fleet reconnects to its original physical hull");
            int gems = java.util.stream.IntStream.range(0, 9)
                    .mapToObj(station.loadedSkiffs().getFirst()::getStack)
                    .filter(stack -> stack.isOf(Items.EMERALD))
                    .mapToInt(ItemStack::getCount)
                    .sum();
            test.assertTrue(
                    gems == 11 && station.storedFish() == 0,
                    "Unload time grants no catch and preserves every real player item");
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_fleet_death",
            skyAccess = true,
            tickLimit = 900)
    public void destroyingAHullDropsCargoOnceAndRequiresACraftedReplacement(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 1);
        var station = fixture.fishery();
        final UUID[] original = {null};
        final List<UUID>[] drops = new List[] {List.of()};
        test.runAtTick(60, () -> {
            var skiff = station.loadedSkiffs().getFirst();
            original[0] = skiff.getUuid();
            Box area = skiff.getBoundingBox().expand(2);
            skiff.insertCargo(new ItemStack(Items.IRON_INGOT, 13));
            skiff.damage(test.getWorld().getDamageSources().genericKill(), 1000);
            var cargo = test.getWorld().getEntitiesByClass(ItemEntity.class, area, item -> item.getStack()
                    .isOf(Items.IRON_INGOT));
            test.assertTrue(
                    cargo.stream().mapToInt(item -> item.getStack().getCount()).sum() == 13,
                    "Hull destruction immediately drops exactly thirteen actual cargo items");
            // Floating items have normal drift. Follow their identities rather than
            // requiring them to stay within five blocks for the entire repair delay.
            drops[0] = cargo.stream().map(Entity::getUuid).toList();
            cargo.forEach(item -> item.setPickupDelay(32767));
        });
        test.runAtTick(
                300,
                () -> test.assertTrue(
                        station.loadedSkiffs().isEmpty(),
                        "A destroyed hull is not instantly replaced while its dropped inventory still exists"));
        test.runAtTick(760, () -> {
            test.assertTrue(
                    station.loadedSkiffs().isEmpty() && !station.ownsSkiff(original[0]),
                    "Destroyed craft are not regenerated for free after the old replacement delay");
            var facing = station.getCachedState().get(SustainableFisheryBlock.FACING);
            var berth = FisheryUpgrades.berthPositions(test.getWorld(), station.getPos(), station.getCachedState())
                    .getFirst();
            var replacement = FisheryTestProvisioning.placeCrewed(test, berth.offset(facing), facing);
            station.service(test.getWorld(), new FisheryManager.RuntimeState());
            test.assertTrue(
                    replacement.isEmpty() && !replacement.getUuid().equals(original[0]),
                    "A new crafted hull cannot inherit destroyed cargo");
            int dropped = drops[0].stream()
                    .map(test.getWorld()::getEntity)
                    .filter(ItemEntity.class::isInstance)
                    .map(ItemEntity.class::cast)
                    .mapToInt(item -> item.getStack().getCount())
                    .sum();
            test.assertTrue(dropped == 13, "The original thirteen real cargo items survive exactly once in the world");
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_partial_receiving",
            skyAccess = true,
            tickLimit = 80)
    public void aPartialDeliveryReturnsTheExactRemainderWithoutMutatingTheOfferedStack(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 1);
        var station = fixture.fishery();
        for (int slot = 0; slot < station.size(); slot++) station.setStack(slot, new ItemStack(Items.COD, 64));
        station.getStack(0).setCount(60);
        ItemStack offered = new ItemStack(Items.COD, 17);
        ItemStack remainder = station.acceptDockhandCatch(offered);
        test.assertTrue(
                offered.getCount() == 17
                        && remainder.getCount() == 13
                        && station.getStack(0).getCount() == 64,
                "Only four fish move into available storage and the same thirteen remain in the worker's returned stack");
        int stored = station.storedFish();
        ItemStack again = station.acceptDockhandCatch(remainder);
        test.assertTrue(
                again.getCount() == 13 && station.storedFish() == stored,
                "A full receiving inventory cannot consume or duplicate the carried remainder");
        test.complete();
    }
}
