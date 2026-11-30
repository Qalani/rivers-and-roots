package dev.riversandroots.fishery;

import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.HopperBlock;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameMode;

/** Actual stored cargo, inventory withdrawals and saved provenance under the two-way delivery rules. */
public final class DeliveryCargoLedgerGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private record Storage(RiverDeliveryLandingBlockEntity landing, DeliveryCargoStoreBlockEntity rear) {}

    private static Storage storage(TestContext test, boolean rear) {
        var world = test.getWorld();
        for (int x = 8; x <= 14; x++)
            for (int z = 12; z <= 19; z++) {
                for (int y = 3; y <= 4; y++)
                    world.setBlockState(
                            test.getAbsolutePos(new BlockPos(x, y, z)), Blocks.STONE.getDefaultState(), FLAGS);
                for (int y = 5; y <= 8; y++)
                    world.setBlockState(
                            test.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
        BlockPos pos = test.getAbsolutePos(new BlockPos(11, 5, 15));
        world.setBlockState(pos.south(), Blocks.WATER.getDefaultState(), FLAGS);
        world.setBlockState(
                pos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, Direction.SOUTH)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(pos);
        DeliveryCargoStoreBlockEntity store = null;
        if (rear) {
            world.setBlockState(
                    pos.north(),
                    DeliveryUpgrades.STORAGE.getDefaultState().with(DeliveryUpgradeBlock.FACING, Direction.SOUTH),
                    FLAGS);
            store = (DeliveryCargoStoreBlockEntity) world.getBlockEntity(pos.north());
            landing.invalidateLayout();
            test.assertTrue(
                    DeliveryUpgrades.store(world, pos, landing.getCachedState()) == store,
                    "The extra inventory is the actual attached rear Cargo Store");
        }
        return new Storage(landing, store);
    }

    private static ItemStack named(ItemStack stack, String name) {
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal(name));
        return stack;
    }

    private static int count(Inventory inventory, ItemStack sample) {
        int result = 0;
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack item = inventory.getStack(slot);
            if (ItemStack.areItemsAndComponentsEqual(item, sample)) result += item.getCount();
        }
        return result;
    }

    private static int slot(Inventory inventory, ItemStack sample) {
        for (int i = 0; i < inventory.size(); i++)
            if (ItemStack.areItemsAndComponentsEqual(inventory.getStack(i), sample)) return i;
        return -1;
    }

    private static void inserted(TestContext test, ItemStack remainder) {
        test.assertTrue(remainder.isEmpty(), "The actual receiving inventory accepts the whole offered stack");
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_ledger_components",
            skyAccess = true,
            tickLimit = 10)
    public void receivedPortionsStayBehindWhileFreshAndOtherOriginCargoCanTravelWithComponentsIntact(TestContext test) {
        var landing = storage(test, false).landing();
        UUID upstream = UUID.randomUUID(), other = UUID.randomUUID();
        ItemStack marked = named(new ItemStack(Items.COD), "Reedbank catch"), ordinary = new ItemStack(Items.COD);
        inserted(test, landing.insertReceivedCargo(marked.copyWithCount(9), upstream));
        inserted(test, landing.insertCargo(marked.copyWithCount(5)));
        inserted(test, landing.insertCargo(ordinary.copyWithCount(7)));
        int markedSlot = slot(landing, marked), plainSlot = slot(landing, ordinary);
        test.assertTrue(
                markedSlot >= 0 && plainSlot >= 0 && markedSlot != plainSlot,
                "Component-distinct fish occupy different actual inventory stacks");
        test.assertTrue(
                landing.eligibleCargo(markedSlot, upstream) == 5 && landing.eligibleCargo(markedSlot, other) == 14,
                "Only the nine fish received from this recipient are excluded from its return load");
        SimpleInventory aboard = new SimpleInventory(3);
        aboard.setStack(0, landing.removeCargo(markedSlot, 5, upstream));
        test.assertTrue(
                count(aboard, marked) == 5
                        && count(landing, marked) == 9
                        && landing.eligibleCargo(markedSlot, upstream) == 0,
                "An eligible automatic pickup preserves the received portion and moves five real component-bearing fish");
        test.assertTrue(
                landing.eligibleCargo(plainSlot, upstream) == 7,
                "The annotation does not exclude unrelated fish components");
        inserted(test, landing.insertReceivedCargo(marked.copyWithCount(3), other));
        test.assertTrue(
                landing.eligibleCargo(markedSlot, upstream) == 3 && landing.eligibleCargo(markedSlot, other) == 9,
                "Two origins sharing a stack retain independent exclusions");
        aboard.setStack(1, landing.removeCargo(markedSlot, 3, upstream));
        test.assertTrue(
                count(aboard, marked) == 8
                        && count(landing, marked) == 9
                        && landing.eligibleCargo(markedSlot, upstream) == 0
                        && landing.eligibleCargo(markedSlot, other) == 9
                        && count(landing, ordinary) == 7,
                "Removing another origin retires only its provenance and conserves all seventeen named and seven ordinary fish");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_ledger_menu",
            skyAccess = true,
            tickLimit = 10)
    public void ordinaryInventoryAndMenuWithdrawalsRetireReceiptsBeforeSameItemStockIsReinserted(TestContext test) {
        var landing = storage(test, false).landing();
        UUID sender = UUID.randomUUID();
        ItemStack fish = new ItemStack(Items.SALMON);
        inserted(test, landing.insertReceivedCargo(fish.copyWithCount(16), sender));
        inserted(test, landing.insertCargo(fish.copyWithCount(4)));
        SimpleInventory taken = new SimpleInventory(1);
        taken.setStack(0, landing.removeStack(0, 6));
        test.assertTrue(
                count(landing, fish) == 14 && landing.eligibleCargo(0, sender) == 4,
                "Ordinary partial extraction consumes received stock before the four fresh salmon");
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setPosition(landing.getPos().toCenterPos().add(0, 1, 1));
        player.getInventory().setStack(9, landing.getStack(0).copyWithCount(5));
        landing.getStack(0).decrement(5);
        landing.markDirty();
        test.assertTrue(
                count(landing, fish) == 9 && landing.eligibleCargo(0, sender) == 4,
                "Direct inventory decrement followed by markDirty retires its removed received portion immediately");
        var menu = new RiverDeliveryScreenHandler(91, player.getInventory(), landing);
        player.currentScreenHandler = menu;
        test.assertTrue(
                !menu.quickMove(player, 0).isEmpty() && landing.isEmpty() && count(player.getInventory(), fish) == 14,
                "The real landing menu moves all remaining fish into the player's inventory");
        for (int i = 0; i < 36; i++)
            if (!player.getInventory().getStack(i).isEmpty()) menu.quickMove(player, i < 9 ? 54 + i : 18 + i);
        test.assertTrue(
                count(landing, fish) == 14
                        && count(player.getInventory(), fish) == 0
                        && landing.eligibleCargo(slot(landing, fish), sender) == 14,
                "Reinserted same-item stock is eligible; old receipts do not permanently blacklist salmon");
        test.assertTrue(
                count(landing, fish) + count(player.getInventory(), fish) + count(taken, fish) == 20,
                "Menu and inventory operations conserve all twenty actual salmon");
        player.currentScreenHandler = player.playerScreenHandler;
        menu.onClosed(player);
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_ledger_hopper_store",
            skyAccess = true,
            tickLimit = 40)
    public void aRealHopperRetiresRearStoreProvenanceAndWithdrawnSuppliesCanBeRestocked(TestContext test) {
        Storage storage = storage(test, true);
        var landing = storage.landing();
        var rear = storage.rear();
        UUID sender = UUID.randomUUID();
        ItemStack fish = new ItemStack(Items.COD);
        for (int i = 0; i < landing.size(); i++) landing.setStack(i, new ItemStack(Items.STONE, 64));
        inserted(test, landing.insertReceivedCargo(fish.copyWithCount(12), sender));
        inserted(test, landing.insertCargo(fish.copyWithCount(4)));
        test.assertTrue(
                count(rear, fish) == 16 && landing.eligibleCargo(27, sender) == 4,
                "Actual excess landing cargo enters the connected rear inventory with its provenance");
        BlockPos hopperPos = rear.getPos().down();
        test.getWorld()
                .setBlockState(
                        hopperPos,
                        Blocks.HOPPER
                                .getDefaultState()
                                .with(HopperBlock.FACING, Direction.DOWN)
                                .with(HopperBlock.ENABLED, true),
                        FLAGS);
        var hopper = (HopperBlockEntity) test.getWorld().getBlockEntity(hopperPos);
        test.runAtTick(20, () -> {
            int extracted = count(hopper, fish);
            test.assertTrue(
                    extracted > 0 && extracted < 12,
                    "The ordinary ticking hopper extracts real items through the Cargo Store inventory API");
            test.assertTrue(
                    count(rear, fish) + extracted == 16 && landing.eligibleCargo(27, sender) == 4,
                    "Hopper extraction conserves cargo and retires delivered counts while leaving the fresh portion eligible");
            test.getWorld()
                    .setBlockState(
                            hopperPos,
                            test.getWorld().getBlockState(hopperPos).with(HopperBlock.ENABLED, false),
                            FLAGS);
            ItemStack rest = rear.removeStack(0);
            test.assertTrue(landing.eligibleCargo(27, sender) == 0, "An emptied rear slot retains no ghost provenance");
            inserted(test, landing.insertCargo(rest));
            for (int i = 0; i < hopper.size(); i++)
                if (!hopper.getStack(i).isEmpty()) inserted(test, landing.insertCargo(hopper.removeStack(i)));
            test.assertTrue(
                    count(rear, fish) == 16 && hopper.isEmpty() && landing.eligibleCargo(27, sender) == 16,
                    "The same fish can be intentionally restocked after withdrawal, without permanent exclusions or duplicated inventory");
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_ledger_persistence",
            skyAccess = true,
            tickLimit = 10)
    public void landingAndRearStoreReloadRetainRealStockAndCopiedBlocksCannotMintReceiptsOrCargo(TestContext test) {
        Storage storage = storage(test, true);
        var landing = storage.landing();
        var rear = storage.rear();
        var lookup = test.getWorld().getRegistryManager();
        UUID upstream = UUID.randomUUID(), downstream = UUID.randomUUID(), identity = landing.generationId();
        ItemStack fish = named(new ItemStack(Items.COD), "Upstream catch"),
                stone = named(new ItemStack(Items.STONE), "Quarry supplies");
        inserted(test, landing.insertReceivedCargo(fish.copyWithCount(8), upstream));
        inserted(test, landing.insertCargo(fish.copyWithCount(3)));
        for (int i = 1; i < landing.size(); i++) landing.setStack(i, new ItemStack(Items.DIRT, 64));
        inserted(test, landing.insertReceivedCargo(stone.copyWithCount(6), downstream));
        inserted(test, landing.insertCargo(stone.copyWithCount(2)));
        NbtCompound saved = landing.createNbt(lookup), stored = rear.createNbt(lookup);
        landing.read(saved, lookup);
        rear.read(stored, lookup);
        test.assertTrue(
                landing.generationId().equals(identity)
                        && count(landing, fish) == 11
                        && count(rear, stone) == 8
                        && landing.eligibleCargo(0, upstream) == 3
                        && landing.eligibleCargo(27, downstream) == 2,
                "Saving and reloading preserve both physical inventories, components and the distinct received portions");
        NbtCompound copied = saved.copy(), copiedStore = stored.copy();
        landing.removeFromCopiedStackNbt(copied);
        rear.removeFromCopiedStackNbt(copiedStore);
        test.assertTrue(
                !copied.contains("Items")
                        && !copied.contains("DeliveryCargoOrigins")
                        && !copiedStore.contains("Items")
                        && !copiedStore.contains("DeliveryCargoOrigins"),
                "Copied block-item data cannot carry real contents or their provenance into another inventory");
        var emptyCopy = new RiverDeliveryLandingBlockEntity(landing.getPos(), landing.getCachedState());
        emptyCopy.read(copied, lookup);
        var emptyRear = new DeliveryCargoStoreBlockEntity(rear.getPos(), rear.getCachedState());
        emptyRear.read(copiedStore, lookup);
        test.assertTrue(
                emptyCopy.isEmpty()
                        && emptyRear.isEmpty()
                        && emptyCopy.eligibleCargo(0, upstream) == 0
                        && emptyRear.eligibleCargo(0, downstream) == 0,
                "Restoring copied block data creates no actual cargo and no ghost receipt");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_ledger_saved_bounds",
            skyAccess = true,
            tickLimit = 10)
    public void duplicatedAndMalformedSavedReceiptsCannotOutgrowTheirActualInventorySlots(TestContext test) {
        var landing = storage(test, false).landing();
        var lookup = test.getWorld().getRegistryManager();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        ItemStack fish = named(new ItemStack(Items.COD), "Recorded catch"), stone = new ItemStack(Items.STONE);
        inserted(test, landing.insertReceivedCargo(fish.copyWithCount(5), first));
        inserted(test, landing.insertCargo(fish.copyWithCount(7)));
        landing.setStack(1, stone.copyWithCount(3));
        NbtCompound saved = landing.createNbt(lookup);
        NbtList rows = saved.getList("DeliveryCargoOrigins", NbtElement.COMPOUND_TYPE);
        test.assertTrue(rows.size() == 1, "Only the actual received fish require a saved receipt");
        NbtCompound duplicate = rows.getCompound(0).copy();
        NbtList inflated = new NbtList();
        inflated.add(origin(second, Integer.MAX_VALUE));
        duplicate.put("Origins", inflated);
        rows.add(duplicate);
        NbtCompound outside = duplicate.copy();
        outside.putInt("Slot", 999);
        rows.add(outside);
        NbtCompound extras = new NbtCompound();
        extras.putInt("Slot", 1);
        extras.put("Item", stone.encode(lookup));
        NbtList invalidCounts = new NbtList();
        invalidCounts.add(origin(first, -123));
        invalidCounts.add(new NbtCompound());
        invalidCounts.add(origin(second, Integer.MAX_VALUE));
        extras.put("Origins", invalidCounts);
        rows.add(extras);
        saved.put("DeliveryCargoOrigins", rows);
        landing.read(saved, lookup);
        test.assertTrue(
                count(landing, fish) == 12
                        && count(landing, stone) == 3
                        && landing.eligibleCargo(0, first) == 7
                        && landing.eligibleCargo(0, second) == 12,
                "Repeated slot rows neither multiply the first receipt nor exclude cargo for a second forged duplicate origin");
        test.assertTrue(
                landing.eligibleCargo(1, second) == 0 && landing.eligibleCargo(1, first) == 3,
                "Invalid origin records are ignored and an oversized count is capped to its three actual items");
        NbtList bounded = landing.createNbt(lookup).getList("DeliveryCargoOrigins", NbtElement.COMPOUND_TYPE);
        test.assertTrue(bounded.size() <= landing.size(), "The resaved ledger remains bounded by real inventory slots");
        for (int i = 0; i < bounded.size(); i++) {
            NbtCompound row = bounded.getCompound(i);
            NbtList origins = row.getList("Origins", NbtElement.COMPOUND_TYPE);
            int recorded = 0;
            for (int j = 0; j < origins.size(); j++)
                recorded += origins.getCompound(j).getInt("Count");
            test.assertTrue(
                    recorded <= landing.getStack(row.getInt("Slot")).getCount(),
                    "A resaved slot never records more received cargo than it physically contains");
        }
        ItemStack withdrawn = landing.removeStack(0, 5);
        inserted(test, landing.insertCargo(withdrawn));
        test.assertTrue(
                landing.eligibleCargo(0, first) == 12 && count(landing, fish) == 12,
                "Retiring the real original receipt restores eligibility even after a malformed-save recovery");
        test.complete();
    }

    private static NbtCompound origin(UUID sender, int count) {
        NbtCompound result = new NbtCompound();
        result.putUuid("Generation", sender);
        result.putInt("Count", count);
        return result;
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_batch_finite",
            skyAccess = true,
            tickLimit = 10)
    public void aSavedVisitAllowanceStaysFiniteWhenMoreComponentMatchingStockArrivesDuringLoading(TestContext test) {
        var landing = storage(test, false).landing();
        var lookup = test.getWorld().getRegistryManager();
        UUID receiver = UUID.randomUUID();
        ItemStack selected = named(new ItemStack(Items.COD), "Selected catch"),
                other = named(new ItemStack(Items.COD), "Other catch");
        inserted(test, landing.insertCargo(selected.copyWithCount(20)));
        inserted(test, landing.insertCargo(other.copyWithCount(8)));
        DeliveryCargoBatch batch = new DeliveryCargoBatch();
        batch.add(selected, landing.eligibleCargo(slot(landing, selected), receiver));
        SimpleInventory aboard = new SimpleInventory(2);
        ItemStack first = landing.removeCargo(slot(landing, selected), 8, receiver);
        aboard.setStack(0, first);
        batch.taken(first, first.getCount());
        inserted(test, landing.insertCargo(selected.copyWithCount(12)));
        DeliveryCargoBatch restored = DeliveryCargoBatch.read(batch.write(lookup), lookup);
        test.assertTrue(
                restored.remaining(selected) == 12 && restored.remaining(other) == 0,
                "Reload retains the visit's remaining allowance and exact selected item components");
        ItemStack last = landing.removeCargo(slot(landing, selected), restored.remaining(selected), receiver);
        aboard.setStack(1, last);
        restored.taken(last, last.getCount());
        test.assertTrue(
                count(aboard, selected) == 20
                        && count(landing, selected) == 12
                        && count(landing, other) == 8
                        && restored.remaining(selected) == 0,
                "This visit finishes after its original twenty fish; later arrivals and a different component variant stay for another visit");
        NbtList oversized = new NbtList();
        for (int i = 0; i < 70; i++) {
            NbtCompound n = new NbtCompound();
            n.put("Item", named(new ItemStack(Items.COD), "Saved variant " + i).encode(lookup));
            n.putInt("Remaining", Integer.MAX_VALUE);
            oversized.add(n);
        }
        var bounded = DeliveryCargoBatch.read(oversized, lookup);
        NbtList resaved = bounded.write(lookup);
        test.assertTrue(
                resaved.size() <= 54,
                "Untrusted saved allowances cannot grow beyond the maximum transport hold's distinct item kinds");
        for (int i = 0; i < resaved.size(); i++)
            test.assertTrue(
                    resaved.getCompound(i).getInt("Remaining") > 0
                            && resaved.getCompound(i).getInt("Remaining") <= 54 * 99,
                    "Saved pickup allowances remain finite even for oversized input counts");
        test.assertTrue(
                count(aboard, selected) + count(landing, selected) == 32 && count(landing, other) == 8,
                "Reading or writing allowances never creates, destroys or transfers actual cargo");
        test.complete();
    }
}
