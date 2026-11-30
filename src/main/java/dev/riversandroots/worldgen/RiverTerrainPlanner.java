package dev.riversandroots.worldgen;

import dev.riversandroots.ecology.RiverForm;
import dev.riversandroots.ecology.RiverLandscape;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Stateless terrain decisions. The input describes original noise terrain, never another chunk's edits. */
public final class RiverTerrainPlanner {
    public static final int MAX_BANK_REACH = 6;

    public static final class OriginalColumn {
        private int floor;
        private final boolean river;
        private RiverForm form;
        private final IntSupplier floorSample;
        private final Supplier<RiverForm> formSample;

        public OriginalColumn(int floor, boolean river, RiverForm form) {
            this.floor = floor;
            this.river = river;
            this.form = form;
            floorSample = null;
            formSample = null;
        }

        public OriginalColumn(IntSupplier floorSample, boolean river, Supplier<RiverForm> formSample) {
            this.floor = Integer.MIN_VALUE;
            this.river = river;
            this.floorSample = floorSample;
            this.formSample = formSample;
        }

        public int floor() {
            if (floor == Integer.MIN_VALUE) floor = floorSample.getAsInt();
            return floor;
        }

        public boolean river() {
            return river;
        }

        public RiverForm form() {
            if (form == null) form = formSample.get();
            return form;
        }
    }

    public interface OriginalTerrain {
        OriginalColumn at(int x, int z);
    }

    public enum Bed {
        EARTH,
        GRAVEL,
        SAND,
        MUD
    }

    public record Column(int x, int z, int waterY, int depth, Bed bed, boolean expanded, boolean gravelBar) {}

    private RiverTerrainPlanner() {}

    public static Column plan(long seed, int x, int z, int waterY, OriginalTerrain terrain) {
        double nearest = 100;
        OriginalColumn source = null;
        for (int dx = -MAX_BANK_REACH; dx <= MAX_BANK_REACH; dx++)
            for (int dz = -MAX_BANK_REACH; dz <= MAX_BANK_REACH; dz++) {
                int squared = dx * dx + dz * dz;
                if (squared > MAX_BANK_REACH * MAX_BANK_REACH || squared >= nearest) continue;
                OriginalColumn test = terrain.at(x + dx, z + dz);
                if (wet(test, waterY)) {
                    nearest = squared;
                    source = test;
                }
            }
        if (source == null) return null;
        OriginalColumn here = terrain.at(x, z);
        boolean originallyWet = wet(here, waterY);
        if (here.floor() > waterY + 4 || here.floor() < waterY - 12) return null;
        RiverForm form = source.form();
        double edgeNoise = RiverLandscape.smooth(seed ^ 0x520f47a84c37L, x, z, 28);
        double maximum =
                form == RiverForm.WETLAND ? 5.2 : form == RiverForm.MEADOW ? 3.8 : form == RiverForm.GRAVEL ? 3.1 : 2.7;
        double widening = .6 + maximum * edgeNoise;
        if (!originallyWet && (Math.sqrt(nearest) > widening || here.floor() > waterY + 3)) return null;
        double shore = 7;
        if (originallyWet)
            for (int dx = -6; dx <= 6; dx++)
                for (int dz = -6; dz <= 6; dz++) {
                    int distance = dx * dx + dz * dz;
                    if (distance >= shore * shore) continue;
                    if (!wet(terrain.at(x + dx, z + dz), waterY)) shore = Math.sqrt(distance);
                }
        double planting = RiverLandscape.planting(seed, x, z);
        double pool = RiverLandscape.smooth(seed ^ 0x4c6fa3189b05L, x, z, 12);
        int nearbyWet = 0;
        if (originallyWet && shore <= 1.25 && form == RiverForm.GRAVEL)
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -2; dz <= 2; dz++) if (wet(terrain.at(x + dx, z + dz), waterY)) nearbyWet++;
        boolean bar = originallyWet
                && shore <= 1.25
                && nearbyWet >= 15
                && form == RiverForm.GRAVEL
                && pool > .68
                && planting > .20;
        int depth;
        if (bar) depth = 0;
        else if (!originallyWet || shore <= 1.25) depth = 1;
        else if (planting < .16) depth = pool > .84 ? 2 : 1;
        else if (planting < .58) depth = pool > .56 ? 2 : 1;
        else depth = pool < .30 ? 1 : pool > .70 ? 3 : 2;
        // Broad wetland lobes acquire shallow margins and occasional deeper backwater pockets.
        if (!originallyWet && form == RiverForm.WETLAND && nearest > 1 && pool > .70 && planting > .25) depth = 2;
        Bed bed = bar || form == RiverForm.GRAVEL || form == RiverForm.COLD
                ? Bed.GRAVEL
                : form == RiverForm.DRY
                        ? Bed.SAND
                        : form == RiverForm.WETLAND ? Bed.MUD : pool < .30 ? Bed.GRAVEL : Bed.EARTH;
        return new Column(x, z, waterY, depth, bed, !originallyWet, bar);
    }

    private static boolean wet(OriginalColumn column, int waterY) {
        return column.river() && column.floor() <= waterY && column.floor() >= waterY - 12;
    }
}
