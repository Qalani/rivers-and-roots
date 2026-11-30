package dev.riversandroots.fishery;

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
import net.minecraft.util.math.Vec3d;

/** Real paired crew state, collision interruption and source-to-hands inventory contact. */
public final class FisherySocialGameTests implements FabricGameTest {
    private static int fish(FisherySkiffEntity skiff) {
        int count = 0;
        for (int n = 0; n < skiff.size(); n++)
            if (SustainableFisheryBlockEntity.isFish(skiff.getStack(n)))
                count += skiff.getStack(n).getCount();
        return count;
    }

    private static int total(FisheryDockhandGameTests.Fixture f) {
        return fish(f.skiff())
                + f.worker().carriedStack().getCount()
                + f.station().storedFish();
    }

    private static void tick(FisheryDockhandGameTests.Fixture f) {
        f.skiff().tick();
        f.worker().tick();
    }

    private static void untilHandoff(TestContext test, FisheryDockhandGameTests.Fixture f, int age) {
        for (int n = 0;
                n < 380
                        && (f.worker().socialType() != FisherySocialState.HANDOFF
                                || f.worker().socialAge(1) < age);
                n++) tick(f);
        test.assertTrue(
                f.worker().socialType() == FisherySocialState.HANDOFF
                        && f.worker().socialAge(1) >= age,
                "The real dock route reaches a visible handoff; worker="
                        + f.worker().getPos() + ", phase=" + f.worker().activity());
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_paired_social", tickLimit = 100)
    public void allEightSocialTypesHaveDifferentRolesBoundedPausesAndPersistedPartners(TestContext test) {
        var f = FisheryDockhandGameTests.setup(test, Direction.NORTH, 20, 20, false);
        var a = f.skiff();
        var b = f.station().loadedSkiffs().stream()
                .filter(hull -> hull != a)
                .findFirst()
                .orElseThrow();
        a.getRandom().setSeed(12020);
        b.getRandom().setSeed(912020);
        test.assertTrue(
                a.beginSocialWith(b, FisherySocialState.WAVE),
                "A real nearby crew pair begins its own randomized greeting");
        test.assertTrue(
                a.socialVariant() != b.socialVariant() && a.socialRole() != b.socialRole(),
                "Partners use independent gestures and opposite speaking roles");
        for (int n = 0; n < 1000; n++) {
            a.socialState().tick();
            b.socialState().tick();
        }
        for (int type = FisherySocialState.WAVE; type <= FisherySocialState.SHOW_CATCH; type++) {
            test.assertTrue(
                    FisherySocialState.startPair(a, b, type, type % 4, (type + 1) % 4, 0),
                    "Each characterful conversation uses the actual common paired controller");
            test.assertTrue(
                    a.socialPartnerId() == b.getId() && b.socialPartnerId() == a.getId(),
                    "Each person is looking at its actual loaded partner");
            Vec3d before = a.getPos();
            var proposed = new FisheryAnimation.Pose(before.add(0, 0, -.025), 0, 0, 18, false, false, 0, 0);
            boolean moved = a.drivePose(proposed, false);
            boolean pauses = type == FisherySocialState.CHAT
                    || type == FisherySocialState.BANTER
                    || type == FisherySocialState.SHOW_CATCH;
            test.assertTrue(
                    pauses ? !moved && a.getPos().equals(before) : moved,
                    "Only brief conversations hold a route; ordinary waves and nods preserve movement");
            for (int n = 0; n < 12; n++) {
                a.socialState().tick();
                b.socialState().tick();
            }
            NbtCompound saved = new NbtCompound();
            a.writeCustomDataToNbt(saved);
            var copy = FisheryEntities.SKIFF.create(test.getWorld());
            copy.readCustomDataFromNbt(saved);
            test.assertTrue(
                    copy.socialType() == type
                            && copy.socialRole() == a.socialRole()
                            && copy.socialVariant() == a.socialVariant()
                            && copy.socialAge(1) == a.socialAge(1),
                    "Saved social progress retains its type, individual variant and role");
            copy.discard();
            for (int n = 0; n < 120; n++) {
                a.socialState().tick();
                b.socialState().tick();
            }
            test.assertFalse(
                    a.socialActive() || b.socialActive(),
                    "Every ordinary exchange ends without leaving either hull paused");
        }
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_physical_handoff", tickLimit = 100)
    public void mixedCatchStaysInBoatUntilHandsMeetThenStaysWithWorkerUntilReleaseInAllFacings(TestContext test) {
        int index = 0;
        for (Direction facing : new Direction[] {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            var f = FisheryDockhandGameTests.setup(test, facing, 10 + (index % 2) * 18, 10 + (index++ / 2) * 18, true);
            ItemStack salmon = new ItemStack(Items.SALMON, 9);
            salmon.set(DataComponentTypes.CUSTOM_NAME, Text.literal("This boat's catch"));
            f.skiff().setStack(0, salmon);
            f.skiff().setStack(1, new ItemStack(Items.COD, 5));
            test.assertTrue(
                    f.worker().offerCollection(f.skiff(), f.berth()),
                    "A connected real outer boat requests collection");
            untilHandoff(test, f, 20);
            test.assertTrue(
                    fish(f.skiff()) == 14
                            && !f.worker().hasCargo()
                            && f.station().storedFish() == 0,
                    "Raising and offering the fish does not remove it from its source inventory");
            test.assertTrue(
                    f.worker().handoverPair()
                            && f.worker().handoverSourceSlot() == 0
                            && ItemStack.areItemsAndComponentsEqual(f.worker().handoverStack(), salmon),
                    "Both mixed-cargo positions and exact source components are captured before the animation moves its representative");
            Vec3d relative = f.worker().getPos().subtract(Vec3d.of(f.berth()).add(.5, 1.126, .5));
            test.assertTrue(
                    relative.x * facing.getOffsetX() + relative.z * facing.getOffsetZ() > .37
                            && f.worker().squaredDistanceTo(f.skiff()) < .9 * .9,
                    "The worker physically walks to the front deck edge within real handoff reach");
            untilHandoff(test, f, FisherySocialState.HANDOFF_CONTACT_TICK);
            test.assertTrue(
                    f.worker().hasCargo()
                            && f.worker().carriedStack().getCount() == 9
                            && fish(f.skiff()) == 5
                            && f.worker().handoverTransferred()
                            && f.skiff().handoverTransferred(),
                    "Contact transfers the actual nine fish exactly once, leaving cod in its own boat slot");
            test.assertTrue(
                    f.worker().activity() == FisheryDockhandEntity.COLLECTING
                            && f.worker().handoverPair(),
                    "The receiver keeps holding the same visible handoff until the hands have separated, retaining the original tray layout");
            for (int tick = 0; tick < 400 && f.station().storedFish() < 9; tick++) {
                tick(f);
                test.assertTrue(total(f) == 14, "Every visible handoff and walking frame conserves all14 real fish");
            }
            test.assertTrue(
                    f.station().storedFish() == 9 && !f.worker().hasCargo() && fish(f.skiff()) == 5,
                    "The dockhand visibly carries one chosen species home and leaves the other for its own collection");
        }
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_handoff_reload", tickLimit = 100)
    public void savingBeforeAndAfterContactPreservesTheSameReceiptAndNeverWithdrawsTwice(TestContext test) {
        var f = FisheryDockhandGameTests.setup(test, Direction.SOUTH, 20, 20, false);
        f.skiff().insertCargo(new ItemStack(Items.SALMON, 40));
        f.worker().offerCollection(f.skiff(), f.berth());
        untilHandoff(test, f, 24);
        reload(f);
        test.assertTrue(
                fish(f.skiff()) == 40 && !f.worker().hasCargo(),
                "Pre-contact reload retains the complete source stack");
        untilHandoff(test, f, 40);
        test.assertTrue(
                fish(f.skiff()) == 24 && f.worker().carriedStack().getCount() == 16,
                "Only the finite carried bundle changes ownership at contact");
        NbtCompound worker = new NbtCompound();
        f.worker().writeCustomDataToNbt(worker);
        var receipt = worker.getUuid("HandoverReceipt");
        reload(f);
        test.assertTrue(
                f.skiff().hasHandoverReceipt(receipt)
                        && f.skiff()
                                .transferHandover(receipt, new ItemStack(Items.SALMON), 16)
                                .isEmpty(),
                "The actual persisted source receipt rejects replay of the same removal");
        for (int n = 0; n < 260 && f.station().storedFish() < 16; n++) {
            tick(f);
            test.assertTrue(total(f) == 40, "A restored handoff has exactly one owner for every fish");
        }
        test.assertTrue(
                f.station().storedFish() == 16
                        && fish(f.skiff()) == 24
                        && !f.worker().hasCargo(),
                "Post-contact reload completes the same carried bundle without taking another");
        test.complete();
    }

    private static void reload(FisheryDockhandGameTests.Fixture f) {
        NbtCompound worker = new NbtCompound(), boat = new NbtCompound();
        f.worker().writeCustomDataToNbt(worker);
        f.skiff().writeCustomDataToNbt(boat);
        f.worker().readCustomDataFromNbt(worker);
        f.skiff().readCustomDataFromNbt(boat);
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_handoff_interrupt", tickLimit = 100)
    public void damageBeforeAndAfterContactPreservesTheCurrentPhysicalOwner(TestContext test) {
        int index = 0;
        for (boolean after : new boolean[] {false, true}) {
            var f = FisheryDockhandGameTests.setup(test, Direction.NORTH, 12 + index++ * 22, 20, false);
            f.skiff().insertCargo(new ItemStack(Items.COD, 7));
            f.worker().offerCollection(f.skiff(), f.berth());
            untilHandoff(test, f, after ? 40 : 20);
            f.skiff().damage(test.getWorld().getDamageSources().generic(), 1);
            tick(f);
            test.assertFalse(
                    f.skiff().socialActive() || f.worker().socialActive(),
                    "An actual hurt interruption clears both paired hand gestures");
            test.assertTrue(
                    after
                            ? f.worker().carriedStack().getCount() == 7 && fish(f.skiff()) == 0
                            : !f.worker().hasCargo() && fish(f.skiff()) == 7,
                    "Damage leaves the real fish with the actor who owned them at the contact boundary");
            test.assertTrue(total(f) == 7, "Interrupted previews never mint, drop or duplicate cargo");
        }
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_arrival_conversation", tickLimit = 100)
    public void aRandomDocksideArgumentCompletesOnceAndKeepsItsProgressAcrossReload(TestContext test) {
        var f = FisheryDockhandGameTests.setup(test, Direction.WEST, 20, 20, false);
        long selected = 0;
        while (f.skiff().getCrewPersonality().chooseSocial(net.minecraft.util.math.random.Random.create(selected), true)
                != FisherySocialState.BANTER) selected++;
        f.worker().getRandom().setSeed(selected);
        f.skiff().insertCargo(new ItemStack(Items.SALMON, 6));
        f.worker().offerCollection(f.skiff(), f.berth());
        for (int n = 0;
                n < 260
                        && (f.worker().activity() != FisheryDockhandEntity.COLLECTING
                                || f.worker().socialType() != FisherySocialState.BANTER
                                || f.worker().socialAge(1) < 20);
                n++) tick(f);
        test.assertTrue(
                f.worker().activity() == FisheryDockhandEntity.COLLECTING
                        && f.worker().socialType() == FisherySocialState.BANTER,
                "A normal randomized arrival can become a face-to-face dockside argument before the handoff");
        float before = f.worker().socialAge(1);
        reload(f);
        tick(f);
        test.assertTrue(
                f.worker().socialType() == FisherySocialState.BANTER
                        && f.worker().socialAge(1) >= before,
                "Reloading mid-conversation resumes the existing role and progress without replaying the greeting");
        test.assertTrue(
                fish(f.skiff()) == 6 && !f.worker().hasCargo(),
                "The catch remains in the boat throughout its dockside conversation");
        untilHandoff(test, f, 20);
        reload(f);
        tick(f);
        NbtCompound saved = new NbtCompound();
        f.worker().writeCustomDataToNbt(saved);
        test.assertTrue(
                saved.getBoolean("ArrivalGreetingDone")
                        && f.worker().socialType() == FisherySocialState.HANDOFF
                        && f.worker().socialAge(1) >= 20,
                "Once the conversation finishes, a reload cannot insert it again inside the handoff");
        untilHandoff(test, f, 40);
        test.assertTrue(
                total(f) == 6 && f.worker().carriedStack().getCount() == 6,
                "The delayed offer still transfers the same six actual fish at hand contact");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_handoff_watchdog", tickLimit = 100)
    public void aMissingOwnerCannotLeaveAValidLoadedBoatWaitingForAnUntickedHandoffForever(TestContext test) {
        var f = FisheryDockhandGameTests.setup(test, Direction.NORTH, 20, 20, false);
        f.skiff().insertCargo(new ItemStack(Items.COD, 4));
        f.worker().offerCollection(f.skiff(), f.berth());
        untilHandoff(test, f, 20);
        test.getWorld()
                .setBlockState(
                        f.core(),
                        net.minecraft.block.Blocks.AIR.getDefaultState(),
                        net.minecraft.block.Block.NOTIFY_ALL);
        for (int n = 0; n < 15; n++) tick(f);
        test.assertFalse(
                f.skiff().socialActive() || f.worker().socialActive(),
                "The bounded handshake watchdog releases both actors when owner validation stops the collection clock");
        test.assertTrue(
                fish(f.skiff()) == 4 && !f.worker().hasCargo(),
                "An abandoned pre-contact handshake leaves all real fish in their boat");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_handoff_player_withdrawal",
            tickLimit = 100)
    public void realPlayerWithdrawalsCancelTheOfferBeforeContactAndTheHeldPreviewAfterContact(TestContext test) {
        int index = 0;
        for (boolean afterContact : new boolean[] {false, true}) {
            var f = FisheryDockhandGameTests.setup(test, Direction.NORTH, 12 + index++ * 22, 20, false);
            ItemStack named = new ItemStack(Items.SALMON, 7);
            named.set(DataComponentTypes.CUSTOM_NAME, Text.literal("The catch collected by hand"));
            f.skiff().setStack(0, named.copy());
            f.skiff().setStack(1, new ItemStack(Items.COD, 3));
            test.assertTrue(
                    f.worker().offerCollection(f.skiff(), f.berth()), "The mixed cargo starts a real collection");
            untilHandoff(test, f, afterContact ? 40 : 20);
            var player = test.createMockCreativeServerPlayerInWorld();
            player.refreshPositionAndAngles(
                    f.worker().getX() + 1, f.worker().getY(), f.worker().getZ(), 0, 0);
            if (afterContact) {
                test.assertTrue(
                        f.worker().interact(player, Hand.MAIN_HAND).isAccepted(),
                        "A real right-click collects the bundle from the worker after hand contact");
                test.assertFalse(
                        f.worker().hasCargo(), "The actual carried stack has moved into the player's inventory");
            } else {
                test.assertTrue(
                        f.skiff().interact(player, Hand.MAIN_HAND).isAccepted(),
                        "A real right-click opens the source boat's inventory");
                ItemStack part = player.currentScreenHandler.getSlot(0).takeStack(3);
                player.getInventory().insertStack(part);
                test.assertTrue(
                        f.worker().socialType() == FisherySocialState.HANDOFF
                                && f.skiff().hasHandoverFish(named),
                        "A partial withdrawal keeps the offer valid while matching real fish remain in the source");
                ItemStack rest = player.currentScreenHandler.getSlot(0).takeStack(4);
                player.getInventory().insertStack(rest);
                player.closeHandledScreen();
            }
            test.assertFalse(
                    f.worker().socialActive() || f.skiff().socialActive(),
                    "The inventory interaction immediately clears both paired poses, without waiting for the contact or release clock");
            test.assertTrue(
                    f.worker().handoverStack().isEmpty()
                            && f.skiff().handoverStack().isEmpty(),
                    "Neither actor displays a fish now owned by the player");
            tick(f);
            test.assertTrue(
                    f.worker().activity() == FisheryDockhandEntity.RETURNING
                            && !f.worker().hasCargo(),
                    "The canceled collection returns safely rather than restarting its stale offered stack");
            for (int n = 0; n < 100; n++) tick(f);
            int collected = 0;
            for (int n = 0; n < player.getInventory().size(); n++) {
                ItemStack stack = player.getInventory().getStack(n);
                if (ItemStack.areItemsAndComponentsEqual(stack, named)) collected += stack.getCount();
            }
            test.assertTrue(
                    collected == 7
                            && fish(f.skiff()) == 3
                            && f.station().storedFish() == 0
                            && !f.worker().hasCargo(),
                    "All seven named fish remain with the player and all three cod remain in the boat, with no later replay");
            player.discard();
        }
        test.complete();
    }
}
