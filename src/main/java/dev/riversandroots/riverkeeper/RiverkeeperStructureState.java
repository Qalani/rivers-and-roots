package dev.riversandroots.riverkeeper;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Direction;
import net.minecraft.world.PersistentState;

/** Durable one-item teardown requests when the owning chunk is temporarily absent. */
final class RiverkeeperStructureState extends PersistentState {
    private static final Type<RiverkeeperStructureState> TYPE =
            new Type<>(RiverkeeperStructureState::new, RiverkeeperStructureState::readNbt, null);

    record Dismantle(String block, Direction facing, boolean drop) {}

    final Map<Long, Dismantle> pending = new LinkedHashMap<>();

    static RiverkeeperStructureState get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, "riversandroots_riverkeeper_structures");
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        NbtList requests = new NbtList();
        pending.forEach((core, request) -> {
            NbtCompound entry = new NbtCompound();
            entry.putLong("Core", core);
            entry.putString("Block", request.block());
            entry.putString("Facing", request.facing().getName());
            entry.putBoolean("Drop", request.drop());
            requests.add(entry);
        });
        nbt.put("Dismantles", requests);
        return nbt;
    }

    static RiverkeeperStructureState readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        RiverkeeperStructureState result = new RiverkeeperStructureState();
        for (NbtElement value : nbt.getList("Dismantles", NbtElement.COMPOUND_TYPE)) {
            NbtCompound entry = (NbtCompound) value;
            Direction facing = Direction.byName(entry.getString("Facing"));
            String block = entry.getString("Block");
            if (entry.contains("Core", NbtElement.LONG_TYPE)
                    && facing != null
                    && facing.getAxis().isHorizontal()
                    && (block.equals("riverkeeper_footbridge") || block.equals("riverkeeper_viewing_hide")))
                result.pending.put(entry.getLong("Core"), new Dismantle(block, facing, entry.getBoolean("Drop")));
        }
        return result;
    }
}
