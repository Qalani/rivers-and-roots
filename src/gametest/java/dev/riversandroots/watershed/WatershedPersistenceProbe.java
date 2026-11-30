package dev.riversandroots.watershed;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/** Same-package test bridge; production persistence stays encapsulated. */
public final class WatershedPersistenceProbe {
    private WatershedPersistenceProbe() {}

    /** Supply a completed scan to test consumers independently of sampling time. */
    public static void seedSnapshot(
            net.minecraft.server.world.ServerWorld world, BlockPos pos, HabitatSnapshot snapshot) {
        world.getPersistentStateManager()
                .getOrCreate(WatershedPersistentState.TYPE, "riversandroots_watersheds")
                .put(
                        new ChunkPos(pos).toLong(),
                        snapshot,
                        WatershedManager.settings().maxSavedChunks());
    }

    public static void verifyRoundTrip(TestContext context) {
        var registries = context.getWorld().getRegistryManager();
        WatershedPersistentState original = new WatershedPersistentState();
        long thrivingChunk = ChunkPos.toLong(-17, 25);
        long sparseChunk = ChunkPos.toLong(48, -22);
        HabitatSnapshot thriving = new HabitatSnapshot(
                WatershedState.THRIVING,
                true,
                true,
                0.825,
                512,
                128,
                96,
                120,
                0,
                1.0,
                12345L,
                BlockPos.asLong(-264, 63, 408));
        HabitatSnapshot sparse = new HabitatSnapshot(
                WatershedState.SPARSE,
                true,
                true,
                0.15,
                384,
                64,
                32,
                4,
                72,
                0.75,
                12600L,
                BlockPos.asLong(776, 92, -344));
        original.put(thrivingChunk, thriving, 64);
        original.put(sparseChunk, sparse, 64);
        context.assertTrue(original.isDirty(), "Changing habitat metadata must mark it for saving");

        try {
            NbtCompound encoded = original.writeNbt(new NbtCompound(), registries);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            NbtIo.writeCompressed(encoded, bytes);
            NbtCompound decoded =
                    NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()), NbtSizeTracker.of(1_048_576));
            WatershedPersistentState restored =
                    WatershedPersistentState.TYPE.deserializer().apply(decoded, registries);
            context.assertTrue(
                    restored.get(thrivingChunk).equals(thriving),
                    "Thriving state, negative chunk coordinates, sample counts, timestamps and water position must round-trip");
            context.assertTrue(
                    restored.get(sparseChunk).equals(sparse),
                    "Sparse state and partial coverage must survive compressed save/load");
            context.assertTrue(
                    !restored.get(ChunkPos.toLong(999, 999)).assessed(),
                    "Absent chunks must remain unassessed rather than inheriting another chunk's state");

            // Forward/incompatible schemas must be safely reassessed, not read
            // as an arbitrary condition that changes fishing or spawn behaviour.
            decoded.putInt("Schema", 999);
            WatershedPersistentState future =
                    WatershedPersistentState.TYPE.deserializer().apply(decoded, registries);
            context.assertTrue(
                    !future.get(thrivingChunk).assessed(),
                    "An unknown persistence schema must fall back to a fresh neutral assessment");
        } catch (IOException failure) {
            throw new IllegalStateException("Compressed habitat save/load failed", failure);
        }
    }
}
