package dev.riversandroots.fishery;

import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.ai.pathing.PathNode;
import net.minecraft.entity.passive.FishEntity;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Actual surveyed water and existing vanilla fish; no mocked movement flags. */
public final class FisheryFishingPatchesGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static List<BlockPos> river(TestContext test) {
        var world = test.getWorld();
        var surface = new ArrayList<BlockPos>();
        for (int x = 3; x <= 45; x++)
            for (int z = 16; z <= 30; z++) {
                for (int y = 1; y <= 5; y++)
                    world.setBlockState(
                            test.getAbsolutePos(new BlockPos(x, y, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 6; y <= 10; y++)
                    world.setBlockState(
                            test.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
        for (int x = 5; x <= 43; x++)
            for (int z = 18; z <= 28; z++) {
                BlockPos top = test.getAbsolutePos(new BlockPos(x, 5, z));
                int depth = z == 18 || z == 28 ? 1 : Math.abs(x - 15) <= 4 || Math.abs(x - 35) <= 4 ? 3 : 2;
                world.setBlockState(top.down(depth), Blocks.GRAVEL.getDefaultState(), FLAGS);
                for (int y = 0; y < depth; y++) world.setBlockState(top.down(y), Blocks.WATER.getDefaultState(), FLAGS);
                if (depth == 3 && z % 3 == 0)
                    world.setBlockState(top.down(2), Blocks.SEAGRASS.getDefaultState(), FLAGS);
                surface.add(top);
            }
        for (int x = 7; x <= 41; x += 3)
            for (int z : new int[] {17, 29}) {
                BlockPos bank = test.getAbsolutePos(new BlockPos(x, 6, z));
                world.setBlockState(bank, Blocks.SUGAR_CANE.getDefaultState(), FLAGS);
                world.setBlockState(bank.add(0, 0, z == 17 ? -1 : 1), Blocks.OAK_LOG.getDefaultState(), FLAGS);
                world.setBlockState(
                        bank.up(2), Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true), FLAGS);
            }
        return List.copyOf(surface);
    }

    private static long column(BlockPos p) {
        return ((long) p.getX() << 32) ^ (p.getZ() & 0xffffffffL);
    }

    private static List<FisheryFishingPatches.Patch> twoPatches(TestContext test) {
        return List.of(
                new FisheryFishingPatches.Patch(test.getAbsolutePos(new BlockPos(13, 5, 23)), 80, 3, 1400),
                new FisheryFishingPatches.Patch(test.getAbsolutePos(new BlockPos(35, 5, 23)), 80, 3, 1400));
    }

    private static FishEntity fish(TestContext test, boolean salmon, float x, float z) {
        FishEntity fish =
                salmon ? test.spawnEntity(EntityType.SALMON, x, 4.1F, z) : test.spawnEntity(EntityType.COD, x, 4.1F, z);
        fish.setPersistent();
        return fish;
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_scanner_habitat", tickLimit = 80)
    public void actualDepthPlantsAndBanksProduceSeveralReachableFishingPatchesWithoutFish(TestContext test) {
        List<BlockPos> connected = river(test);
        BlockPos launch = test.getAbsolutePos(new BlockPos(5, 5, 23));
        var scanner = ConnectedRiverScanner.fromExactSurface(test.getWorld(), launch, 50);
        for (int n = 0; n < 300 && !scanner.isDone(); n++) scanner.step(256);
        test.assertTrue(scanner.isDone(), "The connected physical river finishes its ordinary bounded survey");
        Map<Long, RiverSection.WaterCell> water = new HashMap<>();
        scanner.result().water().forEach(c -> water.put(column(c.pos()), c));
        var patches = FisheryFishingPatches.find(water, connected, launch);
        test.assertTrue(
                patches.size() >= 3 && patches.size() <= 6,
                "A planted thirty-eight-block river provides several distinct places to fish; got " + patches.size());
        for (int i = 0; i < patches.size(); i++) {
            var patch = patches.get(i);
            test.assertTrue(
                    connected.contains(patch.pos()) && FisheryManager.navigableSurface(test.getWorld(), patch.pos()),
                    "Each modeled patch is a real navigable connected water position");
            test.assertTrue(
                    patch.multiplierPermille() >= 1250 && patch.multiplierPermille() <= 1500,
                    "Modeled habitat grants a modest bounded catch bonus");
            for (int j = i + 1; j < patches.size(); j++)
                test.assertTrue(
                        patch.pos().getSquaredDistance(patches.get(j).pos()) >= 64,
                        "The scanner must not concentrate all boats into overlapping patch centres");
        }
        test.assertTrue(
                test.getWorld()
                        .getEntitiesByClass(FishEntity.class, new Box(launch).expand(45), e -> true)
                        .isEmpty(),
                "Abundance is a habitat model and requires no real fish population");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_scanner_swimming", tickLimit = 80)
    public void existingCodAndSalmonReceiveSeveralShortWaterPathsWithoutTeleportOrRepeatedNudges(TestContext test) {
        var water = river(test);
        var patches = twoPatches(test);
        var fish = List.of(
                fish(test, false, 6.5F, 22.5F),
                fish(test, true, 6.5F, 24.5F),
                fish(test, true, 42.5F, 22.5F),
                fish(test, false, 42.5F, 24.5F));
        test.runAtTick(5, () -> {
            List<Vec3d> before = fish.stream().map(FishEntity::getPos).toList();
            for (var f : fish) {
                test.assertTrue(f.isTouchingWater(), "Fish settle in real water before the scanner acts");
                f.getNavigation().stop();
            }
            int count = FisheryFishingPatches.attract(test.getWorld(), patches, water, 71);
            test.assertTrue(
                    count == 4, "Two existing fish near each separated patch get ordinary swim paths; got " + count);
            for (int i = 0; i < fish.size(); i++) {
                var f = fish.get(i);
                Path path = f.getNavigation().getCurrentPath();
                test.assertTrue(
                        f.getPos().equals(before.get(i)), "A scanner never teleports fish to its habitat patches");
                test.assertTrue(
                        path != null && path.getLength() >= 2 && path.getLength() <= 5,
                        "Each nudge is at most four physical swim steps");
                for (int n = 0; n < path.getLength(); n++) {
                    BlockPos node = path.getNodePos(n);
                    test.assertTrue(
                            test.getWorld().getChunkManager().getWorldChunk(node.getX() >> 4, node.getZ() >> 4) != null
                                    && test.getWorld().getFluidState(node).isIn(FluidTags.WATER),
                            "Every route node is already-loaded real water");
                    test.assertTrue(
                            water.stream().anyMatch(p -> p.getX() == node.getX() && p.getZ() == node.getZ()),
                            "The nudge stays in the known connected river graph");
                    if (n > 0)
                        test.assertTrue(
                                path.getNodePos(n - 1).getManhattanDistance(node) == 1,
                                "Fish never jump a bank or missing water node");
                }
                BlockPos patch = patches.get(i < 2 ? 0 : 1).pos();
                test.assertTrue(
                        horizontalSquared(path.getNodePos(path.getLength() - 1), patch)
                                < horizontalSquared(f.getBlockPos(), patch),
                        "Both local groups are nudged toward their own habitat, not one shared point");
                f.getNavigation().stop();
            }
            test.assertTrue(
                    FisheryFishingPatches.attract(test.getWorld(), patches, water, 993) == 0,
                    "Even a different station cannot re-nudge these fish inside the global one-hundred-tick cooldown");
            test.assertTrue(
                    fish.stream().allMatch(FishEntity::isAlive), "Visual attraction neither catches nor spawns fish");
            test.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_scanner_protection", tickLimit = 80)
    public void busyHurtAndAnglerAttendedFishKeepTheirOwnBehaviour(TestContext test) {
        var water = river(test);
        var patches = twoPatches(test);
        FishEntity busy = fish(test, false, 6.5F, 21.5F),
                hurt = fish(test, true, 6.5F, 25.5F),
                attended = fish(test, false, 42.5F, 23.5F);
        test.runAtTick(5, () -> {
            for (var f : List.of(busy, hurt, attended)) {
                test.assertTrue(f.isTouchingWater(), "Protection is evaluated on actual swimming fish");
                f.getNavigation().stop();
            }
            BlockPos start = busy.getBlockPos(), end = start.east();
            Path prior = new Path(
                    List.of(
                            new PathNode(start.getX(), start.getY(), start.getZ()),
                            new PathNode(end.getX(), end.getY(), end.getZ())),
                    end,
                    true);
            test.assertTrue(
                    busy.getNavigation().startMovingAlong(prior, .5),
                    "A busy fish already has its own normal swim path");
            test.assertTrue(
                    hurt.damage(test.getWorld().getDamageSources().generic(), .5F),
                    "Real damage activates the fish's escape response");
            var bobber = new FishingBobberEntity(EntityType.FISHING_BOBBER, test.getWorld());
            bobber.refreshPositionAndAngles(attended.getX(), attended.getY(), attended.getZ() + 1, 0, 0);
            test.getWorld().spawnEntity(bobber);
            test.assertTrue(
                    FisheryFishingPatches.attract(test.getWorld(), patches, water, 131) == 0,
                    "Scanner nudges yield to existing movement, recent damage and nearby fishing lines");
            test.assertTrue(
                    busy.getNavigation().getCurrentPath() == prior
                            && hurt.getNavigation().isIdle()
                            && attended.getNavigation().isIdle(),
                    "The scanner has not replaced or forced a protected fish's navigation");
            bobber.discard();
            test.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_scanner_crowding", tickLimit = 80)
    public void aPatchWithFourResidentFishDoesNotPullAnotherFishIntoTheCrowd(TestContext test) {
        var water = river(test);
        var patch = twoPatches(test).getFirst();
        for (int n = 0; n < 4; n++) fish(test, n % 2 == 0, 12.5F + n % 2, 22.5F + n / 2);
        FishEntity visitor = fish(test, false, 6.5F, 23.5F);
        test.runAtTick(5, () -> {
            test.assertTrue(
                    visitor.isTouchingWater(), "The visitor is physically swimming in the same connected river");
            visitor.getNavigation().stop();
            test.assertTrue(
                    FisheryFishingPatches.attract(test.getWorld(), List.of(patch), water, 411) == 0,
                    "Four resident fish fill a patch and prevent further attraction");
            test.assertTrue(
                    visitor.getNavigation().isIdle(),
                    "An existing fish keeps its normal choice of habitat when a patch is crowded");
            test.complete();
        });
    }

    private static double horizontalSquared(BlockPos a, BlockPos b) {
        double x = (double) a.getX() - b.getX(), z = (double) a.getZ() - b.getZ();
        return x * x + z * z;
    }
}
