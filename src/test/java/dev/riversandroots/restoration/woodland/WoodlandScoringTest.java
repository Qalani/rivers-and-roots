package dev.riversandroots.restoration.woodland;

import static dev.riversandroots.restoration.woodland.Stands.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The woodland scoring model of the design document, component by component. */
final class WoodlandScoringTest {
    private static final double EPSILON = 1e-9;

    /** A stand that meets every target of its form exactly. */
    private static List<WoodlandSection.Cell> ideal(WoodlandForm form) {
        var t = form.targets();
        double canopy = (t.canopyMin() + t.canopyMax()) / 2;
        return block(20, 20, form, (c, i, n) -> {
            if (share(i, n, t.glades())) c.clearing().field(WoodlandSection.FLOWER);
            else if (share(i, n, canopy / (1 - t.glades()))) c.canopy("tree" + (i % t.species()));
            if (share(i + 1, n, t.fieldLayer()))
                c.field(nth(i + 1, t.fieldLayer()) % 2 == 0 ? WoodlandSection.GRASS : WoodlandSection.FERN);
            if (share(i + 2, n, t.understorey()))
                c.shrub(nth(i + 2, t.understorey()) % 2 == 0 ? WoodlandSection.AZALEA : WoodlandSection.BUSH);
            if (share(i + 3, n, t.groundLayer())) c.ground();
            if (share(i + 4, n, t.deadWood()))
                c.dead(nth(i + 4, t.deadWood()) % 2 == 0 ? WoodlandSection.FALLEN : WoodlandSection.FUNGI);
            if (share(i + 5, n, Math.max(.02, t.veteranTrees()))) c.veteran();
            if (share(i + 6, n, .02)) c.sapling();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"broadleaf", "conifer", "wet", "wood_pasture"})
    void everyFormScoresItsOwnIdealStandAtOneHundred(String id) {
        var form = form(id);
        var b = breakdown(ideal(form));
        assertEquals(1, b.canopy(), EPSILON, "canopy");
        assertEquals(1, b.understorey(), EPSILON, "understorey");
        assertEquals(1, b.field(), EPSILON, "field");
        assertEquals(1, b.ground(), EPSILON, "ground");
        assertEquals(1, b.mix(), EPSILON, "mix");
        assertEquals(1, b.deadWood(), EPSILON, "dead wood");
        assertEquals(1, b.structure(), EPSILON, "structure");
        assertEquals(1, b.edges(), EPSILON, "edges");
        assertEquals(0, b.barriers(), EPSILON, "barriers");
        assertEquals(100, WoodlandEcology.quality(section(ideal(form))));
    }

    @Test
    void theWeightsSumToOne() {
        var b = new WoodlandEcology.Breakdown(1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0);
        assertEquals(1, b.score(), EPSILON);
        assertEquals(.5, new WoodlandEcology.Breakdown(1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1).score(), EPSILON);
    }

    @Test
    void anEmptyStandScoresOnlyForHavingNoEdge() {
        var bare = block(10, 10, form(WoodlandForms.BROADLEAF), (c, i, n) -> {});
        var b = breakdown(bare);
        assertEquals(0, b.canopy(), EPSILON);
        assertEquals(0, b.mix(), EPSILON, "No canopy means no tree mix");
        assertEquals(1, b.edges(), EPSILON, "No observed edge is not penalised");
        assertEquals(15, WoodlandEcology.quality(section(bare)));
    }

    @Test
    void aClosedCanopyIsPenalisedButNeverZeroed() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        var closed = breakdown(block(20, 20, broadleaf, (c, i, n) -> c.canopy("oak")));
        var banded = breakdown(block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .75)) c.canopy("oak");
        }));
        assertEquals(.75 * .4, closed.canopy(), EPSILON, "100% cover keeps .4 of the band");
        assertEquals(.75, banded.canopy(), EPSILON, "Inside the band, without glades");
        var sparse = breakdown(block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .325)) c.canopy("oak");
        }));
        assertEquals(.75 * .5, sparse.canopy(), EPSILON, "Below the band, cover counts in proportion");
        // Wood pasture expects an open canopy: the same sparse cover is inside its band.
        var pasture = breakdown(block(20, 20, form(WoodlandForms.WOOD_PASTURE), (c, i, n) -> {
            if (share(i, n, .325)) c.canopy("acacia");
        }));
        assertEquals(.75, pasture.canopy(), EPSILON);
    }

    @Test
    void gladesNeedAFieldLayer() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        var bare = breakdown(block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .05)) c.clearing();
            else if (share(i, n, .80)) c.canopy("oak");
        }));
        var flowering = breakdown(block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .05)) c.clearing().field(WoodlandSection.FLOWER);
            else if (share(i, n, .80)) c.canopy("oak");
        }));
        assertEquals(.75, bare.canopy(), EPSILON);
        assertEquals(1, flowering.canopy(), EPSILON);
    }

    @Test
    void aSingleSpeciesStandScoresAThirdOfTheBroadleafMix() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        assertEquals(
                1 / 3.0,
                breakdown(block(20, 20, broadleaf, (c, i, n) -> c.canopy("oak")))
                        .mix(),
                EPSILON);
        // A token tree of a second species is below the meaningful share and adds only its proportion.
        var token = breakdown(block(20, 20, broadleaf, (c, i, n) -> c.canopy(i == 0 ? "birch" : "oak")));
        assertTrue(token.mix() < .35, "One birch among 399 oaks: " + token.mix());
        var conifer = breakdown(block(20, 20, form(WoodlandForms.CONIFER), (c, i, n) -> c.canopy("spruce")));
        assertEquals(.5, conifer.mix(), EPSILON, "Conifer woodland targets two species");
    }

    @Test
    void saplingSpamIsCappedAtHalfTheUnderstoreyAndTheRegenerationShare() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        var plain = vanillaForest();
        var spam = block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .75)) c.canopy(share(i, n, .3) ? "birch" : "oak");
            if (share(i + 1, n, .25)) c.field(WoodlandSection.GRASS);
            c.sapling();
        });
        var b = breakdown(spam);
        assertEquals(.5 * .75, b.understorey(), EPSILON, "Saplings supply at most half the target, one shrub type");
        assertEquals(.3, b.structure(), EPSILON, "Regeneration saturates at 2% of cells");
        int gain = WoodlandEcology.quality(section(spam)) - WoodlandEcology.quality(section(plain));
        assertTrue(gain <= 7, "Saplings everywhere add at most about seven points: " + gain);
        // Saplings are never canopy, species or veteran trees.
        assertEquals(breakdown(plain).mix(), b.mix(), EPSILON);
        assertEquals(breakdown(plain).canopy(), b.canopy(), EPSILON);
    }

    @Test
    void understoreyAndDeadWoodInfluenceTheirLatticeNeighbours() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        // One bush in the middle of a 5 by 5 block reaches itself and its four lattice neighbours.
        var cells = block(5, 5, broadleaf, (c, i, n) -> {
            if (i == 12) c.shrub(WoodlandSection.BUSH).dead(WoodlandSection.FALLEN);
        });
        var derived = new WoodlandEcology.Derived(cells, List.of());
        assertEquals(5, derived.shrubbed.size());
        assertEquals(5, derived.dead.size());
        var b = breakdown(cells);
        assertEquals(Math.min(1, 5 / (25 * .15)) * .875, b.understorey(), EPSILON);
        assertEquals(.7 * Math.min(1, 5 / (25 * .08)) + .3 * .5, b.deadWood(), EPSILON, "One kind of dead wood");
    }

    @Test
    void deadWoodNeedsTwoKindsForFullVariety() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        var fallen = breakdown(block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .10)) c.dead(WoodlandSection.FALLEN);
        }));
        var mixed = breakdown(block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .10)) c.dead(nth(i, .10) % 2 == 0 ? WoodlandSection.FALLEN : WoodlandSection.SNAG);
        }));
        var other = breakdown(block(20, 20, broadleaf, (c, i, n) -> {
            if (share(i, n, .10)) c.dead(WoodlandSection.OTHER_DEAD);
        }));
        assertEquals(.85, fallen.deadWood(), EPSILON);
        assertEquals(1, mixed.deadWood(), EPSILON);
        assertEquals(.7, other.deadWood(), EPSILON, "Tagged dead wood counts as cover but not as a kind");
    }

    @Test
    void veteranTreesCoverCanopyWithinThreeBlocks() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        var cells = block(10, 10, broadleaf, (c, i, n) -> {
            c.canopy("oak");
            if (i == 55) c.veteran();
        });
        var derived = new WoodlandEcology.Derived(cells, List.of());
        // x within ±2 (three lattice columns) and z within ±3 (seven rows).
        assertEquals(21, derived.veteranCover.size());
    }

    @Test
    void edgesScoreFullyWhenNoneIsObservedAndSoftOnlyWithScrub() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        var wood = block(10, 10, broadleaf, (c, i, n) -> c.canopy("oak"));
        assertEquals(1, breakdown(wood).edges(), EPSILON, "No observed edge: deep inside a wood");

        List<WoodlandSection.EdgeCell> hard = new ArrayList<>(), soft = new ArrayList<>(), fenced = new ArrayList<>();
        for (int col = 0; col < 10; col++)
            for (int row = -2; row <= -1; row++) {
                var pos = new BlockPos(col * 2, 64, row);
                hard.add(new WoodlandSection.EdgeCell(pos, false, false, 0));
                soft.add(new WoodlandSection.EdgeCell(pos, true, false, 0));
                fenced.add(new WoodlandSection.EdgeCell(pos, true, row == -1, 0));
            }
        assertEquals(0, breakdown(wood, hard).edges(), EPSILON, "Bare open land is a hard edge");
        assertEquals(1, breakdown(wood, soft).edges(), EPSILON, "A scrub band two cells deep is soft");
        assertEquals(0, breakdown(wood, fenced).edges(), EPSILON, "A fence makes an edge hard");

        List<WoodlandSection.EdgeCell> thin = new ArrayList<>();
        for (int col = 0; col < 10; col++) {
            thin.add(new WoodlandSection.EdgeCell(new BlockPos(col * 2, 64, -1), true, false, 0));
            thin.add(new WoodlandSection.EdgeCell(new BlockPos(col * 2, 64, -2), false, false, 0));
        }
        // Each edge cell sees one scrub cell straight out and its two neighbours' along the edge.
        assertTrue(breakdown(wood, thin).edges() > .5);
    }

    @Test
    void barriersCostHalfAPointPerPercentOfCells() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        var open = WoodlandEcology.quality(section(block(20, 20, broadleaf, (c, i, n) -> c.canopy("oak"))));
        var built = WoodlandEcology.quality(section(block(20, 20, broadleaf, (c, i, n) -> {
            c.canopy("oak");
            if (share(i, n, .2)) c.barrier();
        })));
        assertEquals(10, open - built, "A wood that is a fifth built-up loses about ten points");
    }

    @Test
    void formGroupsAreScoredSeparatelyAndWeightedByCells() {
        var broadleaf = ideal(form(WoodlandForms.BROADLEAF));
        List<WoodlandSection.Cell> conifer = new ArrayList<>();
        for (int row = 100; row < 120; row++)
            for (int col = 0; col < 10; col++) conifer.add(new C(col * 2, row, form(WoodlandForms.CONIFER)).build());
        List<WoodlandSection.Cell> both = new ArrayList<>(broadleaf);
        both.addAll(conifer);
        var groups = WoodlandEcology.breakdowns(section(both));
        assertEquals(List.of("broadleaf", "conifer"), List.copyOf(groups.keySet()));
        double expected =
                (groups.get("broadleaf").score() * 400 + groups.get("conifer").score() * 200) / 600;
        assertEquals((int) Math.round(expected * 100), WoodlandEcology.quality(section(both)));
        assertEquals("broadleaf", WoodlandEcology.dominantForm(section(both)).id());
    }

    @Test
    void patchQualityUsesOnlyEvidenceInsideItsChunk() {
        var broadleaf = form(WoodlandForms.BROADLEAF);
        // Sixteen columns of cells span two chunks along x: x 0..15 and 16..31.
        var cells = block(16, 16, broadleaf, (c, i, n) -> {
            c.canopy("oak");
            // Shrubs only in the second chunk, on the column beside the border.
            if (c.x == 16) c.shrub(WoodlandSection.BUSH);
        });
        var section = section(cells);
        int first = WoodlandEcology.patchQuality(section, new ChunkPos(0, 0));
        var alone = cells.stream().filter(c -> c.pos().getX() < 16).toList();
        assertEquals(WoodlandEcology.quality(section(alone)), first, "A clip is a filter plus a recompute");
        assertEquals(
                0,
                WoodlandEcology.breakdowns(WoodlandEcology.clip(section, new ChunkPos(0, 0), cells))
                        .get("broadleaf")
                        .understorey(),
                EPSILON,
                "A shrub across the border does not reach into this patch");
        assertTrue(WoodlandEcology.patchQuality(section, new ChunkPos(1, 0)) > first);

        // Edge context is clipped too, so an edge outside the chunk does not soften or harden it.
        var edges = List.of(new WoodlandSection.EdgeCell(new BlockPos(20, 64, -1), false, false, 0));
        var withEdge = section(cells, edges);
        assertEquals(first, WoodlandEcology.patchQuality(withEdge, new ChunkPos(0, 0)));
    }

    @Test
    void cellBitsAndMasksAreFixedInWorldCoordinates() {
        assertEquals(0, WoodlandEcology.cellBit(0, 0));
        assertEquals(0, WoodlandEcology.cellBit(1, 0), "Both columns of a cell share its bit");
        assertEquals(7, WoodlandEcology.cellBit(14, 0));
        assertEquals(127, WoodlandEcology.cellBit(15, 15));
        assertEquals(127, WoodlandEcology.cellBit(-1, -1));
        var cell = new C(-6, 3, form(WoodlandForms.BROADLEAF)).build();
        assertEquals(List.of(new BlockPos(-6, 64, 3), new BlockPos(-5, 64, 3)), cell.columnsCovered());
        assertEquals(-6, WoodlandReader.sampleX(-6, 4));
        assertEquals(-5, WoodlandReader.sampleX(-6, 3), "The sample column is the member with an even x + z");
    }
}
