package dev.riversandroots.test;

import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.block.ReedBedBlock;
import dev.riversandroots.block.ReedFishing;
import dev.riversandroots.watershed.WatershedState;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.entity.vehicle.ChestBoatEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Server-world integration tests. These exercise real registries, loot tables,
 * fluid restoration, neighbor updates, entity movement, and status effects.
 */
public final class ReedGameTests implements FabricGameTest {
    private static final BlockPos REED = new BlockPos(3, 2, 3);

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void breakingLowerHalfDropsOneAndPreservesWater(TestContext context) {
        BlockPos absolute = placeReed(context, REED, true);
        context.assertTrue(context.getWorld().breakBlock(absolute, true), "Lower reed must break");
        context.runAtTick(2, () -> {
            assertRemovedWithWater(context, absolute);
            assertReedDropCount(context, absolute, 1);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void breakingUpperHalfDropsOneAndPreservesWater(TestContext context) {
        BlockPos absolute = placeReed(context, REED, true);
        context.assertTrue(context.getWorld().breakBlock(absolute.up(), true), "Upper reed must break");
        context.runAtTick(2, () -> {
            assertRemovedWithWater(context, absolute);
            assertReedDropCount(context, absolute, 1);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void substrateRemovalBreaksBothHalvesWithoutDuplicatingDrops(TestContext context) {
        BlockPos absolute = placeReed(context, REED, true);
        context.getWorld().setBlockState(absolute.down(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        context.runAtTick(2, () -> {
            assertRemovedWithWater(context, absolute);
            assertReedDropCount(context, absolute, 1);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void bankReedsWitherWhenDiagonalWaterIsRemoved(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos absolute = context.getAbsolutePos(REED);
        BlockPos bankWater = absolute.down().east();
        world.setBlockState(bankWater, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
        placeReed(context, REED, false);
        context.assertTrue(
                world.getBlockState(absolute).canPlaceAt(world, absolute),
                "A reed on a bank beside water must initially survive");

        // This water is diagonally below the plant, outside direct neighbor
        // notification. A random tick must catch the change without relying on one.
        world.setBlockState(bankWater, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
        context.forceRandomTick(REED);
        context.runAtTick(2, () -> {
            context.assertFalse(
                    world.getBlockState(absolute).isOf(ModBlocks.REED_BED),
                    "A dried bank must not keep its lower reed");
            context.assertFalse(
                    world.getBlockState(absolute.up()).isOf(ModBlocks.REED_BED),
                    "A dried bank must not leave an orphan upper reed");
            assertReedDropCount(context, absolute, 1);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void bucketDrainRechecksMoistureAndUpperHalfCannotBeWaterlogged(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos absolute = placeReed(context, REED, true);
        context.assertFalse(
                ModBlocks.REED_BED.canFillWithFluid(
                        null, world, absolute.up(), world.getBlockState(absolute.up()), Fluids.WATER),
                "The emergent upper half must reject waterlogging");
        ItemStack bucket = ModBlocks.REED_BED.tryDrainFluid(null, world, absolute, world.getBlockState(absolute));
        context.assertTrue(bucket.isOf(Items.WATER_BUCKET), "Draining a waterlogged base must fill the bucket");
        context.runAtTick(2, () -> {
            context.assertFalse(
                    world.getBlockState(absolute).isOf(ModBlocks.REED_BED),
                    "Draining the only water must immediately remove the unsupported reed");
            context.assertFalse(
                    world.getBlockState(absolute.up()).isOf(ModBlocks.REED_BED),
                    "Draining must not leave an orphan upper half");
            context.assertTrue(
                    world.getFluidState(absolute).isEmpty(),
                    "The drained source must not be recreated while dropping the reed");
            assertReedDropCount(context, absolute, 1);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void boatsAndChestBoatsStopWhileLivingEntitiesCanPass(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos absolute = placeReed(context, REED, true);
        BlockState state = world.getBlockState(absolute);
        BoatEntity boat = EntityType.BOAT.create(world);
        ChestBoatEntity chestBoat = EntityType.CHEST_BOAT.create(world);
        PigEntity pig = EntityType.PIG.create(world);
        context.assertTrue(
                boat != null && chestBoat != null && pig != null, "Vanilla test entities must be constructible");

        context.assertFalse(
                state.getCollisionShape(world, absolute, ShapeContext.of(boat)).isEmpty(),
                "An ordinary boat needs a solid reed barrier");
        context.assertFalse(
                state.getCollisionShape(world, absolute, ShapeContext.of(chestBoat))
                        .isEmpty(),
                "A chest boat needs the same solid reed barrier");
        context.assertTrue(
                state.getCollisionShape(world, absolute, ShapeContext.of(pig)).isEmpty(),
                "Living entities must be able to pass through reeds");
        context.assertTrue(
                state.getCollisionShape(world, absolute, ShapeContext.absent()).isEmpty(),
                "Default collision must remain empty for water/fishing queries");

        // The hot collision selector already returns vanilla singletons. Verify
        // identity as well as semantics before attributing allocations to reeds.
        var boatShape = state.getCollisionShape(world, absolute, ShapeContext.of(boat));
        var livingShape = state.getCollisionShape(world, absolute, ShapeContext.of(pig));
        var outline = state.getOutlineShape(world, absolute);
        for (int i = 0; i < 1000; i++) {
            context.assertTrue(
                    state.getCollisionShape(world, absolute, ShapeContext.of(boat)) == boatShape
                            && state.getCollisionShape(world, absolute, ShapeContext.of(chestBoat)) == boatShape,
                    "Boat collision calls reuse the full-cube singleton");
            context.assertTrue(
                    state.getCollisionShape(world, absolute, ShapeContext.of(pig)) == livingShape
                            && state.getCollisionShape(world, absolute, ShapeContext.absent()) == livingShape,
                    "Living and absent contexts reuse the empty singleton");
            context.assertTrue(state.getOutlineShape(world, absolute) == outline, "The plant outline is built once");
        }
        System.out.println(
                "RR_REED_SHAPE_REUSE collisionCalls=4000 distinctCollisionShapes=2 outlineCalls=1000 distinctOutlines=1");
        // Exercise the actual Entity.move collision path, not just a returned shape.
        boat.setPosition(absolute.getX() - 2.5, absolute.getY() + 0.15, absolute.getZ() + 0.5);
        boat.move(MovementType.SELF, new Vec3d(4, 0, 0));
        context.assertTrue(boat.getX() < absolute.getX(), "A moving boat must stop before entering a reed");
        chestBoat.setPosition(absolute.getX() - 2.5, absolute.getY() + 0.15, absolute.getZ() + 0.5);
        chestBoat.move(MovementType.SELF, new Vec3d(4, 0, 0));
        context.assertTrue(chestBoat.getX() < absolute.getX(), "A moving chest boat must stop before entering a reed");
        pig.setPosition(absolute.getX() - 2.5, absolute.getY(), absolute.getZ() + 0.5);
        pig.move(MovementType.SELF, new Vec3d(3, 0, 0));
        context.assertTrue(
                pig.getX() > absolute.getX() + 0.4, "A living entity must be able to move into the reed cluster");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 40)
    public void livingEntityInsideReedsReceivesSlowness(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos absolute = context.getAbsolutePos(REED);
        world.setBlockState(absolute.down().east(), Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
        placeReed(context, REED, false);
        PigEntity pig = EntityType.PIG.create(world);
        context.assertTrue(pig != null, "Vanilla pig must be constructible");
        // NoAI disables vanilla's travel/collision lifecycle entirely. Leave
        // normal AI enabled and zero only walking speed to keep the test local.
        pig.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED).setBaseValue(0.0);
        pig.setNoGravity(true);
        pig.age = 3;
        pig.setPosition(absolute.getX() - 1.5, absolute.getY(), absolute.getZ() + 0.5);
        world.spawnEntity(pig);
        pig.move(MovementType.SELF, new Vec3d(2, 0, 0));
        context.assertTrue(
                pig.hasStatusEffect(StatusEffects.SLOWNESS),
                "Moving into reeds must apply Slowness immediately, even between ten-tick boundaries");
        context.runAtTick(12, () -> {
            context.assertTrue(pig.age > 3, "The pig must actually tick in the server world");
            context.assertTrue(
                    pig.hasStatusEffect(StatusEffects.SLOWNESS),
                    "An actual living entity ticking inside reeds must receive Slowness");
            context.assertTrue(
                    pig.getStatusEffect(StatusEffects.SLOWNESS).getAmplifier() == 0,
                    "Reeds should give Slowness I, not an amplified or stacking effect");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void fishingChecksLocalReedsAndAppliesBoundedHabitatBonuses(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos reed = placeReed(context, new BlockPos(5, 2, 3), true);
        context.assertTrue(
                ReedFishing.hasNearbyReeds(world, reed.west(2), 2),
                "A reed on the radius boundary must benefit the nearby bobber");
        context.assertFalse(
                ReedFishing.hasNearbyReeds(world, reed.west(3), 2), "Reeds beyond the radius must not benefit fishing");
        context.assertFalse(
                ReedFishing.hasNearbyReeds(world, reed.west(2).north(2), 2),
                "Fishing distance must be circular rather than the scan's bounding square");

        assertMultiplier(context, false, WatershedState.NORMAL, 1.00);
        assertMultiplier(context, true, WatershedState.NORMAL, 0.88);
        assertMultiplier(context, true, WatershedState.THRIVING, 0.80);
        assertMultiplier(context, false, WatershedState.SPARSE, 1.18);
        assertMultiplier(context, true, WatershedState.SPARSE, 1.06);
        context.assertTrue(
                ReedFishing.waitMultiplier(true, WatershedState.THRIVING, 10, 10, 0) >= 0.25,
                "Even extreme tuning must leave a positive minimum wait multiplier");
        context.complete();
    }

    private static BlockPos placeReed(TestContext context, BlockPos relative, boolean waterlogged) {
        ServerWorld world = context.getWorld();
        BlockPos absolute = context.getAbsolutePos(relative);
        world.setBlockState(absolute.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(
                absolute,
                ModBlocks.REED_BED.getDefaultState().with(ReedBedBlock.WATERLOGGED, waterlogged),
                Block.NOTIFY_LISTENERS);
        world.setBlockState(
                absolute.up(),
                ModBlocks.REED_BED.getDefaultState().with(ReedBedBlock.HALF, DoubleBlockHalf.UPPER),
                Block.NOTIFY_ALL);
        context.assertTrue(
                world.getBlockState(absolute).isOf(ModBlocks.REED_BED), "Test fixture must contain a lower reed");
        context.assertTrue(
                world.getBlockState(absolute.up()).isOf(ModBlocks.REED_BED), "Test fixture must contain an upper reed");
        return absolute;
    }

    private static void assertRemovedWithWater(TestContext context, BlockPos absolute) {
        ServerWorld world = context.getWorld();
        context.assertFalse(world.getBlockState(absolute).isOf(ModBlocks.REED_BED), "The lower reed must be removed");
        context.assertFalse(
                world.getBlockState(absolute.up()).isOf(ModBlocks.REED_BED), "The upper reed must be removed too");
        context.assertTrue(
                world.getFluidState(absolute).isIn(FluidTags.WATER)
                        && world.getFluidState(absolute).isStill(),
                "Breaking reeds must preserve the original source-water block");
    }

    private static void assertReedDropCount(TestContext context, BlockPos absolute, int expected) {
        int count = context
                .getWorld()
                .getEntitiesByClass(ItemEntity.class, new Box(absolute).expand(2.0), item -> item.getStack()
                        .isOf(ModBlocks.REED_BED_ITEM))
                .stream()
                .mapToInt(item -> item.getStack().getCount())
                .sum();
        context.assertTrue(count == expected, "Expected exactly " + expected + " reed item, got " + count);
    }

    private static void assertMultiplier(TestContext context, boolean reeds, WatershedState state, double expected) {
        double actual = ReedFishing.waitMultiplier(reeds, state, 0.12, 0.08, 0.18);
        context.assertTrue(
                Math.abs(actual - expected) < 1.0e-9,
                "Wrong wait multiplier for " + state + " with reeds=" + reeds + ": " + actual);
    }
}
