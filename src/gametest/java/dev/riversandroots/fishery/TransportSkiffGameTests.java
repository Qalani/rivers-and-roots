package dev.riversandroots.fishery;

import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Real inventories, menu actions, collision-constrained speed and old-save preservation. */
public final class TransportSkiffGameTests implements FabricGameTest {
    private static FisherySkiffEntity boat(TestContext test, boolean transport, int x) {
        var hull = (transport ? FisheryEntities.TRANSPORT_SKIFF : FisheryEntities.SKIFF).create(test.getWorld());
        test.assertTrue(hull != null, "The registered skiff type creates a physical hull");
        BlockPos p = test.getAbsolutePos(new BlockPos(x, 8, 20));
        hull.refreshPositionAndAngles(p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
        test.assertTrue(test.getWorld().spawnEntity(hull), "The actual hull enters the loaded world");
        return hull;
    }

    private static int count(Inventory inventory, Item item) {
        int total = 0;
        for (int i = 0; i < inventory.size(); i++)
            if (inventory.getStack(i).isOf(item)) total += inventory.getStack(i).getCount();
        return total;
    }

    private static ItemStack named(Item item, int count, String name) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal(name));
        return stack;
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_module_menu", tickLimit = 80)
    public void capacityModuleRemovalIsGuardedAndHigherTierExchangeKeepsEveryCargoStack(TestContext test) {
        var hull = boat(test, true, 20);
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setPosition(hull.getPos());
        test.assertTrue(
                hull.availableCargoSlots() == 4
                        && hull.size() == 54
                        && hull.deliveryParcelLimit() == 16
                        && hull.getMaxCountPerStack() == 16,
                "Transport starts with four sixteen-item cells in stable fifty-four-cell backing storage");
        test.assertFalse(
                hull.setTransportModule(1, new ItemStack(TransportSkiffModules.SPEED.getFirst())),
                "A speed module cannot enter the capacity socket");
        test.assertTrue(
                hull.setTransportModule(1, new ItemStack(TransportSkiffModules.CAPACITY.getFirst())),
                "Capacity I installs in its real socket");
        ItemStack parcel = named(Items.OAK_LOG, 13, "Upstream timber");
        hull.setStack(5, parcel.copy());
        test.assertTrue(
                hull.moduleInventory().removeStack(1).isEmpty() && hull.capacityTier() == 1,
                "Occupied expansion rows prevent removing their capacity module");
        var menu = new TransportSkiffScreenHandler(3, player.getInventory(), hull);
        player.currentScreenHandler = menu;
        test.assertTrue(
                menu.slots.get(54).x > menu.slots.get(8).x && menu.slots.get(55).x > menu.slots.get(53).x,
                "Both distinct upgrade sockets sit to the right of the cargo grid");
        test.assertFalse(
                menu.slots.get(55).canTakeItems(player),
                "The native slot extraction guard also rejects unsafe removal");
        menu.setCursorStack(new ItemStack(TransportSkiffModules.CAPACITY.get(1)));
        menu.onSlotClick(TransportSkiffScreenHandler.CAPACITY_SLOT, 0, SlotActionType.PICKUP, player);
        test.assertTrue(
                hull.capacityTier() == 2
                        && hull.availableCargoSlots() == 8
                        && menu.getCursorStack().isOf(TransportSkiffModules.CAPACITY.getFirst()),
                "A higher-tier cursor exchange returns the old module without shrinking the live cargo");
        test.assertTrue(
                hull.getStack(5).getCount() == 13 && ItemStack.areItemsAndComponentsEqual(hull.getStack(5), parcel),
                "The exact named cargo survives an open-screen capacity upgrade");
        hull.setStack(7, new ItemStack(Items.DIAMOND, 2));
        test.assertFalse(
                hull.setTransportModule(1, new ItemStack(TransportSkiffModules.CAPACITY.getFirst())),
                "Downgrading cannot conceal occupied tier-II cells");
        menu.setCursorStack(ItemStack.EMPTY);
        menu.onSlotClick(55, 1, SlotActionType.THROW, player);
        test.assertTrue(
                hull.capacityTier() == 2 && hull.getStack(7).getCount() == 2,
                "Throwing a guarded module cannot bypass its cargo condition");
        hull.removeStack(7);
        hull.removeStack(5);
        test.assertTrue(
                hull.moduleInventory().removeStack(1).isOf(TransportSkiffModules.CAPACITY.get(1))
                        && hull.availableCargoSlots() == 4,
                "Once the extra rows are empty the exact module is recoverable");
        hull.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_inventory_capacity", tickLimit = 80)
    public void automaticInsertionRespectsUnlockedRowsAndModuleCargoComponentsSurviveReload(TestContext test) {
        var hull = boat(test, true, 20);
        test.assertTrue(
                hull.insertCargo(new ItemStack(Items.STONE, 64)).isEmpty()
                        && hull.getStack(0).getCount() == 16
                        && hull.getStack(3).getCount() == 16,
                "Sixty-four stone fill the four base slots, sixteen to a slot");
        ItemStack parcel = named(Items.OAK_LOG, 16, "Restoration supplies");
        test.assertTrue(
                hull.insertCargo(parcel).getCount() == 16 && hull.getStack(4).isEmpty(),
                "A nominally empty locked slot is not usable capacity");
        ItemStack module = named(TransportSkiffModules.CAPACITY.get(3), 1, "Harbour hold IV");
        test.assertTrue(hull.setTransportModule(1, module), "Tier IV unlocks all rows");
        test.assertTrue(
                hull.insertCargo(parcel).isEmpty() && hull.getStack(4).getCount() == 16,
                "Upgrading immediately creates real insertion capacity");
        test.assertTrue(hull.deliveryParcelLimit() == 64, "Tier IV permits sixty-four items in a carried parcel");
        NbtCompound save = new NbtCompound();
        hull.writeNbt(save);
        var restored = FisheryEntities.TRANSPORT_SKIFF.create(test.getWorld());
        restored.readNbt(save);
        test.assertTrue(
                restored.capacityTier() == 4
                        && restored.availableCargoSlots() == 12
                        && ItemStack.areItemsAndComponentsEqual(
                                restored.moduleInventory().getStack(1), module)
                        && ItemStack.areItemsAndComponentsEqual(restored.getStack(4), parcel),
                "Both the installed module and real cargo preserve their custom components through entity saving");
        test.assertTrue(
                count(restored, Items.STONE) == 64 && count(restored, Items.OAK_LOG) == 16,
                "Restoration neither deletes nor duplicates stored items");
        // A hold saved when skiffs carried more: a full stack per slot, and cargo past the largest hold.
        var items = save.getList("Items", net.minecraft.nbt.NbtElement.COMPOUND_TYPE);
        items.getCompound(0).putInt("count", 64);
        var deep = items.getCompound(0).copy();
        deep.putByte("Slot", (byte) 40);
        items.add(deep);
        var legacy = FisheryEntities.TRANSPORT_SKIFF.create(test.getWorld());
        legacy.readNbt(save);
        test.assertTrue(
                legacy.getStack(0).getCount() == 64
                        && legacy.getStack(40).getCount() == 64
                        && count(legacy, Items.STONE) == 64 + 48 + 64,
                "An older, larger hold keeps every item it was saved with");
        // A missing module in an old/corrupt save keeps the actual stack extractable, rather than truncating its
        // inventory.
        save.remove("TransportModules");
        restored.readNbt(save);
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setPosition(restored.getPos());
        var menu = new TransportSkiffScreenHandler(4, player.getInventory(), restored);
        test.assertTrue(
                restored.availableCargoSlots() == 4
                        && menu.getSlot(4).isEnabled()
                        && !menu.getSlot(4).canInsert(parcel)
                        && menu.getSlot(4).takeStack(16).getCount() == 16,
                "Overflow from a missing module remains visible and removable, while new insertion stays locked");
        hull.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_legacy_kind", tickLimit = 80)
    public void legacyDeliveryHullKeepsItsIdentityPositionAndCatchWhileFishingHullsStaySmall(TestContext test) {
        var old = boat(test, false, 20);
        old.setStack(8, named(Items.SALMON, 7, "Already aboard"));
        String nickname = old.getCrewNickname();
        UUID identity = old.getUuid();
        Vec3d position = old.getPos();
        NbtCompound save = new NbtCompound();
        old.writeNbt(save);
        save.remove("TransportSkiff");
        save.remove("TransportModules");
        save.putBoolean("DeliverySkiff", true);
        old.readNbt(save);
        test.assertTrue(
                old.getUuid().equals(identity)
                        && old.getPos().equals(position)
                        && old.getCrewNickname().equals(nickname),
                "Migrating the old fishing entity ID never replaces or teleports its worker-bearing hull");
        test.assertTrue(
                old.isTransportSkiff()
                        && old.getWidth() > .89F
                        && old.getWidth() < .91F
                        && old.size() == 54
                        && old.getStack(8).getCount() == 7,
                "An old delivery binding gets the larger transport hitbox and keeps its actual fish");
        old.releaseFromFishery();
        test.assertTrue(
                old.isTransportSkiff() && RiverSkiffItem.recovered(old).isOf(FisheryContent.TRANSPORT_SKIFF_ITEM),
                "Released legacy transport hulls retain their new craft identity");
        var fishing = boat(test, false, 25);
        NbtCompound fishingSave = new NbtCompound();
        fishing.writeNbt(fishingSave);
        fishing.readNbt(fishingSave);
        test.assertTrue(
                !fishing.isTransportSkiff()
                        && fishing.size() == 9
                        && fishing.getWidth() < .71F
                        && !fishing.setTransportModule(0, new ItemStack(TransportSkiffModules.SPEED.getLast())),
                "Ordinary fisheries keep their nine-slot fishing boats and cannot silently receive transport modules");
        old.discard();
        fishing.discard();
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_speed_collision",
            skyAccess = true,
            tickLimit = 100)
    public void speedTierMovesTheRealHullFasterButCannotCrossABankOrAnotherBoat(TestContext test) {
        SustainableFisheryGameTests.river(test, 1, false);
        BlockPos start = test.getAbsolutePos(new BlockPos(25, 5, 20));
        var hull = FisheryTestProvisioning.placeTransportCrewed(test, start, Direction.EAST);
        hull.bindDelivery(start.north(3), start.north(3), UUID.randomUUID(), Direction.EAST);
        Vec3d original = hull.getPos();
        Vec3d target = original.add(2, 0, 0);
        var pose = new FisheryAnimation.Pose(target, 270, 20, 18, false, false, 0, 0);
        hull.drivePose(pose, false);
        double ordinary = hull.getPos().distanceTo(original);
        test.assertTrue(
                Math.abs(ordinary - FisherySkiffEntity.DELIVERY_CRUISE_STEP) < .001,
                "Base transport physically moves at the working delivery cruise cap");
        hull.setPosition(original);
        test.assertTrue(
                hull.setTransportModule(0, new ItemStack(TransportSkiffModules.SPEED.getLast())),
                "Speed IV installs in the speed socket");
        hull.drivePose(pose, false);
        double fast = hull.getPos().distanceTo(original);
        test.assertTrue(
                Math.abs(fast / ordinary - 1.8) < .001,
                "The speed multiplier increases actual swept travel, not just the route clock");
        // Start the bank check from the launch point: one fast stride would already reach the wall line.
        hull.setPosition(original);
        BlockPos wall = start.east();
        for (int z = -2; z <= 2; z++) {
            test.getWorld()
                    .setBlockState(
                            wall.add(0, 0, z),
                            Blocks.STONE.getDefaultState(),
                            Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
            test.getWorld()
                    .setBlockState(
                            wall.add(0, 1, z),
                            Blocks.STONE.getDefaultState(),
                            Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        }
        for (int i = 0; i < 40; i++) hull.drivePose(pose, false);
        test.assertTrue(
                hull.getBoundingBox().maxX <= wall.getX() + .03,
                "A fast transport hull still stops before the solid bank");
        for (int z = -2; z <= 2; z++) {
            test.getWorld()
                    .setBlockState(
                            wall.add(0, 0, z),
                            Blocks.WATER.getDefaultState(),
                            Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
            test.getWorld()
                    .setBlockState(
                            wall.add(0, 1, z),
                            Blocks.AIR.getDefaultState(),
                            Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        }
        hull.discard();
        hull = FisheryTestProvisioning.placeTransportCrewed(test, start, Direction.EAST);
        hull.bindDelivery(start.north(3), start.north(3), UUID.randomUUID(), Direction.EAST);
        hull.setTransportModule(0, new ItemStack(TransportSkiffModules.SPEED.getLast()));
        test.assertTrue(
                hull.drivePose(new FisheryAnimation.Pose(hull.getPos(), 270, 0, 18, false, false, 0, 0), false),
                "The moving hull leaves its parked state before approaching a neighbour");
        var neighbour = FisheryTestProvisioning.placeTransportCrewed(test, start.east(), Direction.WEST);
        hull.drivePose(pose, false);
        test.assertTrue(
                hull.collisionActive()
                        && neighbour.collisionActive()
                        && !hull.getBoundingBox().intersects(neighbour.getBoundingBox()),
                "The upgraded skiff still bumps another real hull before their hitboxes overlap");
        hull.discard();
        neighbour.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_modules_recovery", tickLimit = 80)
    public void packingAnEmptyTransportReturnsTheCorrectHullCrewAndBothExactModulesOnce(TestContext test) {
        var hull = boat(test, true, 20);
        hull.setHealth(11);
        ItemStack speed = named(TransportSkiffModules.SPEED.get(1), 1, "Copper paddle gears");
        ItemStack capacity = named(TransportSkiffModules.CAPACITY.get(2), 1, "Travel hold III");
        hull.setTransportModule(0, speed);
        hull.setTransportModule(1, capacity);
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setPosition(hull.getPos());
        player.setSneaking(true);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.WOODEN_SHOVEL));
        hull.interact(player, Hand.MAIN_HAND);
        hull.interact(player, Hand.MAIN_HAND);
        test.assertTrue(
                hull.isRemoved()
                        && count(player.getInventory(), FisheryContent.TRANSPORT_SKIFF_ITEM) == 1
                        && count(player.getInventory(), FisheryContent.CREW_ITEM) == 1
                        && count(player.getInventory(), speed.getItem()) == 1
                        && count(player.getInventory(), capacity.getItem()) == 1,
                "Packing up returns one correct hull, one worker and the two installed modules without replay duplicates");
        boolean exactSpeed = false, exactCapacity = false;
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack stack = player.getInventory().getStack(i);
            exactSpeed |= ItemStack.areItemsAndComponentsEqual(stack, speed);
            exactCapacity |= ItemStack.areItemsAndComponentsEqual(stack, capacity);
        }
        test.assertTrue(
                exactSpeed && exactCapacity && hull.moduleInventory().isEmpty(),
                "Recovery retains module custom data and relinquishes the entity's ownership");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_modules_destroy", tickLimit = 80)
    public void destroyedTransportDropsItsCargoAndInstalledModulesExactlyOnce(TestContext test) {
        var hull = boat(test, true, 20);
        hull.setTransportModule(0, new ItemStack(TransportSkiffModules.SPEED.getLast()));
        hull.setTransportModule(1, new ItemStack(TransportSkiffModules.CAPACITY.getLast()));
        hull.setStack(53, new ItemStack(Items.DIAMOND, 7));
        Box area = hull.getBoundingBox().expand(3);
        var damage = test.getWorld().getDamageSources().genericKill();
        hull.damage(damage, 1000);
        hull.onDeath(damage);
        hull.onDeath(damage);
        var drops = test.getWorld()
                .getEntitiesByClass(
                        ItemEntity.class,
                        area,
                        e -> e.getStack().isOf(Items.DIAMOND)
                                || e.getStack().isOf(TransportSkiffModules.SPEED.getLast())
                                || e.getStack().isOf(TransportSkiffModules.CAPACITY.getLast()));
        int diamonds = 0, modules = 0;
        for (var entity : drops) {
            if (entity.getStack().isOf(Items.DIAMOND))
                diamonds += entity.getStack().getCount();
            else modules += entity.getStack().getCount();
        }
        test.assertTrue(
                diamonds == 7
                        && modules == 2
                        && hull.isEmpty()
                        && hull.moduleInventory().isEmpty(),
                "Real high-row cargo and both installed modules drop once, even if death callbacks repeat");
        test.complete();
    }
}
