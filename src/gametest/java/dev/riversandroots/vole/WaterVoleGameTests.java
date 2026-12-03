package dev.riversandroots.vole;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorkBudget;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.test.GameTest;
import net.minecraft.test.GameTestException;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/** Production habitat, item ownership, shelter geometry and continuously running amphibious AI. */
public final class WaterVoleGameTests implements FabricGameTest {
    private static void bank(TestContext c) {
        c.setTime(6000);
        c.getWorld().resetWeather();
        for (int x = 10; x <= 28; x++)
            for (int z = 10; z <= 26; z++) {
                c.setBlockState(x, 0, z, Blocks.STONE);
                c.setBlockState(x, 1, z, Blocks.DIRT);
                c.setBlockState(x, 2, z, Blocks.GRASS_BLOCK);
                for (int y = 3; y <= 7; y++) c.setBlockState(x, y, z, Blocks.AIR);
            }
        for (int x = 10; x <= 28; x++) for (int z = 18; z <= 20; z++) c.setBlockState(x, 2, z, Blocks.WATER);
        for (int x = 12; x <= 25; x++) {
            c.setBlockState(x, 3, 16, Blocks.SHORT_GRASS);
            c.setBlockState(x, 3, 22, Blocks.SHORT_GRASS);
        }
    }

    private static WaterVoleEntity animal(TestContext c, float x, float y, float z) {
        WaterVoleEntity vole = c.spawnEntity(WaterVoleContent.WATER_VOLE, x, y, z);
        vole.setPersistent();
        return vole;
    }

    private static NbtCompound save(WaterVoleEntity vole) {
        var nbt = new NbtCompound();
        vole.writeCustomDataToNbt(nbt);
        return nbt;
    }

