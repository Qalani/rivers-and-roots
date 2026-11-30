package dev.riversandroots.ecology;

import dev.riversandroots.util.Columns;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable, bounded, thread-safe chunk-centred field read by terrain mesh workers. */
public final class RiverHealthField {
    public static final int MAX_PATCHES = 25;
    public static final RiverHealthField EMPTY = new RiverHealthField(java.util.List.of());

    public record Patch(int chunkX, int chunkZ, int surfaceY, double score) {
        public Patch {
            score = RiverWildlifePolicy.quality(score);
        }
    }

    private final Map<Long, Patch> patches;

    public RiverHealthField(Collection<Patch> source) {
        if (source.size() > MAX_PATCHES)
            throw new IllegalArgumentException("A visual field contains at most 25 chunks");
        Map<Long, Patch> copy = new LinkedHashMap<>();
        for (Patch p : source) copy.put(key(p.chunkX, p.chunkZ), p);
        patches = Map.copyOf(copy);
    }

    public Map<Long, Patch> patches() {
        return patches;
    }

    public Patch patch(int chunkX, int chunkZ) {
        return patches.get(key(chunkX, chunkZ));
    }

    public boolean isEmpty() {
        return patches.isEmpty();
    }

    /** Four chunk centres blend through boundaries; missing evidence blends back to the biome. */
    public int waterColor(double x, int y, double z, int biomeColor) {
        double gx = (x - 8) / 16.0, gz = (z - 8) / 16.0;
        int cx = (int) Math.floor(gx), cz = (int) Math.floor(gz);
        double fx = gx - cx, fz = gz - cz, red = 0, green = 0, blue = 0;
        for (int dz = 0; dz <= 1; dz++)
            for (int dx = 0; dx <= 1; dx++) {
                double weight = (dx == 0 ? 1 - fx : fx) * (dz == 0 ? 1 - fz : fz);
                Patch p = patch(cx + dx, cz + dz);
                int color = p != null && y <= p.surfaceY + 3 && y >= p.surfaceY - 12
                        ? RiverHealthAppearance.waterColor(biomeColor, p.score)
                        : biomeColor;
                red += (color >> 16 & 255) * weight;
                green += (color >> 8 & 255) * weight;
                blue += (color & 255) * weight;
            }
        return (int) Math.round(red) << 16 | (int) Math.round(green) << 8 | (int) Math.round(blue);
    }

    public static long key(int x, int z) {
        return Columns.column(x, z);
    }
}
