package dev.riversandroots.client;

import dev.riversandroots.ecology.RiverHealthField;
import dev.riversandroots.ecology.RiverWaterSurface;
import dev.riversandroots.network.HabitatVisualPayload;
import dev.riversandroots.network.RiverHealthPayload;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;
import net.minecraft.world.chunk.ChunkStatus;
import org.joml.Vector3f;

/** Assessed freshwater colour and nearby activity. Immutable fields are safe on terrain mesh workers. */
public final class HabitatVisualEffects {
    private static final DustParticleEffect ALGAE = new DustParticleEffect(new Vector3f(.39F, .47F, .19F), .65F);
    private static final DustParticleEffect SILT = new DustParticleEffect(new Vector3f(.48F, .39F, .26F), .52F);
    private static volatile ClientWorld sourceWorld;
    private static volatile RiverHealthField field = RiverHealthField.EMPTY;
    private static final Map<Long, Rebuild> REBUILDS = new LinkedHashMap<>();
    private static long receivedAt;

    private record Rebuild(int x, int z, int minY, int maxY) {}

    private HabitatVisualEffects() {}

    public static void accept(RiverHealthPayload payload, MinecraftClient client) {
        ClientWorld world = client.world;
        if (world == null || !world.getRegistryKey().getValue().equals(payload.dimension())) return;
        if (world != sourceWorld) clear();
        sourceWorld = world;
        var patches = new ArrayList<RiverHealthField.Patch>();
        for (var p : payload.patches())
            patches.add(new RiverHealthField.Patch(
                    p.surface().getX() >> 4,
                    p.surface().getZ() >> 4,
                    p.surface().getY(),
                    p.score()));
        replace(new RiverHealthField(patches));
        receivedAt = world.getTime();
    }

    /** Kept for the original packet's wire compatibility; current servers send the complete field. */
    public static void accept(HabitatVisualPayload payload, MinecraftClient client) {
        if (client.world == null) {
            clear();
            return;
        }
        accept(
                new RiverHealthPayload(
                        client.world.getRegistryKey().getValue(),
                        payload.surface(),
                        payload.state() == 3 ? List.of() : List.of(payload)),
                client);
    }

    public static void clear() {
        sourceWorld = null;
        field = RiverHealthField.EMPTY;
        REBUILDS.clear();
        receivedAt = 0;
    }

    private static void replace(RiverHealthField next) {
        RiverHealthField before = field;
        field = next;
        var changes = new LinkedHashMap<>(before.patches());
        changes.putAll(next.patches());
        for (var entry : changes.entrySet()) {
            var a = before.patches().get(entry.getKey());
            var b = next.patches().get(entry.getKey());
            if (a != null && b != null && a.surfaceY() == b.surfaceY() && Math.abs(a.score() - b.score()) < .005)
                continue;
            var p = entry.getValue();
            int low = Math.min(a == null ? p.surfaceY() : a.surfaceY(), b == null ? p.surfaceY() : b.surfaceY()) - 12;
            int high = Math.max(a == null ? p.surfaceY() : a.surfaceY(), b == null ? p.surfaceY() : b.surfaceY()) + 3;
            // The field blends through adjacent chunks, so their existing fluid meshes also need rebuilding.
            for (int dz = -1; dz <= 1; dz++)
                for (int dx = -1; dx <= 1; dx++) {
                    int x = p.chunkX() + dx, z = p.chunkZ() + dz;
                    long key = RiverHealthField.key(x, z);
                    Rebuild previous = REBUILDS.get(key);
                    REBUILDS.put(
                            key,
                            new Rebuild(
                                    x,
                                    z,
                                    previous == null ? low : Math.min(low, previous.minY),
                                    previous == null ? high : Math.max(high, previous.maxY)));
                }
        }
        while (REBUILDS.size() > 256)
            REBUILDS.remove(REBUILDS.keySet().iterator().next());
    }

