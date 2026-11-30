package dev.riversandroots.fishery;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Uses real block-item placement: looking from a bank into the river must launch towards the river. */
public final class DeliveryLandingOrientationGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static void clear(TestContext test, BlockPos pos) {
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                for (int y = 0; y <= 4; y++)
                    test.getWorld().setBlockState(pos.add(dx, y, dz), Blocks.AIR.getDefaultState(), FLAGS);
    }

    private static ItemUsageContext context(TestContext test, BlockPos pos, Direction look, Direction bankSide) {
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        BlockPos bank = pos.offset(bankSide);
        test.getWorld().setBlockState(bank, Blocks.DIRT.getDefaultState(), FLAGS);
        player.refreshPositionAndAngles(bank.getX() + .5, bank.getY() + 1, bank.getZ() + .5, look.asRotation(), 20);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(RiverDeliveryContent.LANDING.asItem()));
        Direction clicked = bankSide.getOpposite();
        Vec3d hit = Vec3d.ofCenter(bank).add(Vec3d.of(clicked.getVector()).multiply(.5));
        return new ItemUsageContext(player, Hand.MAIN_HAND, new BlockHitResult(hit, clicked, bank, false));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "landing_directional_item_placement")
    public void placingFromEachBankFacesTheRealOpenRiverRatherThanThePlayer(TestContext test) {
        var world = test.getWorld();
        int n = 0;
        for (Direction front : Direction.Type.HORIZONTAL) {
            BlockPos pos = test.getAbsolutePos(new BlockPos(5 + n++ * 7, 5, 5));
            clear(test, pos);
            world.setBlockState(pos, Blocks.WATER.getDefaultState(), FLAGS);
            world.setBlockState(pos.offset(front), Blocks.WATER.getDefaultState(), FLAGS);
            var context = context(test, pos, front, front.getOpposite());
            ItemStack stack = context.getStack();
            var result = stack.getItem().useOnBlock(context);
            test.assertTrue(
                    result.isAccepted() && stack.isEmpty(),
                    "The real landing item places and consumes one block from the bank: " + front);
            var state = world.getBlockState(pos);
            var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(pos);
            test.assertTrue(
                    state.isOf(RiverDeliveryContent.LANDING)
                            && state.get(RiverDeliveryLandingBlock.FACING) == front
                            && state.get(RiverDeliveryLandingBlock.WATERLOGGED),
                    "The arrow/facing points away from the player into the water, preserving waterlogging: " + front);
            test.assertTrue(
                    landing.launchWater().equals(pos.offset(front))
                            && FisheryManager.navigableSurface(world, landing.launchWater()),
                    "The visually marked river side is the actual navigable mooring column: " + front);
            test.assertTrue(
                    landing.mooringPosition().equals(Vec3d.of(pos.offset(front)).add(.5, .91, .5)),
                    "Actual boat approach and visual north-orientation agree in every cardinal rotation");
        }
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "landing_directional_open_water")
    public void blockedLookDirectionSelectsClearSurfaceWaterAndNeverClaimsTheBankIsUsable(TestContext test) {
        var world = test.getWorld();
        BlockPos pos = test.getAbsolutePos(new BlockPos(5, 5, 5));
        clear(test, pos);
        world.setBlockState(pos, Blocks.WATER.getDefaultState(), FLAGS);
        world.setBlockState(pos.north(), Blocks.STONE.getDefaultState(), FLAGS);
        world.setBlockState(pos.east(), Blocks.WATER.getDefaultState(), FLAGS);
        var context = context(test, pos, Direction.NORTH, Direction.SOUTH);
        var result = context.getStack().getItem().useOnBlock(context);
        test.assertTrue(
                result.isAccepted() && world.getBlockState(pos).get(RiverDeliveryLandingBlock.FACING) == Direction.EAST,
                "An obstructed preferred direction resolves to the only real clear-water berth");
        BlockPos dry = pos.east(8);
        clear(test, dry);
        world.setBlockState(dry, Blocks.WATER.getDefaultState(), FLAGS);
        var dryContext = context(test, dry, Direction.WEST, Direction.EAST);
        for (Direction direction : Direction.Type.HORIZONTAL)
            world.setBlockState(dry.offset(direction), Blocks.STONE.getDefaultState(), FLAGS);
        var state = RiverDeliveryContent.LANDING.getPlacementState(new ItemPlacementContext(dryContext));
        test.assertTrue(
                state.get(RiverDeliveryLandingBlock.FACING) == Direction.WEST,
                "With no usable neighbour, placement retains an honest visible preferred direction rather than inventing water");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "landing_directional_existing_save")
    public void existingSavedFacingStillMeansTheSameMooringAndGeometryAfterReload(TestContext test) {
        var world = test.getWorld();
        BlockPos pos = test.getAbsolutePos(new BlockPos(5, 5, 5));
        clear(test, pos);
        var oldState = RiverDeliveryContent.LANDING
                .getDefaultState()
                .with(RiverDeliveryLandingBlock.FACING, Direction.WEST)
                .with(RiverDeliveryLandingBlock.WATERLOGGED, true);
        world.setBlockState(pos, oldState, FLAGS);
        world.setBlockState(pos.west(), Blocks.WATER.getDefaultState(), FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(pos);
        var identity = landing.generationId();
        NbtCompound saved = landing.createNbt(world.getRegistryManager());
        var restored = new RiverDeliveryLandingBlockEntity(pos, oldState);
        restored.setWorld(world);
        restored.read(saved, world.getRegistryManager());
        test.assertTrue(
                restored.generationId().equals(identity)
                        && restored.launchFacing() == Direction.WEST
                        && restored.launchWater().equals(pos.west()),
                "The new placement rule never rotates an already-saved landing or changes its identity");
        var shape = oldState.getCollisionShape(world, pos);
        test.assertTrue(
                shape.getBoundingBoxes().stream().allMatch(box -> box.maxY <= 23.2 / 16 + .000001),
                "The visual directional inlay does not add collision height or obstruct workers");
        test.assertTrue(
                oldState.rotate(BlockRotation.CLOCKWISE_90).get(RiverDeliveryLandingBlock.FACING) == Direction.NORTH,
                "Block rotation retains the model's north/east/south/west convention");
        test.complete();
    }
}
