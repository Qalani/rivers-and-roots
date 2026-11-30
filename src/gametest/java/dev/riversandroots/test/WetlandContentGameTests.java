package dev.riversandroots.test;

import dev.riversandroots.content.WetlandContent;
import dev.riversandroots.content.WetlandPlantBlock;
import dev.riversandroots.content.WickerBasketBlockEntity;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** Integration coverage for new plants, inventory persistence, and material drops. */
public final class WetlandContentGameTests implements FabricGameTest {
    private static final BlockPos POS = new BlockPos(3, 2, 3);

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void immersedRushBreakPreservesWaterAndOnePlant(TestContext context) {
        BlockPos pos = plant(context, WetlandContent.RUSHES, true);
        context.assertTrue(
                context.getWorld().getBlockState(pos).canPlaceAt(context.getWorld(), pos),
                "Rushes need valid shallow habitat");
        context.getWorld().breakBlock(pos, true);
        context.runAtTick(2, () -> {
            context.assertTrue(
                    context.getWorld().getFluidState(pos).isIn(FluidTags.WATER),
                    "Contained water must survive plant harvest");
            assertDrops(context, pos, WetlandContent.RUSHES.asItem(), 1);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void irisBucketDrainDoesNotRecreateWater(TestContext context) {
        BlockPos pos = plant(context, WetlandContent.MARSH_IRIS, true);
        var world = context.getWorld();
        ItemStack bucket = WetlandContent.MARSH_IRIS.tryDrainFluid(null, world, pos, world.getBlockState(pos));
        context.assertTrue(bucket.isOf(Items.WATER_BUCKET), "A waterlogged iris supplies exactly its contained source");
        context.runAtTick(2, () -> {
            context.assertTrue(world.getFluidState(pos).isEmpty(), "Drained plant must not regenerate water");
            context.assertFalse(
                    world.getBlockState(pos).isOf(WetlandContent.MARSH_IRIS), "Unsupported drained iris must wither");
            assertDrops(context, pos, WetlandContent.MARSH_IRIS.asItem(), 1);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void moistBankSupportsPropagationThenWithersWhenDry(TestContext context) {
        var world = context.getWorld();
        BlockPos absolute = context.getAbsolutePos(POS);
        BlockPos bankWater = absolute.down().east();
        world.setBlockState(bankWater, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
        BlockPos pos = plant(context, WetlandContent.MARSH_IRIS, false);
        var state = world.getBlockState(pos);
        context.assertTrue(state.canPlaceAt(world, pos), "Adjacent bank water must support iris");
        WetlandContent.MARSH_IRIS.grow(world, world.random, pos, state);
        context.assertTrue(
                world.getBlockState(pos).isOf(WetlandContent.MARSH_IRIS),
                "Bonemeal propagation preserves the parent plant");
        world.setBlockState(bankWater, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
        context.forceRandomTick(POS);
        context.runAtTick(2, () -> {
            context.assertFalse(
                    world.getBlockState(pos).isOf(WetlandContent.MARSH_IRIS),
                    "Dry bank must lose its unsupported iris");
            assertDrops(context, pos, WetlandContent.MARSH_IRIS.asItem(), 2);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void wickerBasketSavesAllNineSlotsAndDropsContentsOnce(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(POS);
        world.setBlockState(pos, WetlandContent.WICKER_BASKET.getDefaultState(), Block.NOTIFY_ALL);
        WickerBasketBlockEntity basket = (WickerBasketBlockEntity) world.getBlockEntity(pos);
        context.assertTrue(basket != null, "Basket must have its own registered block entity");
        basket.setStack(0, new ItemStack(Items.SALMON, 5));
        basket.setStack(8, new ItemStack(Items.COD, 7));
        var nbt = basket.createNbt(world.getRegistryManager());
        WickerBasketBlockEntity restored =
                new WickerBasketBlockEntity(pos, WetlandContent.WICKER_BASKET.getDefaultState());
        restored.read(nbt, world.getRegistryManager());
        context.assertTrue(
                restored.size() == 9
                        && restored.getStack(0).isOf(Items.SALMON)
                        && restored.getStack(0).getCount() == 5
                        && restored.getStack(8).isOf(Items.COD)
                        && restored.getStack(8).getCount() == 7,
                "First and last slots must survive NBT serialization");
        world.breakBlock(pos, true);
        context.runAtTick(2, () -> {
            assertDrops(context, pos, Items.SALMON, 5);
            assertDrops(context, pos, Items.COD, 7);
            assertDrops(context, pos, WetlandContent.WICKER_BASKET.asItem(), 1);
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 30)
    public void doubleThatchSlabReturnsBothMaterials(TestContext context) {
        BlockPos pos = context.getAbsolutePos(POS);
        context.getWorld()
                .setBlockState(
                        pos,
                        WetlandContent.THATCH_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.DOUBLE),
                        Block.NOTIFY_ALL);
        context.getWorld().breakBlock(pos, true);
        context.runAtTick(2, () -> {
            assertDrops(context, pos, WetlandContent.THATCH_SLAB.asItem(), 2);
            context.complete();
        });
    }

    private static BlockPos plant(TestContext context, WetlandPlantBlock plant, boolean waterlogged) {
        BlockPos pos = context.getAbsolutePos(POS);
        context.getWorld().setBlockState(pos.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
        context.getWorld().setBlockState(pos.up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        context.getWorld()
                .setBlockState(
                        pos,
                        plant.getDefaultState().with(WetlandPlantBlock.WATERLOGGED, waterlogged),
                        Block.NOTIFY_ALL);
        return pos;
    }

    private static void assertDrops(TestContext context, BlockPos pos, Item item, int expected) {
        int count = context
                .getWorld()
                .getEntitiesByClass(ItemEntity.class, new Box(pos).expand(2), entity -> entity.getStack()
                        .isOf(item))
                .stream()
                .mapToInt(entity -> entity.getStack().getCount())
                .sum();
        context.assertTrue(count == expected, "Expected " + expected + " item drops, found " + count);
    }
}
