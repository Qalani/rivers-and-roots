package dev.riversandroots.ecology;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.network.HabitatVisualPayload;
import dev.riversandroots.network.RiverHealthPayload;
import dev.riversandroots.watershed.WatershedManager;
import dev.riversandroots.watershed.WatershedState;
import java.util.ArrayList;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Reuses the journal's four-player round-robin, once-per-five-seconds poll; all reads are cached. */
public final class RiverHealthSync {
    private RiverHealthSync() {}

    public static void sendNearby(ServerPlayerEntity player) {
        if (ServerPlayNetworking.canSend(player, RiverHealthPayload.ID))
            ServerPlayNetworking.send(player, snapshot(player.getServerWorld(), player.getBlockPos()));
    }

    public static RiverHealthPayload snapshot(ServerWorld world, BlockPos origin) {
        var patches = new ArrayList<HabitatVisualPayload>();
        if (RiversAndRoots.CONFIG.habitatParticlesEnabled) {
            // Centre first, then two rings. Each inspect is O(1), coalesces work, and never scans synchronously.
            for (int ring = 0; ring <= 2; ring++)
                for (int z = -ring; z <= ring; z++)
                    for (int x = -ring; x <= ring; x++) {
                        if (Math.max(Math.abs(x), Math.abs(z)) != ring) continue;
                        int cx = (origin.getX() >> 4) + x, cz = (origin.getZ() >> 4) + z;
                        var chunk = world.getChunkManager().getWorldChunk(cx, cz);
                        if (chunk == null) continue;
                        var habitat = WatershedManager.inspect(
                                world, new BlockPos((cx << 4) + 8, origin.getY(), (cz << 4) + 8));
                        if (!habitat.assessed()
                                || !habitat.applicable()
                                || habitat.representativeWater() == Long.MIN_VALUE
                                || habitat.isStale(
                                        world.getTime(),
                                        WatershedManager.settings().rescanIntervalTicks() * 2)) continue;
                        BlockPos water = BlockPos.fromLong(habitat.representativeWater());
                        if ((water.getX() >> 4) != cx
                                || (water.getZ() >> 4) != cz
                                || !chunk.getFluidState(water).isIn(FluidTags.WATER)) continue;
                        var biome = chunk.getBiomeForNoiseGen(water.getX() >> 2, water.getY() >> 2, water.getZ() >> 2);
                        if (biome.isIn(BiomeTags.IS_OCEAN)
                                || biome.isIn(BiomeTags.IS_NETHER)
                                || biome.isIn(BiomeTags.IS_END)) continue;
                        int state = habitat.state() == WatershedState.THRIVING
                                ? 1
                                : habitat.state() == WatershedState.SPARSE ? 2 : 0;
                        patches.add(new HabitatVisualPayload(water, state, (float) habitat.score()));
                    }
        }
        return new RiverHealthPayload(world.getRegistryKey().getValue(), origin, patches);
    }
}