    /** Used by vanilla's water-colour function and Fabric's default vanilla-water fluid renderer. */
    public static int waterColor(BlockRenderView view, BlockPos pos, int biomeColor) {
        ClientWorld world = sourceWorld;
        RiverHealthField current = field;
        if (world == null
                || current.isEmpty()
                || MinecraftClient.getInstance().world != world
                || view instanceof ClientWorld clientView && clientView != world) return biomeColor;
        int color = current.waterColor(pos.getX() + .5, pos.getY(), pos.getZ() + .5, biomeColor);
        if (color == biomeColor || !view.getFluidState(pos).isIn(FluidTags.WATER)) return biomeColor;
        var chunk = world.getChunkManager().getChunk(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL, false);
        BlockPos surface = RiverWaterSurface.exposedFreshwater(chunk, view, pos.getX(), pos.getZ());
        // Roofed/cave/ocean water keeps its biome tint; the geometry check cannot request any terrain.
        if (surface == null || pos.getY() > surface.getY() || pos.getY() < surface.getY() - 12) return biomeColor;
        return color;
    }

    public static void tick(MinecraftClient client) {
        ClientWorld world = client.world;
        if (world == null || world != sourceWorld) {
            clear();
            return;
        }
        if (!field.isEmpty() && (world.getTime() < receivedAt || world.getTime() - receivedAt > 300))
            replace(RiverHealthField.EMPTY);
        // Six coalesced, shallow chunk ranges per tick bound updates and expiry cleanup. No renderer reload.
        for (int count = 0; count < 6 && !REBUILDS.isEmpty(); count++) {
            var iterator = REBUILDS.entrySet().iterator();
            Rebuild r = iterator.next().getValue();
            iterator.remove();
            if (world.isChunkLoaded(r.x, r.z))
                client.worldRenderer.scheduleBlockRenders(
                        r.x << 4, r.minY, r.z << 4, (r.x << 4) + 15, r.maxY, (r.z << 4) + 15);
        }
        if (client.player == null || field.isEmpty() || world.getTime() % 5 != 0) return;
        int emitted = 0;
        for (int attempt = 0; attempt < 12 && emitted < 6; attempt++) {
            int x = client.player.getBlockX() + world.random.nextInt(49) - 24;
            int z = client.player.getBlockZ() + world.random.nextInt(49) - 24;
            var patch = field.patch(x >> 4, z >> 4);
            if (patch == null) continue;
            var chunk = world.getChunkManager().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
            BlockPos water = RiverWaterSurface.exposedFreshwater(chunk, world, x, z);
            if (water == null
                    || Math.abs(water.getY() - patch.surfaceY()) > 3
                    || client.player.squaredDistanceTo(water.toCenterPos()) > 28 * 28) continue;
            double px = x + .15 + world.random.nextDouble() * .7;
            double py = water.getY() + world.getFluidState(water).getHeight(world, water);
            double pz = z + .15 + world.random.nextDouble() * .7;
            double quality = patch.score();
            if (quality < .45) {
                if (world.random.nextDouble() > .35 + (.45 - quality)) continue;
                world.addParticle(SILT, px, py - .15, pz, .001, .001, 0);
                emitted++;
                if (emitted < 6 && world.random.nextDouble() > quality * 1.5) {
                    world.addParticle(ALGAE, px + .12, py + .015, pz - .08, .001, 0, -.001);
                    emitted++;
                }
            } else {
                if (world.random.nextDouble() > quality * .75) continue;
                world.addParticle(ParticleTypes.BUBBLE_POP, px, py + .01, pz, 0, .002, 0);
                emitted++;
                if (quality >= .70 && emitted < 6) {
                    world.addParticle(ParticleTypes.UNDERWATER, px, py - .18, pz, .001, .002, 0);
                    emitted++;
                    long day = Math.floorMod(world.getTimeOfDay(), 24000L);
                    if (emitted < 6 && day < 12500 && !world.isRaining() && nextToBank(world, water)) {
                        world.addParticle(
                                ParticleTypes.GLOW,
                                px,
                                py + .35 + world.random.nextDouble() * .45,
                                pz,
                                (world.random.nextDouble() - .5) * .025,
                                .004,
                                (world.random.nextDouble() - .5) * .025);
                        emitted++;
                    }
                }
            }
        }
    }

    private static boolean nextToBank(ClientWorld world, BlockPos water) {
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos neighbour = water.offset(direction);
            if (world.isChunkLoaded(neighbour.getX() >> 4, neighbour.getZ() >> 4)
                    && !world.getFluidState(neighbour).isIn(FluidTags.WATER)
                    && !world.getBlockState(neighbour).isAir()) return true;
        }
        return false;
    }
}
