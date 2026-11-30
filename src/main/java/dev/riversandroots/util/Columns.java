package dev.riversandroots.util;

import net.minecraft.util.math.BlockPos;

/**
 * Packs horizontal block columns into a single {@code long}: x in the high 32 bits, z in the low 32 bits. Every column
 * key in the mod uses this encoding, so keys can be shared between systems.
 */
public final class Columns {
    private Columns() {}

    public static long column(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    public static long column(BlockPos pos) {
        return column(pos.getX(), pos.getZ());
    }

    public static int columnX(long column) {
        return (int) (column >> 32);
    }

    public static int columnZ(long column) {
        return (int) column;
    }

    /** Squared horizontal distance, in longs so distant coordinates cannot overflow. */
    public static long horizontalSquared(BlockPos a, BlockPos b) {
        long dx = (long) a.getX() - b.getX(), dz = (long) a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }
}
