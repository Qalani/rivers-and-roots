package dev.riversandroots.beaver.engineering;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/** Bounded, deterministic representatives of the whole observed reach, independent of scan order. */
final class BeaverSiteCandidates {
    static final int MAX_REPRESENTATIVES = 2048, MIN_SPACING = 4;

    private record Choice(long cell, BlockPos pos, boolean wooded, int readiness) {}

    private static final Comparator<Choice> RETENTION = Comparator.comparingInt(Choice::readiness)
            .thenComparingInt(c -> c.wooded ? 0 : 1)
            .thenComparing((a, b) -> Long.compareUnsigned(mix(a.cell), mix(b.cell)))
            .thenComparingLong(c -> c.cell);
    private final BlockPos seed;
    private final Map<Long, Choice> cells = new HashMap<>();
    private final TreeSet<Choice> retained = new TreeSet<>(RETENTION);

    BeaverSiteCandidates(BlockPos seed) {
        this.seed = seed.toImmutable();
    }

    void offer(BlockPos pos, boolean wooded, boolean loaded) {
        offer(pos, wooded, loaded, loaded);
    }

    void offer(BlockPos pos, boolean wooded, boolean loaded, boolean basinReady) {
        long cell = ChunkPos.toLong(Math.floorDiv(pos.getX(), 2), Math.floorDiv(pos.getZ(), 2));
        Choice choice = new Choice(cell, pos.toImmutable(), wooded, loaded ? (basinReady ? 0 : 1) : 2),
                old = cells.get(cell);
        if (old != null) {
            int quality = Integer.compare(choice.readiness, old.readiness);
            if (quality == 0) quality = Boolean.compare(old.wooded, wooded);
            if (quality == 0) quality = Long.compareUnsigned(mix(pos.asLong()), mix(old.pos.asLong()));
            if (quality >= 0) return;
            retained.remove(old);
            cells.put(cell, choice);
            retained.add(choice);
            return;
        }
        if (retained.size() == MAX_REPRESENTATIVES) {
            Choice worst = retained.last();
            if (RETENTION.compare(choice, worst) >= 0) return;
            retained.remove(worst);
            cells.remove(worst.cell);
        }
        cells.put(cell, choice);
        retained.add(choice);
    }

    int size() {
        return retained.size();
    }

    List<BlockPos> select(int maximum) {
        if (maximum <= 0 || retained.isEmpty()) return List.of();
        List<Choice> remaining = new ArrayList<>(retained), selected = new ArrayList<>();
        remaining.sort(Comparator.comparingInt(Choice::readiness)
                .thenComparingInt(c -> c.wooded ? 0 : 1)
                .thenComparingLong(c -> horizontal(c.pos, seed))
                .thenComparingLong(c -> c.pos.asLong()));
        selected.add(remaining.removeFirst());
        while (!remaining.isEmpty() && selected.size() < maximum) {
            Choice best = null;
            long bestDistance = -1;
            for (Choice choice : remaining) {
                long distance = Long.MAX_VALUE;
                for (Choice prior : selected) distance = Math.min(distance, horizontal(prior.pos, choice.pos));
                if (distance < MIN_SPACING * MIN_SPACING) continue;
                long score = distance + (choice.wooded ? 16 : 0);
                // A far unloaded edge can never displace an assessable loaded alternative.
                if (best == null
                        || choice.readiness < best.readiness
                        || choice.readiness == best.readiness
                                && (score > bestDistance
                                        || score == bestDistance
                                                && Long.compareUnsigned(mix(choice.cell), mix(best.cell)) < 0)) {
                    best = choice;
                    bestDistance = score;
                }
            }
            if (best == null) break;
            selected.add(best);
            remaining.remove(best);
        }
        return selected.stream().map(Choice::pos).toList();
    }

    private static long horizontal(BlockPos a, BlockPos b) {
        long x = (long) a.getX() - b.getX(), z = (long) a.getZ() - b.getZ();
        return x * x + z * z;
    }

    private static long mix(long value) {
        value ^= value >>> 33;
        value *= 0xff51afd7ed558ccdL;
        value ^= value >>> 33;
        value *= 0xc4ceb9fe1a85ec53L;
        return value ^ (value >>> 33);
    }
}
