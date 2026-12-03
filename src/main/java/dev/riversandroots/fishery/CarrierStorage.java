package dev.riversandroots.fishery;

import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.enums.ChestType;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * The storage a Carrier's Hut is attached to, used exactly as a hopper on that side would use it: a fishery core
 * lets fish out and nothing in, its Catch Store takes fish only, and a chest, a Delivery Landing, a Wagon Depot or
 * either's Cargo Store take anything. A double chest is one store, as it is to a hopper. Removal happens only after the receiving side is known to have room.
 */
public final class CarrierStorage {
    /** What a hut's back is touching: chests, fisheries, Delivery Landings and Wagon Depots, and their stores. */
    public enum Kind {
        NONE("nothing"),
        FISHERY("a fishery"),
        CATCH_STORE("a fishery's Catch Store"),
        DEPOT("a Wagon Depot"),
        DEPOT_STORE("a Wagon Depot's Cargo Store"),
        LANDING("a Delivery Landing"),
        LANDING_STORE("a Delivery Landing's Cargo Store"),
        CHEST("a chest");

        private final String description;

        Kind(String description) {
            this.description = description;
        }

        public String description() {
            return description;
        }
    }

    /**
     * One attached inventory, seen from the face that touches the hut. {@code pos} identifies the store: for a
     * double chest it is the same half whichever half the hut touches.
     */
    public record Attached(Kind kind, BlockPos pos, Inventory inventory, Direction side) {}

    private CarrierStorage() {}

    /** The eligible storage directly behind a hut, or null. Never loads chunks. */
    @Nullable
    public static Attached resolve(World world, BlockPos hut, Direction facing) {
        BlockPos target = hut.offset(facing.getOpposite());
        if (!FisheryUpgrades.loaded(world, target)) return null;
        var state = world.getBlockState(target);
        var entity = world.getBlockEntity(target);
        Kind kind = Kind.NONE;
        if (entity instanceof SustainableFisheryBlockEntity) kind = Kind.FISHERY;
        else if (entity instanceof FisheryCatchStoreBlockEntity && FisheryUpgrades.owner(world, target, state) != null)
            kind = Kind.CATCH_STORE;
        else if (entity instanceof RiverDeliveryLandingBlockEntity landing)
            kind = landing.land() ? Kind.DEPOT : Kind.LANDING;
        else if (entity instanceof DeliveryCargoStoreBlockEntity) {
            // A Cargo Store counts only while it is attached to the landing or depot behind it.
            BlockPos core = DeliveryUpgrades.owner(world, target, state);
            if (core != null && world.getBlockState(core).getBlock() instanceof RiverDeliveryLandingBlock block)
                kind = block instanceof WagonDepotBlock ? Kind.DEPOT_STORE : Kind.LANDING_STORE;
        } else if (entity instanceof ChestBlockEntity && state.getBlock() instanceof ChestBlock chest)
            return chest(world, target, state, chest, entity, facing);
        if (kind == Kind.NONE || !(entity instanceof Inventory inventory) || entity.isRemoved()) return null;
        return new Attached(kind, target.toImmutable(), inventory, facing);
    }

    /** A chest or trapped chest, both halves of a double chest together; never the ender chest. */
    @Nullable
    private static Attached chest(
            World world, BlockPos target, BlockState state, ChestBlock chest, BlockEntity entity, Direction facing) {
        if (entity.isRemoved()) return null;
        BlockPos key = target.toImmutable();
        if (state.get(ChestBlock.CHEST_TYPE) != ChestType.SINGLE) {
            BlockPos other = target.offset(ChestBlock.getFacing(state));
            // The other half may sit in a neighbouring chunk: never load it just to look.
            if (!FisheryUpgrades.loaded(world, other)) return null;
            if (other.compareTo(key) < 0) key = other.toImmutable();
        }
        // The same lookup a hopper uses, so a cat sitting on the lid does not stop the Coglings either.
        Inventory inventory = ChestBlock.getInventory(chest, state, world, target, true);
        return inventory == null ? null : new Attached(Kind.CHEST, key, inventory, facing);
    }

    private static int[] slots(Attached a) {
        if (a.inventory() instanceof SidedInventory sided) return sided.getAvailableSlots(a.side());
        int[] all = new int[a.inventory().size()];
        for (int i = 0; i < all.length; i++) all[i] = i;
        return all;
    }

