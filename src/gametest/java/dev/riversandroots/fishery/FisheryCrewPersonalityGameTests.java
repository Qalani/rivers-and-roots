package dev.riversandroots.fishery;

import dev.riversandroots.riverkeeper.RiverkeeperPennants;
import java.util.HashSet;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Direction;

/** Persistence and working-fishery tests, including the actual physical cargo handoff. */
public final class FisheryCrewPersonalityGameTests implements FabricGameTest {
    @GameTest(templateName = "riversandroots-test:habitat", batchId = "crew_identity_reload", tickLimit = 100)
    public void bothKindsOfCrewKeepNamesTraitsClothesAndCustomNamesAcrossFullEntityReloads(TestContext test) {
        var boat = FisheryEntities.SKIFF.create(test.getWorld());
        var worker = FisheryEntities.DOCKHAND.create(test.getWorld());
        boat.setUuid(new UUID(1220, 81));
        worker.setUuid(new UUID(1220, 82));
        boat.setCustomName(Text.literal("The Little Heron"));
        worker.setCustomName(Text.literal("Mabel"));
        boat.setStack(0, new ItemStack(Items.SALMON, 7));
        String boatName = boat.getCrewNickname(), workerName = worker.getCrewNickname();
        NbtCompound boatSaved = boat.writeNbt(new NbtCompound()), workerSaved = worker.writeNbt(new NbtCompound());
        var boatCopy = FisheryEntities.SKIFF.create(test.getWorld());
        var workerCopy = FisheryEntities.DOCKHAND.create(test.getWorld());
        boatCopy.readNbt(boatSaved);
        workerCopy.readNbt(workerSaved);
        test.assertTrue(
                boatCopy.getCrewNickname().equals(boatName)
                        && workerCopy.getCrewNickname().equals(workerName),
                "Server-generated nicknames are saved for both the boat operator and dockhand");
        test.assertTrue(
                boatCopy.getCrewPersonality() == boat.getCrewPersonality()
                        && workerCopy.getCrewPersonality() == worker.getCrewPersonality()
                        && boatCopy.getCrewOutfitVariant() == boat.getCrewOutfitVariant()
                        && workerCopy.getCrewAccentColor() == worker.getCrewAccentColor(),
                "A full entity reload preserves the same persistent personality and outfit instead of rerolling them");
        test.assertTrue(
                boatCopy.getName().getString().equals("The Little Heron")
                        && workerCopy.getName().getString().equals("Mabel"),
                "Player-supplied entity names override the generated display name without destroying the crew identity");
        test.assertTrue(
                boatCopy.getStack(0).isOf(Items.SALMON) && boatCopy.getStack(0).getCount() == 7,
                "Adding identity NBT preserves the actual existing cargo");
        boatCopy.setCustomName(null);
        workerCopy.setCustomName(null);
        test.assertTrue(
                boatCopy.getName().getString().contains(boatName)
                        && workerCopy.getName().getString().contains(workerName),
                "Default interaction and inventory names identify their actual lasting worker");
        boat.discard();
        worker.discard();
        boatCopy.discard();
        workerCopy.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "crew_identity_legacy", tickLimit = 100)
    public void legacyWorldDefaultsAreStablePerUuidAndNeverConsumeTripRandomness(TestContext test) {
        var personalities = new HashSet<FisheryCrewPersonality>();
        var names = new HashSet<String>();
        for (int n = 0; n < 64; n++) {
            UUID id = new UUID(8220000L + n, 4537L * n + 17);
            var first = FisheryEntities.SKIFF.create(test.getWorld());
            var second = FisheryEntities.SKIFF.create(test.getWorld());
            first.setUuid(id);
            second.setUuid(id);
            first.getRandom().setSeed(933);
            first.readCustomDataFromNbt(new NbtCompound());
            second.readCustomDataFromNbt(new NbtCompound());
            NbtCompound a = new NbtCompound(), b = new NbtCompound();
            first.writeCustomDataToNbt(a);
            second.writeCustomDataToNbt(b);
            test.assertTrue(
                    a.getCompound("RiverkeeperCrew").equals(b.getCompound("RiverkeeperCrew")),
                    "An old entity's UUID gives the same first identity each time an unmodified legacy save is loaded");
            test.assertTrue(
                    first.getRandom().nextLong()
                            == net.minecraft.util.math.random.Random.create(933).nextLong(),
                    "Assigning or reading an identity does not consume the boat's trip and collision random stream");
            personalities.add(first.getCrewPersonality());
            names.add(first.getCrewNickname());
            first.discard();
            second.discard();
        }
        test.assertTrue(
                personalities.size() == 4 && names.size() > 20,
                "Legacy fleets receive a varied selection of lasting characters rather than a shared default identity");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "crew_identity_corrupt", tickLimit = 100)
    public void malformedIdentityFieldsFallBackToBoundedStableValues(TestContext test) {
        var worker = FisheryEntities.DOCKHAND.create(test.getWorld());
        worker.setUuid(new UUID(1220, 989));
        NbtCompound original = new NbtCompound();
        worker.writeCustomDataToNbt(original);
        NbtCompound corrupt = original.copy(), identity = corrupt.getCompound("RiverkeeperCrew");
        identity.putString("Personality", "not_a_personality");
        identity.putInt("Outfit", Integer.MIN_VALUE);
        identity.putInt("Accent", Integer.MAX_VALUE);
        identity.putString("Nickname", "\u0000\n\u00a7");
        worker.readCustomDataFromNbt(corrupt);
        NbtCompound repaired = new NbtCompound();
        worker.writeCustomDataToNbt(repaired);
        test.assertTrue(
                original.getCompound("RiverkeeperCrew").equals(repaired.getCompound("RiverkeeperCrew")),
                "Malformed fields fall back to this same worker's identity, without global caches or a random reroll");
        identity.putString("Nickname", "A".repeat(1000));
        worker.readCustomDataFromNbt(corrupt);
        test.assertTrue(
                worker.getCrewNickname().length() == 32
                        && worker.getCrewOutfitVariant() >= 0
                        && worker.getCrewOutfitVariant() < 4,
                "Saved nicknames and visual detail indices have small finite network and render bounds");
        worker.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "crew_identity_work", tickLimit = 100)
    public void everyPersonalityFinishesItsArrivalExchangeAndPhysicallyDeliversTheSameFish(TestContext test) {
        int index = 0;
        for (var personality : FisheryCrewPersonality.values()) {
            var f = FisheryDockhandGameTests.setup(
                    test, Direction.NORTH, 10 + (index % 2) * 18, 10 + (index++ / 2) * 18, false);
            setPersonality(f.skiff(), personality);
            setPersonality(f.worker(), personality);
            String name = f.worker().getCrewNickname();
            f.skiff().setStack(0, new ItemStack(Items.SALMON, 9));
            test.assertTrue(
                    f.worker().offerCollection(f.skiff(), f.berth()),
                    "Every personality accepts an immediately available collection job");
            boolean inHands = false;
            boolean metAtContact = false;
            for (int tick = 0; tick < 480 && f.station().storedFish() < 9; tick++) {
                f.skiff().tick();
                f.worker().tick();
                int total = f.skiff().getStack(0).getCount()
                        + f.worker().carriedStack().getCount()
                        + f.station().storedFish();
                test.assertTrue(
                        total == 9,
                        "Character gestures and their randomized conversations conserve the same physical catch");
                inHands |= f.worker().hasCargo();
                metAtContact |= f.worker().socialType() == FisherySocialState.HANDOFF
                        && f.worker().handoverTransferred();
                if (tick == 100) {
                    NbtCompound save = new NbtCompound();
                    f.worker().writeCustomDataToNbt(save);
                    f.worker().readCustomDataFromNbt(save);
                }
            }
            test.assertTrue(
                    inHands
                            && metAtContact
                            && f.station().storedFish() == 9
                            && !f.worker().hasCargo(),
                    "Even shy, grumbling and talkative workers finish their finite greeting and handoff before returning to work");
            test.assertTrue(
                    f.worker().getCrewNickname().equals(name) && f.worker().getCrewPersonality() == personality,
                    "Repeated work ticks and a mid-job reload leave the same individual in place");
        }
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "crew_identity_interaction", tickLimit = 100)
    public void inspectingCrewDoesNotTakeCargoOrReplacePennantsAndNormalInteractionStillWorks(TestContext test) {
        var f = FisheryDockhandGameTests.setup(test, Direction.EAST, 20, 20, false);
        var player = test.createMockCreativeServerPlayerInWorld();
        player.setPosition(f.skiff().getPos().add(1, 0, 0));
        ItemStack pennant = new ItemStack(RiverkeeperPennants.BOAT_PENNANT);
        pennant.set(DataComponentTypes.CUSTOM_NAME, Text.literal("River club"));
        player.setStackInHand(Hand.MAIN_HAND, pennant);
        f.skiff().interact(player, Hand.MAIN_HAND);
        f.skiff().setStack(0, new ItemStack(Items.COD, 8));
        player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        player.setSneaking(true);
        test.assertTrue(
                f.skiff().interact(player, Hand.MAIN_HAND).isAccepted(),
                "Sneak-empty-hand can inspect a boat's named operator");
        test.assertTrue(
                player.currentScreenHandler == player.playerScreenHandler
                        && f.skiff().getStack(0).getCount() == 8
                        && f.skiff().hasPennant(),
                "Identity inspection neither opens cargo nor changes attached decorations");
        player.setSneaking(false);
        f.skiff().interact(player, Hand.MAIN_HAND);
        test.assertTrue(
                player.currentScreenHandler != player.playerScreenHandler
                        && player.currentScreenHandler.getSlot(0).getStack().getCount() == 8,
                "Ordinary right-click still opens the real nine-slot cargo inventory");
        player.closeHandledScreen();
        f.worker().offerCollection(f.skiff(), f.berth());
        for (int tick = 0; tick < 320 && !f.worker().hasCargo(); tick++) {
            f.skiff().tick();
            f.worker().tick();
        }
        test.assertTrue(f.worker().hasCargo(), "The worker first receives the actual fish at hand contact");
        player.setPosition(f.worker().getPos().add(1, 0, 0));
        player.setSneaking(true);
        f.worker().interact(player, Hand.MAIN_HAND);
        test.assertTrue(
                f.worker().carriedStack().getCount() == 8,
                "Inspecting a dockhand's personality leaves the carried catch in their hands");
        player.setSneaking(false);
        f.worker().interact(player, Hand.MAIN_HAND);
        test.assertFalse(f.worker().hasCargo(), "Ordinary dockhand interaction still retrieves the real carried stack");
        player.discard();
        test.complete();
    }

    private static void setPersonality(net.minecraft.entity.Entity crew, FisheryCrewPersonality personality) {
        NbtCompound saved = crew.writeNbt(new NbtCompound());
        saved.getCompound("RiverkeeperCrew").putString("Personality", personality.key());
        crew.readNbt(saved);
    }
}
