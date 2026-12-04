package dev.riversandroots.riverkeeper;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Decks stand on legs down to the bed, ride lattice arches over deep water, and are refused too far out. */
public final class DeckSupportGameTests implements FabricGameTest {
    /** Solid stone from x0 to x1 and z0 to z1, y 0 to 8, with open air above; pits are then cut into it. */
    private static void rock(TestContext c, int x0, int x1, int z0, int z1) {
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++)
                for (int y = 0; y <= 11; y++) c.setBlockState(x, y, z, y <= 8 ? Blocks.STONE : Blocks.AIR);
    }

    /** One column cut into the rock: water from {@code bed + 1} to {@code water}, air above that up to y 8. */
    private static void pit(TestContext c, int x, int z, int bed, int water) {
        for (int y = bed + 1; y <= 8; y++) c.setBlockState(x, y, z, y <= water ? Blocks.WATER : Blocks.AIR);
    }

    private static BlockState deck(Direction facing) {
        return RiverkeeperBuildings.BOARDWALK.getDefaultState().with(RiverkeeperBoardwalkBlock.FACING, facing);
    }

    private static boolean support(TestContext c, int x, int y, int z) {
        return c.getBlockState(new BlockPos(x, y, z)).isOf(RiverkeeperBuildings.DECK_SUPPORT);
    }

    private static int shape(TestContext c, int x, int y, int z) {
        BlockState state = c.getBlockState(new BlockPos(x, y, z));
        return state.isOf(RiverkeeperBuildings.DECK_SUPPORT) ? state.get(RiverkeeperDeckSupportBlock.SHAPE) : -1;
    }

    private static boolean water(TestContext c, int x, int y, int z) {
        BlockState state = c.getBlockState(new BlockPos(x, y, z));
        return state.isOf(Blocks.WATER) && state.getFluidState().isStill();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "deck_supports", skyAccess = true, tickLimit = 60)
    public void legsStandOnTheBedThroughUpToThreeBlocksAndGoWithTheDeck(TestContext c) {
        rock(c, 1, 12, 3, 7);
        pit(c, 3, 5, 4, 7); // three blocks of water
        pit(c, 6, 5, 6, 6); // one block of air
        pit(c, 9, 5, 1, 7); // six blocks of water
        pit(c, 11, 5, 3, 3); // five blocks of air
        for (int x : new int[] {3, 6, 9, 11}) c.setBlockState(x, 8, 5, deck(Direction.NORTH));
        c.runAtTick(10, () -> {
            for (int y = 5; y <= 7; y++) {
                c.assertTrue(shape(c, 3, y, 5) == DeckSpan.LEG, "A leg stands in the water at y " + y);
                c.assertTrue(
                        c.getBlockState(new BlockPos(3, y, 5)).get(RiverkeeperDeckSupportBlock.WATERLOGGED),
                        "and the water stays round it");
                c.assertTrue(
                        c.getBlockState(new BlockPos(3, y, 5)).get(RiverkeeperDeckSupportBlock.AXIS)
                                == Direction.Axis.Z,
                        "Its ties run with the walkway");
            }
            c.assertTrue(c.getBlockState(new BlockPos(3, 4, 5)).isOf(Blocks.STONE), "The bed is left alone");
            c.assertTrue(shape(c, 6, 7, 5) == DeckSpan.LEG, "A leg also reaches dry ground below a raised deck");
            c.assertFalse(
                    c.getBlockState(new BlockPos(6, 7, 5)).get(RiverkeeperDeckSupportBlock.WATERLOGGED),
                    "and holds no water there");
            c.assertTrue(
                    !c.getBlockState(new BlockPos(6, 7, 5))
                            .getCollisionShape(c.getWorld(), c.getAbsolutePos(new BlockPos(6, 7, 5)))
                            .isEmpty(),
                    "Legs are solid timber");
            c.assertTrue(water(c, 9, 7, 5), "Six deep with no legs nearby, a lone deck gets no arch");
            c.assertTrue(c.getBlockState(new BlockPos(11, 7, 5)).isAir(), "nor does a deck over a dry drop");
            c.setBlockState(3, 8, 5, Blocks.AIR);
        });
        c.runAtTick(20, () -> {
            for (int y = 5; y <= 7; y++)
                c.assertTrue(water(c, 3, y, 5), "With the deck gone its legs go, leaving the water at y " + y);
            c.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "deck_supports", skyAccess = true, tickLimit = 60)
    public void aLatticeArchCarriesTheDecksAcrossDeepWaterFromLegsToLegs(TestContext c) {
        rock(c, 1, 15, 6, 10);
        for (int x = 2; x <= 14; x++) pit(c, x, 8, x <= 3 || x >= 13 ? 6 : 0, 7);
        for (int x = 2; x <= 14; x++) c.setBlockState(x, 8, 8, deck(Direction.EAST));
        c.runAtTick(10, () -> {
            for (int x : new int[] {2, 3, 13, 14})
                c.assertTrue(shape(c, x, 7, 8) == DeckSpan.LEG, "The banks' decks stand on legs at x " + x);
            for (int y = 5; y <= 7; y++) {
                c.assertTrue(support(c, 4, y, 8) && support(c, 12, y, 8), "The arch springs from the legs at y " + y);
                c.assertTrue(
                        shape(c, 4, y, 8) == DeckSpan.reversed(shape(c, 12, y, 8)),
                        "and mirrors itself across the span");
            }
            c.assertTrue(water(c, 4, 4, 8), "never deeper than legs would go");
            c.assertTrue(DeckSpan.chord(shape(c, 8, 7, 8)) != null, "At mid-span the rib rises to the deck");
            c.assertTrue(water(c, 8, 6, 8), "leaving the water open below it");
            for (int x = 4; x <= 12; x++) {
                BlockState top = c.getBlockState(new BlockPos(x, 7, 8));
                c.assertTrue(
                        top.isOf(RiverkeeperBuildings.DECK_SUPPORT)
                                && top.get(RiverkeeperDeckSupportBlock.AXIS) == Direction.Axis.X
                                && top.get(RiverkeeperDeckSupportBlock.WATERLOGGED),
                        "Every deep deck is carried, along the span, in the water: " + x);
            }
            c.setBlockState(8, 8, 8, Blocks.AIR);
        });
        c.runAtTick(20, () -> {
            c.assertTrue(water(c, 8, 7, 8), "Take out the middle deck and its part of the arch goes");
            c.assertTrue(
                    support(c, 7, 7, 8) && support(c, 9, 7, 8),
                    "and each half becomes a bracket out from its own bank");
            c.complete();
        });
    }

    private static ActionResult use(PlayerEntity player, ItemStack stack, BlockPos clicked) {
        player.setStackInHand(Hand.MAIN_HAND, stack);
        return stack.useOnBlock(new ItemUsageContext(
                player,
                Hand.MAIN_HAND,
                new BlockHitResult(Vec3d.ofCenter(clicked).add(0, .5, 0), Direction.UP, clicked, false)));
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "deck_supports", skyAccess = true, tickLimit = 40)
    public void aDeckTooFarOutOverDeepWaterToBeCarriedIsRefused(TestContext c) {
        rock(c, 1, 24, 12, 17);
        for (int x = 2; x <= 23; x++) pit(c, x, 13, x == 2 ? 6 : 0, 7);
        for (int x = 2; x <= 17; x++) c.setBlockState(x, 8, 13, deck(Direction.EAST));
        PlayerEntity player = c.createMockPlayer(GameMode.SURVIVAL);
        BlockPos start = c.getAbsolutePos(new BlockPos(2, 8, 13));
        player.refreshPositionAndAngles(start.getX() + .5, start.getY() + 1, start.getZ() + .5, -90, 30);
        ItemStack planks = new ItemStack(RiverkeeperBuildings.BOARDWALK, 4);
        c.assertTrue(use(player, planks, start).isAccepted(), "The sixteenth deck out over deep water is laid");
        c.assertTrue(
                c.getBlockState(new BlockPos(18, 8, 13)).isOf(RiverkeeperBuildings.BOARDWALK),
                "at the end of the walkway");
        c.assertFalse(use(player, planks, start).isAccepted(), "The seventeenth would hang unsupported");
        c.assertTrue(c.getBlockState(new BlockPos(19, 8, 13)).isAir(), "so nothing is placed");
        c.assertTrue(planks.getCount() == 3, "and only the one plank is used: " + planks.getCount());

        // A footbridge from a solid bank reaches out over the water on a bracket; one out in the open does not.
        for (int x = 2; x <= 10; x++) pit(c, x, 16, x == 2 ? 7 : 0, 7);
        ItemStack bridge = new ItemStack(RiverkeeperBuildings.FOOTBRIDGE, 2);
        BlockPos bank = c.getAbsolutePos(new BlockPos(2, 7, 16));
        player.refreshPositionAndAngles(bank.getX() - 3.5, bank.getY() + 1, bank.getZ() + .5, -90, 30);
        c.assertFalse(
                use(player, bridge, bank.east(5)).isAccepted(),
                "A footbridge out over deep water with nothing under it is refused");
        c.assertTrue(use(player, bridge, bank).isAccepted(), "From the bank it is placed");
        c.assertTrue(bridge.getCount() == 1, "using one footbridge");
        c.runAtTick(15, () -> {
            c.assertTrue(
                    support(c, 3, 7, 16) && support(c, 4, 7, 16), "Its deep end rides a bracket out from the bank");
            c.assertTrue(c.getBlockState(new BlockPos(2, 7, 16)).isOf(Blocks.STONE), "Its near end sits on the bank");
            c.complete();
        });
    }
}
