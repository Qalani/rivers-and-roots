package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;

/**
 * Up to {@link #SLOTS} sample items for one delivery direction. No samples means any cargo.
 *
 * <p>A plain sample (an item with its default components) accepts every stack of that item, so a fresh
 * iron pickaxe also matches worn ones. A sample with its own components, such as a custom name or
 * enchantments, only accepts stacks with exactly those components.
 */
public final class CargoFilter {
    public static final int SLOTS = 6;
    public static final CargoFilter ANY = new CargoFilter(List.of());

    private final List<ItemStack> samples;

    private CargoFilter(List<ItemStack> samples) {
        this.samples = samples;
    }

    public static CargoFilter of(ItemStack... stacks) {
        return ANY.withSamples(List.of(stacks));
    }

    private CargoFilter withSamples(List<ItemStack> stacks) {
        List<ItemStack> kept = new ArrayList<>();
        for (ItemStack stack : stacks)
            if (!stack.isEmpty() && kept.size() < SLOTS && kept.stream().noneMatch(s -> same(s, stack)))
                kept.add(stack.copyWithCount(1));
        return kept.isEmpty() ? ANY : new CargoFilter(List.copyOf(kept));
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return ItemStack.areItemsAndComponentsEqual(a, b);
    }

    public boolean any() {
        return samples.isEmpty();
    }

    public int size() {
        return samples.size();
    }

    /** The sample in a display slot, or empty. Samples are packed to the front. */
    public ItemStack sample(int slot) {
        return slot >= 0 && slot < samples.size() ? samples.get(slot).copy() : ItemStack.EMPTY;
    }

    public ItemStack first() {
        return sample(0);
    }

    public boolean matches(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (samples.isEmpty()) return true;
        for (ItemStack sample : samples)
            if (sample.getComponentChanges().isEmpty()
                    ? stack.isOf(sample.getItem())
                    : ItemStack.areItemsAndComponentsEqual(stack, sample)) return true;
        return false;
    }

    /** Puts a sample in a display slot; an empty stack removes that slot's sample. */
    public CargoFilter withSlot(int slot, ItemStack stack) {
        if (slot < 0 || slot >= SLOTS) return this;
        List<ItemStack> next = new ArrayList<>(samples);
        if (stack.isEmpty()) {
            if (slot < next.size()) next.remove(slot);
        } else if (next.stream().noneMatch(s -> same(s, stack))) {
            if (slot < next.size()) next.set(slot, stack.copyWithCount(1));
            else next.add(stack.copyWithCount(1));
        }
        return withSamples(next);
    }

    /** Adds a sample after the existing ones, if there is room and it is not already listed. */
    public CargoFilter with(ItemStack stack) {
        List<ItemStack> next = new ArrayList<>(samples);
        next.add(stack);
        return withSamples(next);
    }

    public String describe() {
        if (samples.isEmpty()) return "Any cargo";
        StringBuilder text = new StringBuilder();
        for (ItemStack sample : samples) {
            if (!text.isEmpty()) text.append(", ");
            text.append(sample.getName().getString());
        }
        return text.toString();
    }

    public CargoFilter copy() {
        return withSamples(samples);
    }

    public NbtList write(RegistryWrapper.WrapperLookup lookup) {
        NbtList list = new NbtList();
        for (ItemStack sample : samples) list.add(sample.encode(lookup));
        return list;
    }

    /** Reads the list form, falling back to the single-sample tag saved before 1.30. */
    public static CargoFilter read(
            NbtCompound nbt, String listKey, String legacyKey, RegistryWrapper.WrapperLookup lookup) {
        List<ItemStack> stacks = new ArrayList<>();
        if (nbt.contains(listKey, NbtElement.LIST_TYPE)) {
            NbtList list = nbt.getList(listKey, NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < list.size(); i++)
                ItemStack.fromNbt(lookup, list.getCompound(i)).ifPresent(stacks::add);
        } else if (nbt.contains(legacyKey, NbtElement.COMPOUND_TYPE))
            ItemStack.fromNbt(lookup, nbt.getCompound(legacyKey)).ifPresent(stacks::add);
        return ANY.withSamples(stacks);
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof CargoFilter filter) || filter.samples.size() != samples.size()) return false;
        for (int i = 0; i < samples.size(); i++) if (!same(samples.get(i), filter.samples.get(i))) return false;
        return true;
    }

    @Override
    public int hashCode() {
        return samples.size();
    }
}
