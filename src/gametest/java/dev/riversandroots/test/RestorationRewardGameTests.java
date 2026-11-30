package dev.riversandroots.test;

import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.content.WetlandContent;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Real item uses, consumption, protection callbacks and native equipped abilities. */
public final class RestorationRewardGameTests implements FabricGameTest {
    private static final BlockPos CENTER = new BlockPos(3, 2, 3);

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "restoration_tools")
    public void retiredPlantersExchangeOnceAndCannotPlacePlants(TestContext context) {
        pool(context, 1);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(RestorationContent.REED_PLANTER));
            player.setStackInHand(Hand.OFF_HAND, new ItemStack(WetlandContent.RUSHES, 10));
            context.assertFalse(
                    use(context, player, CENTER).isAccepted(),
                    "Retired planting tools must have no placement behavior");
            context.assertTrue(
                    count(context, WetlandContent.RUSHES) == 0
                            && player.getOffHandStack().getCount() == 10,
                    "Retirement preserves terrain and owned supplies");
            player.getInventory().insertStack(new ItemStack(RestorationContent.WATERSHED_STAFF));
            dev.riversandroots.restoration.RiverkeeperRewardService.exchangeLegacy(player);
            context.assertTrue(
                    dev.riversandroots.restoration.RestorationManager.marks(player) == 60,
                    "Both older planting tools become their promised Marks");
            context.assertTrue(
                    player.getInventory().count(RestorationContent.REED_PLANTER) == 0
                            && player.getInventory().count(RestorationContent.WATERSHED_STAFF) == 0,
                    "Exchanged copies must be consumed");
            dev.riversandroots.restoration.RiverkeeperRewardService.exchangeLegacy(player);
            context.assertTrue(
                    dev.riversandroots.restoration.RestorationManager.marks(player) == 60,
                    "Reopening a table cannot repeat migration credit");
            context.complete();
        } finally {
            player.networkHandler.disconnect(net.minecraft.text.Text.literal("Legacy item fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "restoration_equipment")
    public void hoodExtendsRealUnderwaterAirAndUnequipsCleanly(TestContext context) {
        pool(context, 3);
        PlayerEntity player = submergedWorker(context);
        player.equipStack(EquipmentSlot.HEAD, new ItemStack(RestorationContent.HOOD));
        player.tick();
        context.assertTrue(
                player.getAttributeValue(EntityAttributes.GENERIC_OXYGEN_BONUS) >= 1.99,
                "The worn hood must install the native oxygen attribute");
        player.getRandom().setSeed(17);
        player.setAir(300);
        Vec3d site = player.getPos();
        for (int i = 0; i < 90; i++) {
            player.setPosition(site);
            player.setVelocity(Vec3d.ZERO);
            player.tick();
        }
        context.assertTrue(
                player.getAir() > 245,
                "The hood must reduce actual air consumption during underwater work; air=" + player.getAir());
        player.equipStack(EquipmentSlot.HEAD, ItemStack.EMPTY);
        player.tick();
        context.assertTrue(
                player.getAttributeValue(EntityAttributes.GENERIC_OXYGEN_BONUS) == 0,
                "The oxygen bonus must leave with the hood");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "restoration_equipment")
    public void trousersProtectReedContactAndFullSetAllowsQuietApproach(TestContext context) {
        pool(context, 1);
        PlayerEntity player = context.createMockPlayer(GameMode.SURVIVAL);
        BlockPos pos = context.getAbsolutePos(CENTER);
        var state = dev.riversandroots.block.ModBlocks.REED_BED.getDefaultState();
        state.onEntityCollision(context.getWorld(), pos, player);
        context.assertTrue(
                player.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.SLOWNESS),
                "Ordinary reed contact should still slow a visitor");
        player.removeStatusEffect(net.minecraft.entity.effect.StatusEffects.SLOWNESS);
        player.equipStack(EquipmentSlot.LEGS, new ItemStack(RestorationContent.TROUSERS));
        state.onEntityCollision(context.getWorld(), pos, player);
        context.assertFalse(
                player.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.SLOWNESS),
                "Riverkeeper trousers must prevent the reed debuff at its source");
        player.equipStack(EquipmentSlot.HEAD, new ItemStack(RestorationContent.HOOD));
        player.equipStack(EquipmentSlot.CHEST, new ItemStack(RestorationContent.COAT));
        player.equipStack(EquipmentSlot.FEET, RestorationContent.rewardStack(2, context.getWorld()));
        player.setSneaking(true);
        context.assertTrue(
                dev.riversandroots.content.RiverkeeperEquipment.quietApproach(player),
                "The four worn pieces and crouching activate Quiet Approach");
        player.setSneaking(false);
        context.assertFalse(
                dev.riversandroots.content.RiverkeeperEquipment.quietApproach(player),
                "Running around wildlife must not receive the crouched set benefit");
        player.setSneaking(true);
        player.equipStack(EquipmentSlot.FEET, ItemStack.EMPTY);
        context.assertFalse(
                dev.riversandroots.content.RiverkeeperEquipment.quietApproach(player),
                "An incomplete set must not activate the wildlife bonus");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "restoration_equipment")
    public void coatBracesActualWaterCurrentOnlyWhileCrouching(TestContext context) {
        pool(context, 3);
        for (int y = 2; y <= 4; y++) {
            context.setBlockState(
                    3, y, 3, Blocks.WATER.getDefaultState().with(net.minecraft.block.FluidBlock.LEVEL, 1));
            context.setBlockState(
                    4, y, 3, Blocks.WATER.getDefaultState().with(net.minecraft.block.FluidBlock.LEVEL, 5));
        }
        PlayerEntity player = submergedWorker(context);
        player.setVelocity(Vec3d.ZERO);
        player.updateMovementInFluid(net.minecraft.registry.tag.FluidTags.WATER, .014);
        double ordinary = player.getVelocity().horizontalLength();
        context.assertTrue(ordinary > .0001, "The fixture must contain a real water current");
        player.equipStack(EquipmentSlot.CHEST, new ItemStack(RestorationContent.COAT));
        player.setSneaking(true);
        player.setVelocity(Vec3d.ZERO);
        player.updateMovementInFluid(net.minecraft.registry.tag.FluidTags.WATER, .014);
        context.assertTrue(
                player.getVelocity().horizontalLength() < ordinary * .05,
                "Crouched coat must brace against the actual fluid impulse");
        player.setSneaking(false);
        player.setVelocity(Vec3d.ZERO);
        player.updateMovementInFluid(net.minecraft.registry.tag.FluidTags.WATER, .014);
        context.assertTrue(
                player.getVelocity().horizontalLength() > ordinary * .9,
                "Standing up must restore ordinary current movement");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "restoration_tools")
    public void equipmentShopDebitsMarksAndRejectsRemoteOrUnaffordableClaims(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1));
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (dev.riversandroots.restoration.RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            var notes = dev.riversandroots.journal.RiverJournal.state(world).notes(player.getUuid());
            notes.restorationMarks = 10;
            player.refreshPositionAndAngles(pos.getX() + 40, pos.getY(), pos.getZ(), 0, 0);
            context.assertFalse(
                    dev.riversandroots.restoration.RestorationManager.redeemReward(player, table, "hood"),
                    "Remote redemption must be rejected");
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
            context.assertFalse(
                    dev.riversandroots.restoration.RestorationManager.redeemReward(player, table, "coat"),
                    "Insufficient Marks cannot buy an expensive item");
            context.assertFalse(
                    dev.riversandroots.restoration.RestorationManager.redeemReward(player, table, "invented"),
                    "Unknown offer ids cannot create items");
            context.assertTrue(
                    dev.riversandroots.restoration.RestorationManager.redeemReward(player, table, "hood"),
                    "The affordable valid offer must succeed");
            context.assertTrue(
                    notes.restorationMarks == 0 && player.getInventory().count(RestorationContent.HOOD) == 1,
                    "Exactly one item must arrive with the cost deducted");
            context.assertFalse(
                    dev.riversandroots.restoration.RestorationManager.redeemReward(player, table, "hood"),
                    "A repeated request with no remaining funds must fail");
            context.complete();
        } finally {
            player.networkHandler.disconnect(net.minecraft.text.Text.literal("Shop fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "restoration_equipment")
    public void riverbedSpadeImprovesRealUnderwaterMiningOnlyInMainHand(TestContext context) {
        pool(context, 3);
        PlayerEntity player = submergedWorker(context);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.DIAMOND_SHOVEL));
        player.tick();
        player.setOnGround(true);
        context.assertTrue(player.isSubmergedInWater(), "Mining comparison must occur with submerged eyes");
        float ordinary = player.getBlockBreakingSpeed(Blocks.GRAVEL.getDefaultState());
        player.setStackInHand(Hand.MAIN_HAND, RestorationContent.rewardStack(1, context.getWorld()));
        player.tick();
        player.setOnGround(true);
        float restored = player.getBlockBreakingSpeed(Blocks.GRAVEL.getDefaultState());
        context.assertTrue(
                restored >= ordinary * 4.9 && restored > ordinary,
                "Held spade must increase actual underwater breaking speed, not just a tooltip; ordinary=" + ordinary
                        + ", spade=" + restored);
        player.setStackInHand(Hand.OFF_HAND, player.getMainHandStack());
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.DIAMOND_SHOVEL));
        player.tick();
        player.setOnGround(true);
        context.assertTrue(
                Math.abs(player.getAttributeValue(EntityAttributes.PLAYER_SUBMERGED_MINING_SPEED) - .2) < .0001
                        && Math.abs(player.getBlockBreakingSpeed(Blocks.GRAVEL.getDefaultState()) - ordinary) < .001,
                "Moving the spade to the off hand must remove its mining bonus");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "restoration_equipment")
    public void rewardedWadersIncreaseActualWaterTravelAndUnequipCleanly(TestContext context) {
        pool(context, 3);
        PlayerEntity player = submergedWorker(context);
        Vec3d start = player.getPos();
        double ordinary = travelStep(player);
        player.setPosition(start);
        player.equipStack(EquipmentSlot.FEET, RestorationContent.rewardStack(2, context.getWorld()));
        player.tick();
        context.assertTrue(
                player.getAttributeValue(EntityAttributes.GENERIC_WATER_MOVEMENT_EFFICIENCY) > .99,
                "The awarded native Depth Strider III enchantment must be active on worn boots");
        double improved = travelStep(player);
        context.assertTrue(
                improved > ordinary * 4,
                "Waders must produce faster actual water movement; ordinary=" + ordinary + ", waders=" + improved);
        player.equipStack(EquipmentSlot.FEET, ItemStack.EMPTY);
        player.tick();
        context.assertTrue(
                player.getAttributeValue(EntityAttributes.GENERIC_WATER_MOVEMENT_EFFICIENCY) < .0001,
                "Removing the waders must remove their water-travel effect");
        context.complete();
    }

    private static void pool(TestContext context, int depth) {
        for (int x = 1; x <= 5; x++)
            for (int z = 1; z <= 5; z++) {
                context.setBlockState(x, 0, z, Blocks.STONE);
                context.setBlockState(x, 1, z, Blocks.GRASS_BLOCK);
                for (int y = 2; y <= 5; y++) context.setBlockState(x, y, z, y < 2 + depth ? Blocks.WATER : Blocks.AIR);
            }
    }

    private static PlayerEntity worker(TestContext context, Item tool, ItemStack supplies) {
        PlayerEntity player = context.createMockPlayer(GameMode.SURVIVAL);
        Vec3d pos = context.getAbsolute(new Vec3d(3.5, 3.25, 3.5));
        player.refreshPositionAndAngles(pos.x, pos.y, pos.z, 0, 80);
        player.getAbilities().allowModifyWorld = true;
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(tool));
        player.setStackInHand(Hand.OFF_HAND, supplies);
        return player;
    }

    private static PlayerEntity submergedWorker(TestContext context) {
        PlayerEntity player = context.createMockPlayer(GameMode.SURVIVAL);
        Vec3d pos = context.getAbsolute(new Vec3d(3.5, 2, 3.5));
        player.refreshPositionAndAngles(pos.x, pos.y, pos.z, 0, 0);
        player.tick();
        player.setOnGround(true);
        context.assertTrue(player.isTouchingWater(), "Traversal comparison must occur in actual water");
        return player;
    }

    private static double travelStep(PlayerEntity player) {
        player.setOnGround(true);
        player.setVelocity(Vec3d.ZERO);
        Vec3d before = player.getPos();
        player.travel(new Vec3d(0, 0, 1));
        return player.getPos().subtract(before).horizontalLength();
    }

    private static ActionResult use(TestContext context, PlayerEntity player, BlockPos relative) {
        BlockPos pos = context.getAbsolutePos(relative);
        var hit = new BlockHitResult(Vec3d.ofCenter(pos).add(0, .5, 0), Direction.UP, pos, false);
        return player.getMainHandStack().useOnBlock(new ItemUsageContext(player, Hand.MAIN_HAND, hit));
    }

    private static int count(TestContext context, Block block) {
        int count = 0;
        for (int x = 1; x <= 5; x++)
            for (int z = 1; z <= 5; z++)
                if (context.getWorld()
                        .getBlockState(context.getAbsolutePos(new BlockPos(x, 2, z)))
                        .isOf(block)) count++;
        return count;
    }
}
