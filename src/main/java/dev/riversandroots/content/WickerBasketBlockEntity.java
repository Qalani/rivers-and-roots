package dev.riversandroots.content;

import net.minecraft.block.BlockState;
import net.minecraft.block.entity.LockableContainerBlockEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventories;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.screen.Generic3x3ContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.text.Text;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;

public final class WickerBasketBlockEntity extends LockableContainerBlockEntity {
    private DefaultedList<ItemStack> stacks = DefaultedList.ofSize(9, ItemStack.EMPTY);

    public WickerBasketBlockEntity(BlockPos pos, BlockState state) {
        super(WetlandContent.WICKER_BASKET_ENTITY, pos, state);
    }

    @Override
    public int size() {
        return 9;
    }

    @Override
    protected DefaultedList<ItemStack> getHeldStacks() {
        return stacks;
    }

    @Override
    protected void setHeldStacks(DefaultedList<ItemStack> stacks) {
        this.stacks = stacks;
    }

    @Override
    protected Text getContainerName() {
        return Text.translatable("container.riversandroots.wicker_basket");
    }

    @Override
    protected ScreenHandler createScreenHandler(int syncId, PlayerInventory inventory) {
        return new Generic3x3ContainerScreenHandler(syncId, inventory, this);
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        Inventories.writeNbt(nbt, stacks, lookup);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        stacks = DefaultedList.ofSize(size(), ItemStack.EMPTY);
        Inventories.readNbt(nbt, stacks, lookup);
    }
}