    private static void feed(TestContext c, WaterVoleEntity vole, ItemStack stack) {
        var player = c.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, stack);
        vole.interactMob(player, Hand.MAIN_HAND);
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "vole_habitat", skyAccess = true, tickLimit = 10)
    public void connectedRestoredCoverIsPhysicalAndUpdatesImmediately(TestContext c) {
        bank(c);
        BlockPos p = c.getAbsolutePos(new BlockPos(18, 3, 17));
        c.assertTrue(
                WaterVoleHabitat.connectedCover(c.getWorld(), p, 4) == 4,
                "A contiguous planted riverbank supports four connected refuge cells");
        for (int x = 10; x <= 28; x++) c.setBlockState(x, 3, 16, Blocks.AIR);
        c.assertTrue(
                WaterVoleHabitat.connectedCover(c.getWorld(), p, 16) == 0,
                "Removing actual cover invalidates habitat immediately, without a retained cache");
        c.setBlockState(18, 3, 16, Blocks.SHORT_GRASS);
        c.assertTrue(
                WaterVoleHabitat.connectedCover(c.getWorld(), p, 4) < 4,
                "An isolated tuft is not a connected covered bank");
        c.assertFalse(
                WaterVoleHabitat.isCoveredBank(c.getWorld(), c.getAbsolutePos(new BlockPos(18, 3, 11))),
                "Dry ornamental planting far from water is not vole habitat");
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_population",
            skyAccess = true,
            tickLimit = 10)
    public void NaturalSpawnsRequireCoverAndRespectLocalCap(TestContext c) {
        bank(c);
        var world = c.getWorld();
        BlockPos p = c.getAbsolutePos(new BlockPos(18, 3, 17));
        int oldCap = RiversAndRoots.CONFIG.waterVoleLocalPopulationCap;
        boolean enabled = RiversAndRoots.CONFIG.waterVolesEnabled;
        try {
            RiversAndRoots.CONFIG.waterVolesEnabled = true;
            RiversAndRoots.CONFIG.waterVoleLocalPopulationCap = 2;
            c.assertTrue(
                    WaterVoleHabitat.canSupportPopulation(world, p),
                    "An empty connected covered reach can support voles");
            var a = animal(c, 17.5F, 3, 17.5F);
            a.setAiDisabled(true);
            var b = animal(c, 19.5F, 3, 17.5F);
            b.setAiDisabled(true);
            c.assertFalse(
                    WaterVoleHabitat.canSupportPopulation(world, p),
                    "The configured local cap prevents further arrivals");
            c.assertFalse(WaterVoleContent.replenish(world, p), "The restored-reach pulse cannot bypass the same cap");
            RiversAndRoots.CONFIG.waterVolesEnabled = false;
            c.assertFalse(
                    WaterVoleContent.canSpawn(WaterVoleContent.WATER_VOLE, world, SpawnReason.NATURAL, p, world.random),
                    "Disabling natural voles stops biome spawns");
            c.assertTrue(
                    WaterVoleContent.canSpawn(
                            WaterVoleContent.WATER_VOLE, world, SpawnReason.SPAWN_EGG, p, world.random),
                    "An intentional creative spawn egg remains available");
        } finally {
            RiversAndRoots.CONFIG.waterVoleLocalPopulationCap = oldCap;
            RiversAndRoots.CONFIG.waterVolesEnabled = enabled;
        }
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_live_food",
            skyAccess = true,
            tickLimit = 320)
    public void DroppedFoodMovesOneItemIntoPawsThenIsConsumed(TestContext c) {
        bank(c);
        var vole = animal(c, 18.5F, 3, 17.5F);
        var nbt = save(vole);
        nbt.putInt("VoleFoodCooldown", 0);
        vole.readCustomDataFromNbt(nbt);
        BlockPos p = c.getAbsolutePos(new BlockPos(18, 3, 17));
        var food = new ItemEntity(
                c.getWorld(), p.getX() + .5, p.getY() + .1, p.getZ() + .5, new ItemStack(Items.WHEAT, 3));
        // A feeding test needs a settled stack. Vanilla's random throw can send it into
        // the adjacent river and turn this into a second, randomly timed swimming test.
        food.setVelocity(Vec3d.ZERO);
        food.setPickupDelay(0);
        c.getWorld().spawnEntity(food);
        boolean[] seatedMeal = {false};
        for (int t = 1; t <= 260; t++) {
            final int tick = t;
            c.runAtTick(t, () -> {
                if (seatedMeal[0]
                        || vole.activity() != WaterVoleEntity.NIBBLING
                        || !vole.isOnGround()
                        || vole.isTouchingWater()) return;
                seatedMeal[0] = true;
                c.assertTrue(
                        vole.carriedFood().isOf(Items.WHEAT)
                                && vole.carriedFood().getCount() == 1,
                        "The seated meal uses the actual picked-up mouthful: " + mealState(vole, food));
                int duration = vole.remainingActionTicks();
                c.assertTrue(
                        duration > 0 && duration <= 120,
                        "A newly observed meal has a finite chewing countdown: " + mealState(vole, food));
                int afterMeal = tick + duration + 2;
                c.runAtTick(afterMeal, () -> {
                    c.assertTrue(
                            vole.carriedFood().isEmpty(),
                            "The observed seated meal consumes its mouthful after its chewing countdown: "
                                    + mealState(vole, food));
                    c.assertTrue(
                            food.isAlive() && food.getStack().getCount() == 2,
                            "Eating preserves the two uncollected items: " + mealState(vole, food));
                    int looseWheat = c
                            .getWorld()
                            .getEntitiesByClass(
                                    ItemEntity.class,
                                    new Box(p).expand(8),
                                    item -> item.isAlive() && item.getStack().isOf(Items.WHEAT))
                            .stream()
                            .mapToInt(item -> item.getStack().getCount())
                            .sum();
                    c.assertTrue(
                            looseWheat == 2,
                            "The mouthful was consumed, not released as a second dropped stack: "
                                    + mealState(vole, food) + ", loose wheat=" + looseWheat);
                    c.runAtTick(afterMeal + 40, () -> {
                        c.assertTrue(
                                vole.carriedFood().isEmpty()
                                        && food.isAlive()
                                        && food.getStack().getCount() == 2,
                                "The meal cooldown preserves the remaining food through another decision window: "
                                        + mealState(vole, food));
                        c.complete();
                    });
                });
            });
        }
        c.runAtTick(65, () -> {
            c.assertTrue(
                    vole.carriedFood().isOf(Items.WHEAT) && vole.carriedFood().getCount() == 1,
                    "The physically reached stack transfers one actual item to the vole: " + mealState(vole, food));
            c.assertTrue(
                    food.isAlive() && food.getStack().getCount() == 2,
                    "The remaining dropped stack retains its other two items: " + mealState(vole, food));
            c.assertTrue(
                    vole.activity() == WaterVoleEntity.NIBBLING || vole.activity() == WaterVoleEntity.CARRYING,
                    "The held food drives the carrying or seated nibble pose: " + mealState(vole, food));
        });
        c.runAtTick(260, () -> {
            c.assertTrue(
                    seatedMeal[0],
                    "A physically picked-up mouthful reaches a real seated meal: " + mealState(vole, food));
            c.assertTrue(
                    vole.carriedFood().isEmpty(),
                    "The finite meal finishes within the existing fixture window: " + mealState(vole, food));
        });
    }

    private static String mealState(WaterVoleEntity vole, ItemEntity food) {
        return movement(vole) + ", held=" + vole.carriedFood() + ", action ticks=" + vole.remainingActionTicks()
                + ", water=" + vole.isTouchingWater() + ", frightened=" + vole.frightenedTicks() + ", dropped="
                + food.getStack() + ", drop pos=" + food.getPos();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_food_save",
            skyAccess = true,
            tickLimit = 10)
    public void FoodComponentsAndCoatPersistAndDeathReturnsFoodOnce(TestContext c) {
        bank(c);
        var vole = animal(c, 18.5F, 3, 17.5F);
        ItemStack offered = new ItemStack(Items.WHEAT, 2);
        offered.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Riverbank supper"));
        feed(c, vole, offered);
        c.assertTrue(offered.getCount() == 1, "A survival player's hand gives up exactly one item");
        var nbt = save(vole);
        nbt.putBoolean("VoleCoatChosen", true);
        nbt.putInt("VoleCoat", 2);
        var restored = WaterVoleContent.WATER_VOLE.create(c.getWorld());
        restored.readCustomDataFromNbt(nbt);
        c.assertTrue(
                restored.coatVariant() == 2 && ItemStack.areEqual(restored.carriedFood(), vole.carriedFood()),
                "Reload retains the distinct coat and complete food components");
        vole.onDeath(c.getWorld().getDamageSources().generic());
        vole.onDeath(c.getWorld().getDamageSources().generic());
        var drops = c.getWorld()
                .getEntitiesByClass(ItemEntity.class, vole.getBoundingBox().expand(2), e -> e.getStack()
                        .isOf(Items.WHEAT));
        c.assertTrue(
                drops.stream().mapToInt(e -> e.getStack().getCount()).sum() == 1,
                "Death releases the carried item exactly once even if cleanup is repeated");
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_mobgriefing",
            skyAccess = true,
            tickLimit = 100)
    public void DisabledMobGriefingPreservesDroppedAndPlantedFood(TestContext c) {
        bank(c);
        var world = c.getWorld();
        boolean old = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
        world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(false, world.getServer());
        var vole = animal(c, 18.5F, 3, 17.5F);
        var nbt = save(vole);
        nbt.putInt("VoleFoodCooldown", 0);
        vole.readCustomDataFromNbt(nbt);
        var food = new ItemEntity(world, vole.getX(), vole.getY(), vole.getZ(), new ItemStack(Items.WHEAT, 2));
        food.setPickupDelay(0);
        world.spawnEntity(food);
        c.runAtTick(80, () -> {
            try {
                c.assertTrue(
                        vole.carriedFood().isEmpty()
                                && food.isAlive()
                                && food.getStack().getCount() == 2,
                        "Disabled mobGriefing prevents autonomous pickup and forage clipping");
                c.assertTrue(
                        world.getBlockState(c.getAbsolutePos(new BlockPos(18, 3, 16)))
                                .isOf(Blocks.SHORT_GRASS),
                        "Restoration plants remain physically intact");
                feed(c, vole, new ItemStack(Items.WHEAT));
                c.assertTrue(
                        vole.carriedFood().isOf(Items.WHEAT),
                        "Explicit player feeding still works when mobGriefing is off");
                c.complete();
            } finally {
                world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(old, world.getServer());
            }
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "vole_clipping", skyAccess = true, tickLimit = 10)
    public void CosmeticGrassClippingsCannotMintRecoverablePlants(TestContext c) {
        bank(c);
        var vole = animal(c, 18.5F, 3, 17.5F);
        var nbt = save(vole);
        nbt.put("VoleFood", new ItemStack(Items.SHORT_GRASS).encode(c.getWorld().getRegistryManager()));
        nbt.putBoolean("VolePlantClipping", true);
        vole.readCustomDataFromNbt(nbt);
        c.assertTrue(
                vole.isPlantClipping() && vole.carriedFood().isOf(Items.SHORT_GRASS),
                "A saved clipping remains visible and marked as non-recoverable forage");
        vole.onDeath(c.getWorld().getDamageSources().generic());
        c.assertTrue(
                c.getWorld()
                        .getEntitiesByClass(
                                ItemEntity.class, vole.getBoundingBox().expand(2), e -> e.getStack()
                                        .isOf(Items.SHORT_GRASS))
                        .isEmpty(),
                "Clipping an intact habitat plant does not mint a duplicate plant item");
        c.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "vole_flee", skyAccess = true, tickLimit = 150)
    public void DamageInterruptsSeatedNibblingAndPhysicallyFlees(TestContext c) {
        bank(c);
        var vole = animal(c, 18.5F, 3, 17.5F);
        feed(c, vole, new ItemStack(Items.WHEAT));
        c.runAtTick(30, () -> {
            Vec3d origin = vole.getPos();
            c.assertTrue(
                    vole.damage(c.getWorld().getDamageSources().generic(), 1), "The real living entity accepts damage");
            c.assertTrue(
                    vole.activity() == WaterVoleEntity.FLEEING && vole.frightenedTicks() > 0,
                    "Damage immediately interrupts every stationary meal/hiding state");
            c.assertTrue(
                    vole.carriedFood().isOf(Items.WHEAT),
                    "Frightening an animal does not teleport or destroy its held item");
            c.runAtTick(120, () -> {
                c.assertTrue(
                        vole.getPos().squaredDistanceTo(origin) > .2,
                        "The fleeing animal actually moves using production navigation");
                c.complete();
            });
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "vole_swim", skyAccess = true, tickLimit = 360)
    public void SwimmingVoleReachesCoveredBankAndFinishesMeal(TestContext c) {
        bank(c);
        var vole = animal(c, 18.5F, 2.7F, 19.5F);
        feed(c, vole, new ItemStack(Items.WHEAT));
        Vec3d start = vole.getPos();
        StringBuilder trajectory = new StringBuilder();
        boolean[] dryMeal = {false}, finishedMeal = {false};
        for (int t = 5; t <= 315; t += 5)
            c.runAtTick(t, () -> {
                if (vole.activity() == WaterVoleEntity.NIBBLING && !vole.isTouchingWater() && vole.isOnGround())
                    dryMeal[0] = true;
                if (dryMeal[0] && vole.carriedFood().isEmpty()) finishedMeal[0] = true;
            });
        for (int t : new int[] {20, 40, 60, 80}) {
            final int tick = t;
            c.runAtTick(
                    t, () -> trajectory.append(" t=").append(tick).append(' ').append(movement(vole)));
        }
        c.runAtTick(
                80,
                () -> c.assertTrue(
                        vole.getPos().squaredDistanceTo(start) > .05,
                        "After a full staggered decision/route window, swimming must physically progress: "
                                + trajectory));
        c.runAtTick(320, () -> {
            c.assertTrue(
                    vole.isAlive() && vole.getAir() > 0, "A short surface swim does not strand or drown the animal");
            c.assertTrue(
                    dryMeal[0] && finishedMeal[0],
                    "Production amphibious navigation exits the water and completes a seated meal before resuming independent activity: "
                            + movement(vole) + trajectory);
            c.complete();
        });
    }

    private static String movement(WaterVoleEntity vole) {
        var path = vole.getNavigation().getCurrentPath();
        return "pos=" + vole.getPos() + ", state=" + vole.activity() + ", dest=" + vole.destination() + ", ground="
                + vole.isOnGround() + ", speed=" + vole.getMovementSpeed() + ", velocity=" + vole.getVelocity()
                + ", nav="
                + (path == null
                        ? "none"
                        : path.getCurrentNodeIndex() + "/" + path.getLength() + " reaches=" + path.reachesTarget());
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "vole_burrow", skyAccess = true, tickLimit = 10)
    public void BurrowShapeHasRealEntranceInEveryOrientation(TestContext c) {
        bank(c);
        BlockPos p = c.getAbsolutePos(new BlockPos(18, 3, 16));
        for (Direction direction : Direction.Type.HORIZONTAL) {
            var state = WaterVoleContent.BURROW.getDefaultState().with(WaterVoleBurrowBlock.FACING, direction);
            var shape = state.getCollisionShape(c.getWorld(), p);
            c.assertTrue(
                    shape == state.getCollisionShape(c.getWorld(), p),
                    "Repeated collision queries reuse the immutable cached voxel shape");
            Box body = new Box(.3, 0, .3, .7, .35, .7);
            c.assertTrue(
                    shape.getBoundingBoxes().stream().noneMatch(b -> b.intersects(body)),
                    "The actual adult vole fits inside every orientation of the hollow shelter");
            var front = body.offset(direction.getOffsetX() * .35, 0, direction.getOffsetZ() * .35);
            c.assertTrue(
                    shape.getBoundingBoxes().stream().noneMatch(b -> b.intersects(front)),
                    "The corresponding front entrance has continuous clearance");
            c.assertTrue(
                    shape.getBoundingBoxes().stream().anyMatch(b -> b.intersects(body.offset(0, .5, 0))),
                    "The shelter still has a solid physical roof");
        }
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_burrow_path",
            skyAccess = true,
            tickLimit = 100)
    public void ProductionNavigationSeatsMealAtTheBurrowDoorstep(TestContext c) {
        bank(c);
        BlockPos home = c.getAbsolutePos(new BlockPos(18, 3, 16));
        c.getWorld().setBlockState(home, WaterVoleContent.BURROW.getDefaultState(), Block.NOTIFY_ALL);
        var vole = animal(c, 18.5F, 3, 14.5F);
        var nbt = save(vole);
        nbt.putLong("VoleBurrow", home.asLong());
        nbt.putString(
                "VoleBurrowDimension", c.getWorld().getRegistryKey().getValue().toString());
        vole.readCustomDataFromNbt(nbt);
        feed(c, vole, new ItemStack(Items.WHEAT));
        c.runAtTick(90, () -> {
            c.assertTrue(
                    vole.getBlockPos().equals(home.north()),
                    "The real path approaches the north doorway: " + vole.getPos());
            c.assertTrue(
                    vole.activity() == WaterVoleEntity.NIBBLING,
                    "An upright meal stays on the doorstep with clear headroom, beside the sheltered hollow");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_burrow_hide",
            skyAccess = true,
            tickLimit = 120)
    public void FrightenedVolePhysicallyEntersHollowThroughEntrance(TestContext c) {
        bank(c);
        BlockPos home = c.getAbsolutePos(new BlockPos(18, 3, 16));
        c.getWorld().setBlockState(home, WaterVoleContent.BURROW.getDefaultState(), Block.NOTIFY_ALL);
        var vole = animal(c, 18.5F, 3, 14.5F);
        var nbt = save(vole);
        nbt.putLong("VoleBurrow", home.asLong());
        nbt.putString(
                "VoleBurrowDimension", c.getWorld().getRegistryKey().getValue().toString());
        nbt.putInt("VoleFrightened", 180);
        nbt.putInt("VoleActivity", WaterVoleEntity.FLEEING);
        vole.readCustomDataFromNbt(nbt);
        c.runAtTick(100, () -> {
            c.assertTrue(
                    vole.getBlockPos().equals(home),
                    "Production navigation physically enters the bank hollow from its doorway: " + vole.getPos());
            c.assertTrue(
                    vole.activity() == WaterVoleEntity.HIDING,
                    "A sheltered frightened vole hides under the solid roof");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_deep_water",
            skyAccess = true,
            tickLimit = 200)
    public void VoleSubmergedBelowSeveralWaterBlocksSurfacesWithoutAPath(TestContext c) {
        bank(c);
        for (int x = 15; x <= 21; x++)
            for (int z = 15; z <= 21; z++)
                for (int y = 3; y <= 8; y++)
                    c.setBlockState(x, y, z, x == 15 || x == 21 || z == 15 || z == 21 ? Blocks.GLASS : Blocks.WATER);
        var vole = animal(c, 18.5F, 3.2F, 18.5F);
        c.runAtTick(160, () -> {
            double surface = c.getAbsolutePos(new BlockPos(18, 8, 18)).getY() + .5;
            c.assertTrue(
                    vole.getY() > surface && vole.isAlive() && vole.getAir() > 0,
                    "Buoyancy rises to the actual surface, rather than equilibrating inside a submerged block: "
                            + vole.getY());
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_flooded_burrow",
            skyAccess = true,
            tickLimit = 20)
    public void FloodedBurrowIsNotDryShelterAndSupportLossReturnsWater(TestContext c) {
        bank(c);
        BlockPos p = c.getAbsolutePos(new BlockPos(18, 3, 16));
        var state = WaterVoleContent.BURROW.getDefaultState().with(WaterVoleBurrowBlock.WATERLOGGED, true);
        c.getWorld().setBlockState(p, state, Block.NOTIFY_ALL);
        c.assertFalse(
                WaterVoleBurrowBlock.usable(state),
                "A flooded burrow is excluded from dry meal and hiding destinations");
        c.getWorld().setBlockState(p.down(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        c.runAtTick(1, () -> {
            c.assertTrue(
                    c.getWorld().getFluidState(p).isIn(FluidTags.WATER), "Support loss restores the original water");
            long drops = c
                    .getWorld()
                    .getEntitiesByClass(ItemEntity.class, new Box(p).expand(2), e -> e.getStack()
                            .isOf(WaterVoleContent.BURROW_ITEM))
                    .stream()
                    .mapToInt(e -> e.getStack().getCount())
                    .sum();
            c.assertTrue(drops == 1, "The broken supported shelter drops exactly one recoverable block");
            c.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "vole_unloaded", skyAccess = true, tickLimit = 10)
    public void HabitatAndPathsDoNotLoadAbsentChunks(TestContext c) {
        bank(c);
        var world = c.getWorld();
        BlockPos remote = c.getAbsolutePos(new BlockPos(30000, 3, 30000));
        c.assertTrue(
                world.getChunkManager().getWorldChunk(remote.getX() >> 4, remote.getZ() >> 4) == null,
                "The remote test chunk is genuinely absent");
        c.assertTrue(
                WaterVoleHabitat.connectedCover(world, remote, 16) == 0 && !WaterVoleContent.replenish(world, remote),
                "Missing terrain supplies no habitat or natural arrival");
        c.assertTrue(
                world.getChunkManager().getWorldChunk(remote.getX() >> 4, remote.getZ() >> 4) == null,
                "Habitat checks never synchronously create the absent chunk");
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_path_budget",
            skyAccess = true,
            tickLimit = 10)
    public void VoleNavigationUsesSharedQuotaAndDefersWithoutSpinning(TestContext c) {
        bank(c);
        var world = c.getWorld();
        var vole = animal(c, 18.5F, 3, 17.5F);
        int old = RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick;
        boolean diagnostics = AiDiagnostics.enabled(world);
        try {
            RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = 1;
            AiWorkBudget.clear(world);
            AiDiagnostics.setEnabled(world, true);
            AiDiagnostics.reset(world);
            c.assertTrue(
                    AiWorkBudget.tryAcquire(world, java.util.UUID.randomUUID()),
                    "Another animal consumes this world's one available search");
            var path = vole.getNavigation().findPathTo(c.getAbsolutePos(new BlockPos(22, 3, 17)), 0);
            c.assertTrue(path == null, "The vole defers its expensive search when the common world quota is exhausted");
            c.assertTrue(
                    AiDiagnostics.snapshot(world).counters().getOrDefault("path.deferred", 0L) > 0,
                    "Optional diagnostics record the deferred shared request");
        } finally {
            RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = old;
            AiWorkBudget.clear(world);
            AiDiagnostics.setEnabled(world, diagnostics);
        }
        c.complete();
    }

    /**
     * A river {@code width} cells wide across the whole template, its surface at {@code y = 2}, with banks whose ground
     * stands {@code rise} blocks above the water's floor block and is made of {@code shore}. No cover anywhere unless
     * the caller plants some.
     */
    private static void river(TestContext c, int width, int rise, Block shore) {
        c.setTime(6000);
        c.getWorld().resetWeather();
        int from = 18 - width / 2, to = from + width - 1;
        for (int x = 4; x <= 36; x++)
            for (int z = 4; z <= 34; z++) {
                boolean water = z >= from && z <= to;
                c.setBlockState(x, 0, z, Blocks.STONE);
                c.setBlockState(x, 1, z, water ? Blocks.GRAVEL : Blocks.DIRT);
                for (int y = 2; y <= 9; y++) {
                    Block block = water
                            ? y == 2 ? Blocks.WATER : Blocks.AIR
                            : y < 2 + rise ? Blocks.DIRT : y == 2 + rise ? shore : Blocks.AIR;
                    c.setBlockState(x, y, z, block);
                }
            }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_wide_river",
            skyAccess = true,
            tickLimit = 900)
    public void VoleInAWideRiverWithNoCoverNearbySwimsToABank(TestContext c) {
        river(c, 11, 0, Blocks.GRASS_BLOCK);
        // The only cover is far along the bank, out of a short look round.
        for (int x = 33; x <= 35; x++) c.setBlockState(x, 3, 12, Blocks.SHORT_GRASS);
        reachesLand(c, animal(c, 12.5F, 2.7F, 18.5F), 880, "Mid-river, banks bare");
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_high_bank",
            skyAccess = true,
            tickLimit = 900)
    public void VoleClimbsOutOverABankOneBlockAboveTheWater(TestContext c) {
        river(c, 5, 1, Blocks.GRASS_BLOCK);
        for (int x = 4; x <= 36; x++) {
            c.setBlockState(x, 4, 15, Blocks.SHORT_GRASS);
            c.setBlockState(x, 4, 21, Blocks.SHORT_GRASS);
        }
        reachesLand(c, animal(c, 18.5F, 2.7F, 18.5F), 880, "Bank top a block above the water");
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "vole_stone_shore",
            skyAccess = true,
            tickLimit = 900)
    public void VoleLeavesWaterOntoABareStoneShore(TestContext c) {
        river(c, 7, 0, Blocks.STONE);
        reachesLand(c, animal(c, 18.5F, 2.7F, 18.5F), 880, "Stone shore, no cover");
    }

    /** Runs until the vole stands on dry ground, failing with its trajectory if it is still in the water by then. */
    private static void reachesLand(TestContext c, WaterVoleEntity vole, int by, String what) {
        StringBuilder trajectory = new StringBuilder();
        for (int t = 40; t < by; t += 40) {
            final int tick = t;
            c.runAtTick(
                    t, () -> trajectory.append("\n t=").append(tick).append(' ').append(movement(vole)));
        }
        boolean[] done = {false};
        int[] ticks = {0};
        for (int t = 1; t <= by; t++)
            c.runAtTick(t, () -> {
                if (done[0]) return;
                ticks[0]++;
                if (!vole.isTouchingWater() && vole.isOnGround() && vole.isAlive()) {
                    done[0] = true;
                    c.complete();
                } else if (ticks[0] == by)
                    throw new GameTestException(what + ": still in the water after " + by + " ticks." + trajectory);
            });
    }
}
