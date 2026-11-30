package dev.riversandroots.fishery;

import java.util.LinkedHashMap;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;

/** A missing unloaded entity is never mistaken for a dead one and respawned with a second inventory. */
final class FisheryCrewState extends PersistentState {
    private static final Type<FisheryCrewState> TYPE = new Type<>(FisheryCrewState::new, FisheryCrewState::read, null);
    private static final int LIMIT = 16_384;
    private final LinkedHashMap<UUID, Long> destroyed = new LinkedHashMap<>();

    static FisheryCrewState get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, "riversandroots_fishery_crew");
    }

    void destroyed(UUID id, long time) {
        destroyed.putIfAbsent(id, time);
        while (destroyed.size() > LIMIT)
            destroyed.remove(destroyed.keySet().iterator().next());
        markDirty();
    }

    long destroyedAt(UUID id) {
        return destroyed.getOrDefault(id, Long.MIN_VALUE);
    }

    void forget(UUID id) {
        if (destroyed.remove(id) != null) markDirty();
    }

    private static FisheryCrewState read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        FisheryCrewState state = new FisheryCrewState();
        NbtList entries = nbt.getList("Destroyed", NbtElement.COMPOUND_TYPE);
        for (int i = Math.max(0, entries.size() - LIMIT); i < entries.size(); i++) {
            NbtCompound entry = entries.getCompound(i);
            if (entry.containsUuid("Id")) state.destroyed.put(entry.getUuid("Id"), entry.getLong("At"));
        }
        return state;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        NbtList entries = new NbtList();
        destroyed.forEach((id, at) -> {
            NbtCompound entry = new NbtCompound();
            entry.putUuid("Id", id);
            entry.putLong("At", at);
            entries.add(entry);
        });
        nbt.put("Destroyed", entries);
        return nbt;
    }
}