    private static boolean canInsert(Attached a, int slot, ItemStack stack) {
        return a.inventory().isValid(slot, stack)
                && (!(a.inventory() instanceof SidedInventory sided) || sided.canInsert(slot, stack, a.side()));
    }

    private static boolean canExtract(Attached a, int slot, ItemStack stack) {
        return !(a.inventory() instanceof SidedInventory sided) || sided.canExtract(slot, stack, a.side());
    }

    private static int limit(Attached a, ItemStack stack) {
        return Math.min(stack.getMaxCount(), a.inventory().getMaxCount(stack));
    }

    /** How many of this exact stack the storage could take now, up to {@code wanted}. */
    public static int room(Attached a, ItemStack stack, int wanted) {
        if (stack.isEmpty() || wanted <= 0) return 0;
        int room = 0;
        for (int slot : slots(a)) {
            if (slot < 0 || slot >= a.inventory().size() || !canInsert(a, slot, stack)) continue;
            ItemStack current = a.inventory().getStack(slot);
            if (current.isEmpty()) room += limit(a, stack);
            else if (ItemStack.areItemsAndComponentsEqual(current, stack))
                room += Math.max(0, limit(a, stack) - current.getCount());
            if (room >= wanted) return wanted;
        }
        return room;
    }

    /** Whether any stack the filter accepts could leave this storage. */
    public static boolean has(Attached a, Predicate<ItemStack> wanted) {
        for (int slot : slots(a)) {
            if (slot < 0 || slot >= a.inventory().size()) continue;
            ItemStack stack = a.inventory().getStack(slot);
            if (!stack.isEmpty() && wanted.test(stack) && canExtract(a, slot, stack)) return true;
        }
        return false;
    }

    /**
     * Takes up to {@code max} of the first wanted item that the receiver has room for, gathered across slots.
     * Returns the removed stack, or empty. {@code receiver} is how many of that stack the far end can take.
     */
    public static ItemStack extract(
            Attached a, Predicate<ItemStack> wanted, int max, java.util.function.ToIntFunction<ItemStack> receiver) {
        Inventory inventory = a.inventory();
        int[] slots = slots(a);
        for (int slot : slots) {
            if (slot < 0 || slot >= inventory.size()) continue;
            ItemStack first = inventory.getStack(slot);
            if (first.isEmpty() || !wanted.test(first) || !canExtract(a, slot, first)) continue;
            int amount = Math.min(max, Math.min(first.getMaxCount(), receiver.applyAsInt(first)));
            if (amount <= 0) continue;
            ItemStack template = first.copyWithCount(1);
            int taken = 0;
            for (int other : slots) {
                if (taken >= amount || other < 0 || other >= inventory.size()) continue;
                ItemStack stack = inventory.getStack(other);
                if (stack.isEmpty()
                        || !ItemStack.areItemsAndComponentsEqual(stack, template)
                        || !canExtract(a, other, stack)) continue;
                int part = Math.min(amount - taken, stack.getCount());
                inventory.removeStack(other, part);
                taken += part;
            }
            if (taken > 0) {
                inventory.markDirty();
                return template.copyWithCount(taken);
            }
        }
        return ItemStack.EMPTY;
    }

    /** Puts as much of the stack as fits, topping up matching stacks first; returns what is left. */
    public static ItemStack insert(Attached a, ItemStack offered) {
        if (offered.isEmpty()) return ItemStack.EMPTY;
        ItemStack remaining = offered.copy();
        Inventory inventory = a.inventory();
        int[] slots = slots(a);
        for (int pass = 0; pass < 2 && !remaining.isEmpty(); pass++)
            for (int slot : slots) {
                if (remaining.isEmpty()) break;
                if (slot < 0 || slot >= inventory.size() || !canInsert(a, slot, remaining)) continue;
                ItemStack current = inventory.getStack(slot);
                int cap = limit(a, remaining);
                if (pass == 0 && !current.isEmpty() && ItemStack.areItemsAndComponentsEqual(current, remaining)) {
                    int moved = Math.min(remaining.getCount(), cap - current.getCount());
                    if (moved <= 0) continue;
                    current.increment(moved);
                    remaining.decrement(moved);
                } else if (pass == 1 && current.isEmpty()) {
                    int moved = Math.min(remaining.getCount(), cap);
                    inventory.setStack(slot, remaining.copyWithCount(moved));
                    remaining.decrement(moved);
                }
            }
        if (remaining.getCount() != offered.getCount()) inventory.markDirty();
        return remaining;
    }
}
