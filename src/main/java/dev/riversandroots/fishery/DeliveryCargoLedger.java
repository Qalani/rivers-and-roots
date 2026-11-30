package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import org.jetbrains.annotations.Nullable;

/**
 * Provenance of real items still in each storage slot. This is a bounded inventory
 * annotation, never additional cargo. It prevents a route immediately exporting
 * its own delivered goods back to their sending landing.
 */
final class DeliveryCargoLedger {
    private final List<ItemStack> observed;
    private final List<LinkedHashMap<UUID, Integer>> received;

    @Nullable
    private UUID protectedOrigin;

    DeliveryCargoLedger(int slots) {
        observed = new ArrayList<>(slots);
        received = new ArrayList<>(slots);
        for (int i = 0; i < slots; i++) {
            observed.add(ItemStack.EMPTY);
            received.add(new LinkedHashMap<>());
        }
    }

    void protect(@Nullable UUID origin) {
        protectedOrigin = origin;
    }

    void clearSlot(int slot) {
        if (slot >= 0 && slot < received.size()) {
            received.get(slot).clear();
            observed.set(slot, ItemStack.EMPTY);
        }
    }

    void clear() {
        for (int i = 0; i < received.size(); i++) clearSlot(i);
    }

    void reconcile(Inventory inventory) {
        for (int i = 0; i < received.size(); i++) reconcile(i, inventory.getStack(i));
    }

    private void reconcile(int slot, ItemStack current) {
        ItemStack before = observed.get(slot);
        var origins = received.get(slot);
        if (current.isEmpty() || before.isEmpty() || !ItemStack.areItemsAndComponentsEqual(before, current))
            origins.clear();
        else if (current.getCount() < before.getCount()) {
            int removed = before.getCount() - current.getCount();
            int fresh = Math.max(
                    0,
                    before.getCount()
                            - origins.values().stream()
                                    .mapToInt(Integer::intValue)
                                    .sum());
            // An automatic export may remove other origins and fresh stock, but
            // leaves the recipient's own delivered portions behind.
            for (var iterator = origins.entrySet().iterator(); iterator.hasNext() && removed > 0; ) {
                var entry = iterator.next();
                if (entry.getKey().equals(protectedOrigin)) continue;
                int taken = Math.min(removed, entry.getValue());
                removed -= taken;
                if (taken == entry.getValue()) iterator.remove();
                else entry.setValue(entry.getValue() - taken);
            }
            removed = Math.max(0, removed - fresh);
            if (removed > 0 && protectedOrigin != null && origins.containsKey(protectedOrigin)) {
                int left = Math.max(0, origins.get(protectedOrigin) - removed);
                if (left == 0) origins.remove(protectedOrigin);
                else origins.put(protectedOrigin, left);
            }
        }
        if (!ItemStack.areEqual(before, current)) observed.set(slot, current.copy());
    }

    int eligible(Inventory inventory, int slot, @Nullable UUID recipient) {
        reconcile(slot, inventory.getStack(slot));
        return Math.max(
                0,
                inventory.getStack(slot).getCount()
                        - (recipient == null ? 0 : received.get(slot).getOrDefault(recipient, 0)));
    }

    Map<UUID, Integer> origins(Inventory inventory, int slot) {
        reconcile(slot, inventory.getStack(slot));
        return new LinkedHashMap<>(received.get(slot));
    }

    void received(Inventory inventory, int slot, @Nullable UUID origin, int count) {
        reconcile(slot, inventory.getStack(slot));
        if (origin == null || count <= 0 || inventory.getStack(slot).isEmpty()) return;
        var origins = received.get(slot);
        int annotated = origins.values().stream().mapToInt(Integer::intValue).sum();
        int added = Math.min(count, Math.max(0, inventory.getStack(slot).getCount() - annotated));
        if (added > 0) origins.merge(origin, added, Integer::sum);
    }

    NbtList write(Inventory inventory, RegistryWrapper.WrapperLookup lookup) {
        reconcile(inventory);
        NbtList rows = new NbtList();
        for (int slot = 0; slot < received.size(); slot++)
            if (!received.get(slot).isEmpty() && !inventory.getStack(slot).isEmpty()) {
                NbtCompound row = new NbtCompound();
                row.putInt("Slot", slot);
                row.put("Item", inventory.getStack(slot).copyWithCount(1).encode(lookup));
                NbtList origins = new NbtList();
                for (var entry : received.get(slot).entrySet()) {
                    NbtCompound origin = new NbtCompound();
                    origin.putUuid("Generation", entry.getKey());
                    origin.putInt("Count", entry.getValue());
                    origins.add(origin);
                }
                row.put("Origins", origins);
                rows.add(row);
            }
        return rows;
    }

    void read(NbtList rows, Inventory inventory, RegistryWrapper.WrapperLookup lookup) {
        clear();
        for (int slot = 0; slot < received.size(); slot++)
            observed.set(slot, inventory.getStack(slot).copy());
        BitSet seen = new BitSet(received.size());
        for (int i = 0; i < Math.min(rows.size(), received.size()); i++) {
            var row = rows.getCompound(i);
            int slot = row.getInt("Slot");
            if (slot < 0 || slot >= received.size() || seen.get(slot)) continue;
            seen.set(slot);
            ItemStack item = ItemStack.fromNbt(lookup, row.getCompound("Item")).orElse(ItemStack.EMPTY);
            ItemStack current = inventory.getStack(slot);
            if (item.isEmpty() || current.isEmpty() || !ItemStack.areItemsAndComponentsEqual(item, current)) continue;
            NbtList origins = row.getList("Origins", NbtElement.COMPOUND_TYPE);
            int remaining = current.getCount();
            for (int n = 0; n < Math.min(origins.size(), 99) && remaining > 0; n++) {
                var origin = origins.getCompound(n);
                if (!origin.containsUuid("Generation")) continue;
                int amount = Math.clamp(origin.getInt("Count"), 0, remaining);
                if (amount > 0) {
                    received.get(slot).merge(origin.getUuid("Generation"), amount, Integer::sum);
                    remaining -= amount;
                }
            }
        }
    }
}
