package dev.riversandroots.beaver.engineering;

import dev.riversandroots.util.Columns;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.util.math.BlockPos;

/**
 * The actual colony outline and its enclosed dry islands, not its bounding rectangle.
 * Geometry work is integer-only and incrementally budgeted. No terrain or chunk is
 * read here. A restart can reconstruct an unfinished outline; finished columns and
 * the terrain-inspection cursor are saved by the colony.
 */
final class BeaverClearanceArea {
    static final int REVISION = 1, RADIUS = 52, MAX_COLUMNS = (RADIUS * 2 + 1) * (RADIUS * 2 + 1);
    private static final int MEMORY_STEPS_PER_BUDGET = 32;

    private BeaverClearanceArea() {}

    static long column(BlockPos p) {
        return key(p.getX(), p.getZ());
    }

    static long key(int x, int z) {
        return Columns.column(x, z);
    }

    static int x(long key) {
        return (int) (key >> 32);
    }

    static int z(long key) {
        return (int) key;
    }

    static boolean near(BeaverEngineeringState.Colony c, long key) {
        long dx = (long) x(key) - c.anchor.getX(), dz = (long) z(key) - c.anchor.getZ();
        return dx * dx + dz * dz <= RADIUS * (long) RADIUS;
    }

    static final class Pending {
        private final BeaverEngineeringState.Colony colony;
        private final List<Long> dam, boundary;
        private final Set<Long> seeds = new HashSet<>(), outside = new HashSet<>();
        private final ArrayDeque<Long> frontier = new ArrayDeque<>();
        private final List<Long> result = new ArrayList<>();
        private int stage,
                cursor,
                minX = Integer.MAX_VALUE,
                maxX = Integer.MIN_VALUE,
                minZ = Integer.MAX_VALUE,
                maxZ = Integer.MIN_VALUE;
        private int width, height;
        private boolean done, invalid;

        Pending(BeaverEngineeringState.Colony colony) {
            this.colony = colony;
            dam = new ArrayList<>(colony.dam);
            boundary = new ArrayList<>(colony.boundary);
        }

        boolean done() {
            return done;
        }

        boolean invalid() {
            return invalid;
        }

        List<Long> columns() {
            return List.copyOf(result);
        }

        int step(int budget) {
            int operations = 0, limit = Math.max(0, budget) * MEMORY_STEPS_PER_BUDGET;
            while (!done && operations < limit) {
                operations++;
                switch (stage) {
                    case 0 -> {
                        if (cursor < colony.work.size())
                            seed(column(colony.work.get(cursor++).pos()));
                        else {
                            cursor = 0;
                            stage++;
                        }
                    }
                    case 1 -> {
                        if (cursor < colony.fill.size()) seed(column(BlockPos.fromLong(colony.fill.get(cursor++))));
                        else {
                            cursor = 0;
                            stage++;
                        }
                    }
                    case 2 -> {
                        if (cursor < dam.size()) seed(column(BlockPos.fromLong(dam.get(cursor++))));
                        else {
                            cursor = 0;
                            stage++;
                        }
                    }
                    case 3 -> {
                        if (cursor < boundary.size()) seed(column(BlockPos.fromLong(boundary.get(cursor++))));
                        else {
                            cursor = 0;
                            stage++;
                        }
                    }
                    case 4 -> {
                        if (cursor < colony.poolColumns.size()) seed(colony.poolColumns.get(cursor++));
                        else if (seeds.isEmpty()) done = true;
                        else {
                            minX--;
                            maxX++;
                            minZ--;
                            maxZ++;
                            width = maxX - minX + 1;
                            height = maxZ - minZ + 1;
                            if (width > RADIUS * 2 + 3 || height > RADIUS * 2 + 3) {
                                invalid = true;
                                done = true;
                                break;
                            }
                            cursor = 0;
                            stage++;
                        }
                    }
                    case 5 -> {
                        // Each boundary cell is queued once. Including all four sides
                        // means concave river bends remain connected to the outside.
                        if (cursor < width * height) {
                            int x = minX + cursor % width, z = minZ + cursor / width;
                            cursor++;
                            if (x == minX || x == maxX || z == minZ || z == maxZ) exterior(key(x, z));
                        } else {
                            cursor = 0;
                            stage++;
                        }
                    }
                    case 6 -> {
                        Long current = frontier.poll();
                        if (current == null) {
                            stage++;
                            break;
                        }
                        int x = x(current), z = z(current);
                        if (x > minX) exterior(key(x - 1, z));
                        if (x < maxX) exterior(key(x + 1, z));
                        if (z > minZ) exterior(key(x, z - 1));
                        if (z < maxZ) exterior(key(x, z + 1));
                    }
                    default -> {
                        if (cursor >= width * height) {
                            done = true;
                            break;
                        }
                        long candidate = key(minX + cursor % width, minZ + cursor / width);
                        cursor++;
                        if (!outside.contains(candidate)) {
                            if (!near(colony, candidate) || result.size() >= MAX_COLUMNS) {
                                invalid = true;
                                done = true;
                                break;
                            }
                            result.add(candidate);
                        }
                    }
                }
            }
            return (operations + MEMORY_STEPS_PER_BUDGET - 1) / MEMORY_STEPS_PER_BUDGET;
        }

        private void seed(long key) {
            if (!near(colony, key) || seeds.size() >= MAX_COLUMNS && !seeds.contains(key)) {
                invalid = true;
                done = true;
                return;
            }
            if (seeds.add(key)) {
                minX = Math.min(minX, x(key));
                maxX = Math.max(maxX, x(key));
                minZ = Math.min(minZ, z(key));
                maxZ = Math.max(maxZ, z(key));
            }
        }

        private void exterior(long key) {
            if (!seeds.contains(key) && outside.add(key)) frontier.add(key);
        }
    }
}
