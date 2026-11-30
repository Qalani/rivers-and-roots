package dev.riversandroots.fishery;

import java.util.stream.IntStream;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.LockableContainerBlockEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventories;
import net.minecraft.inventory.SidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/** Independent 27-slot catch store: safe to disconnect, mine, save, or empty with hoppers. */
public final class FisheryCatchStoreBlockEntity extends LockableContainerBlockEntity implements SidedInventory {
    private static final int[] SLOTS = IntStream.range(0, 27).toArray();
    private DefaultedList<ItemStack> inventory = DefaultedList.ofSize(27, ItemStack.EMPTY);

    public FisheryCatchStoreBlockEntity(BlockPos pos, BlockState state) {
        super(FisheryContent.CATCH_STORE_ENTITY, pos, state);
    }

    public int accept(ItemStack offered) {
        if (offered.isEmpty() || !SustainableFisheryBlockEntity.isFish(offered)) return 0;
        int remaining = offered.getCount();
        for (int pass = 0; pass < 2; pass++)
            for (int slot = 0; slot < size() && remaining > 0; slot++) {
                ItemStack current = inventory.get(slot);
                if (pass == 0 && !current.isEmpty() && ItemStack.areItemsAndComponentsEqual(current, offered)) {
                    int n = Math.min(remaining, current.getMaxCount() - current.getCount());
                    if (n > 0) {
                        current.increment(n);
                        remaining -= n;
                    }
                } else if (pass == 1 && current.isEmpty()) {
                    int n = Math.min(remaining, offered.getMaxCount());
                    inventory.set(slot, offered.copyWithCount(n));
                    remaining -= n;
                }
            }
        if (remaining != offered.getCount()) {
            markDirty();
            if (world != null) world.updateComparators(pos, getCachedState().getBlock());
        }
        return offered.getCount() - remaining;
    }

    @Override
    public int size() {
        return 27;
    }

    @Override
    protected DefaultedList<ItemStack> getHeldStacks() {
        return inventory;
    }

    @Override
    protected void setHeldStacks(DefaultedList<ItemStack> stacks) {
        inventory = stacks;
    }

    @Override
    protected Text getContainerName() {
        return Text.translatable("block.riversandroots.fishery_catch_store");
    }

    @Override
    protected ScreenHandler createScreenHandler(int syncId, PlayerInventory player) {
        return GenericContainerScreenHandler.createGeneric9x3(syncId, player, this);
    }

    @Override
    public int[] getAvailableSlots(Direction side) {
        return SLOTS;
    }

    @Override
    public boolean canInsert(int slot, ItemStack stack, @Nullable Direction dir) {
        return SustainableFisheryBlockEntity.isFish(stack);
    }

    @Override
    public boolean canExtract(int slot, ItemStack stack, Direction dir) {
        return true;
    }

    @Override
    public boolean isValid(int slot, ItemStack stack) {
        return SustainableFisheryBlockEntity.isFish(stack);
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        Inventories.writeNbt(nbt, inventory, lookup);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        inventory = DefaultedList.ofSize(27, ItemStack.EMPTY);
        Inventories.readNbt(nbt, inventory, lookup);
    }

    @Override
    public void removeFromCopiedStackNbt(NbtCompound nbt) {
        super.removeFromCopiedStackNbt(nbt);
        nbt.remove("Items");
    }
}
