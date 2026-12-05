package dev.riversandroots.restoration.woodland;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;

/** Synthetic woodland for scoring tests: cells on the real lattice, with evidence set cell by cell. */
final class Stands {
    private Stands() {}

    /** One cell's evidence, built fluently. */
    static final class C {
        final int x, z;
        WoodlandForm form;
        int canopy, understorey, field, deadWood;
        String species = "";
        boolean sapling, ground, veteran, barrier, scrub, clearing, eligible = true;
        int generatedQuality = -1, generatedCells;

        C(int x, int z, WoodlandForm form) {
            this.x = x & ~1;
            this.z = z;
            this.form = form;
        }

        C canopy(String species) {
            this.canopy = 3;
            this.species = species;
            return this;
        }

        C shrub(int type) {
            understorey |= type;
            return this;
        }

        C field(int type) {
            field |= type;
            return this;
        }

        C dead(int kind) {
            deadWood |= kind;
            return this;
        }

        C sapling() {
            sapling = true;
            return this;
        }

        C ground() {
            ground = true;
            return this;
        }

        C veteran() {
            veteran = true;
            return this;
        }

        C barrier() {
            barrier = true;
            return this;
        }

        C clearing() {
            clearing = true;
            return this;
        }

        WoodlandSection.Cell build() {
            return new WoodlandSection.Cell(
                    new BlockPos(x, 64, z),
                    (int) Math.round(Math.sqrt(x * x + z * z)),
                    form,
                    canopy,
                    species,
                    understorey,
                    sapling,
                    field,
                    ground,
                    deadWood,
                    veteran,
                    barrier,
                    scrub || understorey != 0 || sapling || (field & ~WoodlandSection.GRASS) != 0,
                    clearing,
                    eligible,
                    generatedQuality,
                    generatedCells,
                    0);
        }
    }

    static WoodlandForm form(String id) {
        return WoodlandForms.DEFAULTS.get(id);
    }

    /**
     * A block of {@code columns} by {@code rows} cells starting at the origin. {@code shape} sets each cell's
     * evidence from its index, so shares are exact.
     */
    static List<WoodlandSection.Cell> block(int columns, int rows, WoodlandForm form, Shape shape) {
        List<WoodlandSection.Cell> cells = new ArrayList<>();
        int index = 0;
        for (int row = 0; row < rows; row++)
            for (int col = 0; col < columns; col++) {
                var c = new C(col * 2, row, form);
                shape.apply(c, index++, columns * rows);
                cells.add(c.build());
            }
        return cells;
    }

    interface Shape {
        void apply(C cell, int index, int total);
    }

    /** True for exactly {@code share} of the indices, spread evenly. */
    static boolean share(int index, int total, double share) {
        return Math.floor((index + 1) * share) > Math.floor(index * share);
    }

    /** Which chosen cell this is, counting from 1, so choices can alternate between kinds. */
    static int nth(int index, double share) {
        return (int) Math.floor((index + 1) * share);
    }

    static WoodlandSection section(List<WoodlandSection.Cell> cells) {
        return section(cells, List.of());
    }

    static WoodlandSection section(List<WoodlandSection.Cell> cells, List<WoodlandSection.EdgeCell> edges) {
        return new WoodlandSection(new BlockPos(0, 64, 0), cells, edges, List.of(), 0);
    }

    static WoodlandEcology.Breakdown breakdown(List<WoodlandSection.Cell> cells) {
        return breakdown(cells, List.of());
    }

    static WoodlandEcology.Breakdown breakdown(List<WoodlandSection.Cell> cells, List<WoodlandSection.EdgeCell> edges) {
        var all = WoodlandEcology.breakdowns(section(cells, edges));
        if (all.size() != 1) throw new IllegalStateException("Expected one form group, got " + all.keySet());
        return all.values().iterator().next();
    }

    /**
     * A vanilla-like broadleaf stand of 400 cells: 75% oak and birch canopy, short grass on a quarter of the
     * ground, and nothing else. Its score is the model's starting point for vanilla forests.
     */
    static List<WoodlandSection.Cell> vanillaForest() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        return block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .75)) c.canopy(share(i, n, .3) ? "birch" : "oak");
            if (share(i + 1, n, .25)) c.field(WoodlandSection.GRASS);
        });
    }

    /** The same stand once a plan's work is done, short of perfection in the ground layer and old trees. */
    static List<WoodlandSection.Cell> restoredForest() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        return block(20, 20, broadleaf, (c, i, n) -> {
            boolean glade = i % 20 == 10 && i / 20 < 20;
            if (glade) c.clearing().field(WoodlandSection.FLOWER);
            else if (share(i, n, .78)) c.canopy(i % 10 < 2 ? "birch" : i % 10 < 4 ? "dark_oak" : "oak");
            if (share(i + 3, n, .45)) c.field(i % 2 == 0 ? WoodlandSection.GRASS : WoodlandSection.FERN);
            if (share(i + 5, n, .05)) c.shrub(i % 2 == 0 ? WoodlandSection.AZALEA : WoodlandSection.BERRY);
            if (share(i + 7, n, .10)) c.ground();
            if (share(i + 9, n, .03)) c.dead(i % 2 == 0 ? WoodlandSection.FALLEN : WoodlandSection.SNAG);
            if (share(i + 11, n, .01)) c.veteran();
            if (share(i + 13, n, .02)) c.sapling();
        });
    }
}
