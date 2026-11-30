package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;

/** A finite, component-aware pickup allowance; the items remain in real inventories. */
final class DeliveryCargoBatch {
    private static final int MAX_KINDS = 54, MAX_ITEMS = 54 * 99;

    private static final class Entry {
        final ItemStack item;
        int remaining;

        Entry(ItemStack item, int remaining) {
            this.item = item.copyWithCount(1);
            this.remaining = remaining;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    void add(ItemStack item, int count) {
        if (item.isEmpty() || count <= 0) return;
        for (Entry entry : entries)
            if (ItemStack.areItemsAndComponentsEqual(entry.item, item)) {
                entry.remaining = Math.min(MAX_ITEMS, entry.remaining + count);
                return;
            }
        if (entries.size() < MAX_KINDS) entries.add(new Entry(item, Math.min(MAX_ITEMS, count)));
    }

    int remaining(ItemStack item) {
        for (Entry entry : entries) if (ItemStack.areItemsAndComponentsEqual(entry.item, item)) return entry.remaining;
        return 0;
    }

    void taken(ItemStack item, int count) {
        for (Entry entry : entries)
            if (ItemStack.areItemsAndComponentsEqual(entry.item, item)) {
                entry.remaining = Math.max(0, entry.remaining - count);
                return;
            }
    }

    NbtList write(RegistryWrapper.WrapperLookup lookup) {
        NbtList list = new NbtList();
        for (Entry entry : entries)
            if (entry.remaining > 0) {
                NbtCompound n = new NbtCompound();
                n.put("Item", entry.item.encode(lookup));
                n.putInt("Remaining", entry.remaining);
                list.add(n);
            }
        return list;
    }

    static DeliveryCargoBatch read(NbtList list, RegistryWrapper.WrapperLookup lookup) {
        DeliveryCargoBatch batch = new DeliveryCargoBatch();
        for (int i = 0; i < Math.min(MAX_KINDS, list.size()); i++) {
            var n = list.getCompound(i);
            if (n.contains("Item", NbtElement.COMPOUND_TYPE))
                batch.add(
                        ItemStack.fromNbt(lookup, n.getCompound("Item")).orElse(ItemStack.EMPTY),
                        Math.clamp(n.getInt("Remaining"), 0, MAX_ITEMS));
        }
        return batch;
    }
}
