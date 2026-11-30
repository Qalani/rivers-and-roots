package dev.riversandroots.watershed;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.world.PersistentState;

/** Dimension-local, bounded cache. Eviction is harmless: revisiting a chunk reassesses it. */
final class WatershedPersistentState extends PersistentState {
    static final Type<WatershedPersistentState> TYPE =
            new Type<>(WatershedPersistentState::new, WatershedPersistentState::readNbt, null);

    private static final int SCHEMA_VERSION = 1;
    private static final int HARD_LIMIT = 32768;
    private final LinkedHashMap<Long, HabitatSnapshot> chunks = new LinkedHashMap<>();

    HabitatSnapshot get(long chunk) {
        return chunks.getOrDefault(chunk, HabitatSnapshot.unknown());
    }

    void put(long chunk, HabitatSnapshot snapshot, int limit) {
        chunks.remove(chunk);
        chunks.put(chunk, snapshot);
        while (chunks.size() > Math.min(limit, HARD_LIMIT)) {
            chunks.remove(chunks.keySet().iterator().next());
        }
        markDirty();
    }

    private static WatershedPersistentState readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        WatershedPersistentState data = new WatershedPersistentState();
        if (nbt.getInt("Schema") != SCHEMA_VERSION) return data;
        NbtList records = nbt.getList("Chunks", NbtElement.COMPOUND_TYPE);
        // Bound work even if a save has been edited to contain an enormous list.
        for (int i = Math.max(0, records.size() - HARD_LIMIT); i < records.size(); i++) {
            NbtCompound record = records.getCompound(i);
            int ordinal = record.getInt("State");
            if (ordinal < 0 || ordinal >= WatershedState.values().length) continue;
            double score = record.getDouble("Score");
            double coverage = record.getDouble("Coverage");
            if (!Double.isFinite(score) || !Double.isFinite(coverage)) continue;
            HabitatSnapshot snapshot = new HabitatSnapshot(
                    WatershedState.values()[ordinal],
                    true,
                    record.getBoolean("Applicable"),
                    Math.clamp(score, 0.0, 1.0),
                    Math.max(0, record.getInt("Columns")),
                    Math.max(0, record.getInt("Water")),
                    Math.max(0, record.getInt("Open")),
                    Math.max(0, record.getInt("Vegetation")),
                    Math.max(0, record.getInt("Barriers")),
                    Math.clamp(coverage, 0.0, 1.0),
                    record.getLong("AssessedAt"),
                    record.contains("Representative") ? record.getLong("Representative") : Long.MIN_VALUE);
            data.chunks.put(record.getLong("Chunk"), snapshot);
        }
        return data;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registries) {
        nbt.putInt("Schema", SCHEMA_VERSION);
        NbtList records = new NbtList();
        for (Map.Entry<Long, HabitatSnapshot> entry : chunks.entrySet()) {
            HabitatSnapshot snapshot = entry.getValue();
            NbtCompound record = new NbtCompound();
            record.putLong("Chunk", entry.getKey());
            record.putInt("State", snapshot.state().ordinal());
            record.putBoolean("Applicable", snapshot.applicable());
            record.putDouble("Score", snapshot.score());
            record.putInt("Columns", snapshot.sampledColumns());
            record.putInt("Water", snapshot.waterSamples());
            record.putInt("Open", snapshot.openWaterSamples());
            record.putInt("Vegetation", snapshot.vegetationSamples());
            record.putInt("Barriers", snapshot.barrierSamples());
            record.putDouble("Coverage", snapshot.coverage());
            record.putLong("AssessedAt", snapshot.assessedAt());
            record.putLong("Representative", snapshot.representativeWater());
            records.add(record);
        }
        nbt.put("Chunks", records);
        return nbt;
    }
}
