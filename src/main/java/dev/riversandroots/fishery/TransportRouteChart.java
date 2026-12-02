package dev.riversandroots.fishery;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * The open water beside a delivery route, recorded when its voyage is planned: one byte per route cell, one bit
 * for each of the eight surrounding cells. A smooth curve may only swing its hull into water recorded here, so the
 * voyage keeps the same line after a reload or while it crosses unloaded terrain.
 */
public final class TransportRouteChart {
    /** Neighbour offsets, bit 0 first. */
    static final int[] DX = {-1, 0, 1, -1, 1, -1, 0, 1}, DZ = {-1, -1, -1, 0, 0, 1, 1, 1};

    private final byte[] neighbours;

    private TransportRouteChart(byte[] neighbours) {
        this.neighbours = neighbours;
    }

    /** Records which neighbours of every route cell are navigable; each distinct cell is checked once. */
    public static TransportRouteChart survey(List<BlockPos> route, Predicate<BlockPos> water) {
        byte[] masks = new byte[route.size()];
        HashMap<Long, Boolean> known = new HashMap<>();
        for (BlockPos cell : route) known.put(cell.asLong(), true);
        for (int i = 0; i < route.size(); i++) {
            BlockPos cell = route.get(i);
            int mask = 0;
            for (int k = 0; k < 8; k++) {
                BlockPos next = cell.add(DX[k], 0, DZ[k]);
                if (known.computeIfAbsent(next.asLong(), unused -> water.test(next))) mask |= 1 << k;
            }
            masks[i] = (byte) mask;
        }
        return new TransportRouteChart(masks);
    }

    /** Restores saved data; anything that does not match the route is ignored rather than trusted. */
    @Nullable
    public static TransportRouteChart fromBytes(byte[] data, int routeSize) {
        return data == null || routeSize < 2 || data.length != routeSize ? null : new TransportRouteChart(data.clone());
    }

    public byte[] toBytes() {
        return neighbours.clone();
    }

    public int size() {
        return neighbours.length;
    }

    boolean neighbour(int cell, int bit) {
        return (neighbours[cell] >> bit & 1) != 0;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TransportRouteChart chart && Arrays.equals(neighbours, chart.neighbours);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(neighbours);
    }
}
