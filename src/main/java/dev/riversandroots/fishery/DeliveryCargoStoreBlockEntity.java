package dev.riversandroots.fishery;

import java.util.Map;
import java.util.UUID;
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

/** A separate physical inventory; removing its block scatters only its own real stacks. */
public final class DeliveryCargoStoreBlockEntity extends LockableContainerBlockEntity implements SidedInventory {
    private static final int[] SLOTS = IntStream.range(0, 27).toArray();
    private DefaultedList<ItemStack> cargo = DefaultedList.ofSize(27, ItemStack.EMPTY);
    private final DeliveryCargoLedger cargoLedger = new DeliveryCargoLedger(27);

    public DeliveryCargoStoreBlockEntity(BlockPos pos, BlockState state) {
        super(DeliveryUpgrades.STORE_ENTITY, pos, state);
    }

    @Override
    public int size() {
        return 27;
    }

    @Override
    protected DefaultedList<ItemStack> getHeldStacks() {
        return cargo;
    }

    @Override
    protected void setHeldStacks(DefaultedList<ItemStack> stacks) {
        cargo = stacks;
    }

    @Override
    public ItemStack removeStack(int slot, int count) {
        ItemStack taken = Inventories.splitStack(cargo, slot, count);
        if (!taken.isEmpty()) markDirty();
        return taken;
    }

    @Override
    public ItemStack removeStack(int slot) {
        ItemStack taken = Inventories.removeStack(cargo, slot);
        if (!taken.isEmpty()) markDirty();
        return taken;
    }

    @Override
    public void setStack(int slot, ItemStack stack) {
        cargoLedger.clearSlot(slot);
        cargo.set(slot, stack);
        stack.capCount(getMaxCount(stack));
        markDirty();
    }

    @Override
    public void clear() {
        cargo.clear();
        cargoLedger.clear();
        markDirty();
    }

    @Override
    public void markDirty() {
        if (cargoLedger != null) cargoLedger.reconcile(this);
        super.markDirty();
    }

    int eligibleCargo(int slot, UUID recipient) {
        return cargoLedger.eligible(this, slot, recipient);
    }

    Map<UUID, Integer> cargoOrigins(int slot) {
        return cargoLedger.origins(this, slot);
    }

    ItemStack takeCargo(int slot, int amount, UUID recipient) {
        cargoLedger.protect(recipient);
        try {
            return removeStack(slot, amount);
        } finally {
            cargoLedger.protect(null);
        }
    }

    void receivedCargo(int slot, UUID origin, int amount) {
        cargoLedger.received(this, slot, origin, amount);
        markDirty();
    }

    @Override
    protected Text getContainerName() {
        return Text.translatable("block.riversandroots.delivery_cargo_store");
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
    public boolean canInsert(int slot, ItemStack stack, @Nullable Direction side) {
        return true;
    }

    @Override
    public boolean canExtract(int slot, ItemStack stack, Direction side) {
        return true;
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        Inventories.writeNbt(nbt, cargo, lookup);
        nbt.put("DeliveryCargoOrigins", cargoLedger.write(this, lookup));
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        cargo = DefaultedList.ofSize(27, ItemStack.EMPTY);
        Inventories.readNbt(nbt, cargo, lookup);
        cargoLedger.read(nbt.getList("DeliveryCargoOrigins", net.minecraft.nbt.NbtElement.COMPOUND_TYPE), this, lookup);
    }

    @Override
    public void removeFromCopiedStackNbt(NbtCompound nbt) {
        super.removeFromCopiedStackNbt(nbt);
        nbt.remove("Items");
        nbt.remove("DeliveryCargoOrigins");
    }
}
