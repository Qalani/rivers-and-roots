package dev.riversandroots.ecology;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.restoration.survey.RiverSection;
import java.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

final class RiverEcologyTest {
    private static RiverSection section(RiverForm form, int greenPercent, int deepPercent) {
        List<RiverSection.WaterCell> water = new ArrayList<>();
        for (int n = 0; n < 1000; n++) {
            int mask = n % 100 < greenPercent ? RiverSection.FLOWERS | RiverSection.AQUATIC : 0;
            water.add(new RiverSection.WaterCell(
                    new BlockPos(n, 62, 0),
                    n,
                    n % 100 < deepPercent ? 2 : 1,
                    true,
                    mask,
                    greenPercent > 0 && n % 100 < 8,
                    0,
                    false,
                    0,
                    form,
                    mask,
                    -1,
                    0));
        }
        return new RiverSection(BlockPos.ORIGIN, water, List.of(), false, false, 0);
    }

    @Test
    void naturallySparseGravelHasItsOwnAchievableHabitatExpectation() {
        int gravel = RiverEcology.quality(section(RiverForm.GRAVEL, 30, 50));
        int meadow = RiverEcology.quality(section(RiverForm.MEADOW, 30, 50));
        assertTrue(gravel >= 95, "A balanced gravel river does not need to become a dense marsh");
        assertTrue(meadow < gravel - 10, "Expectations respond to river character");
    }

    @Test
    void generatingALowConditionDoesNotCreateAnUnchangeableQualityPenalty() {
        var bare = section(RiverForm.MEADOW, 0, 0);
        var improved = section(RiverForm.MEADOW, 100, 50);
        assertTrue(RiverEcology.quality(bare) < 40);
        assertTrue(RiverEcology.quality(improved) > 90);
        var copied = new RiverSection(
                improved.seed(),
                improved.water().stream()
                        .map(c -> new RiverSection.WaterCell(
                                c.pos(),
                                c.pathDistance(),
                                c.depth(),
                                c.open(),
                                c.plantMask(),
                                c.woodyCover(),
                                c.barrierEdges(),
                                c.riffleBed(),
                                c.observedAt(),
                                c.form(),
                                c.intrinsicPlantMask(),
                                10,
                                256))
                        .toList(),
                improved.banks(),
                false,
                false,
                0);
        assertEquals(
                RiverEcology.quality(improved),
                RiverEcology.quality(copied),
                "Original baseline metadata cannot subsidize or penalize live health");
    }

    @Test
    void fourDeepBlocksCannotSatisfyDepthDiversityForAThousandBlockReach() {
        var onlyFour = section(RiverForm.MEADOW, 100, 0);
        List<RiverSection.WaterCell> water = new ArrayList<>(onlyFour.water());
        for (int n = 0; n < 4; n++) {
            var c = water.get(n);
            water.set(
                    n,
                    new RiverSection.WaterCell(
                            c.pos(), c.pathDistance(), 2, c.open(), c.plantMask(), c.woodyCover(), 0, false));
        }
        int smallPocket = RiverEcology.quality(new RiverSection(BlockPos.ORIGIN, water, List.of(), false, false, 0));
        assertTrue(RiverEcology.quality(section(RiverForm.MEADOW, 100, 50)) - smallPocket >= 6);
    }

    @Test
    void overlapAccountingUsesOnlyEvidenceInsideItsStableChunk() {
        var p = new BlockPos(15, 62, 8);
        var borrowed = new RiverSection.WaterCell(p, 0, 1, true, 15, true, 0, false, 0, RiverForm.MEADOW, 0, 32, 20);
        var outside = new RiverSection.BankCell(new BlockPos(17, 63, 8), 15, true, false, true);
        var s = new RiverSection(p, List.of(borrowed), List.of(outside), false, false, 0);
        int clipped = RiverEcology.patchQuality(s, new ChunkPos(0, 0));
        assertTrue(clipped < 40, "A neighboring patch's vegetation must not be counted as work in this patch");
        assertTrue(RiverEcology.quality(s) > clipped + 40);
    }

    @Test
    void retainedFieldworkPreservesOriginalGenerationEvidence() {
        var c = new RiverSection.WaterCell(
                BlockPos.ORIGIN, 12, 2, true, 7, true, 0, true, 100, RiverForm.GRAVEL, 4, 28, 146);
        var retained = c.observedAt(100).pathDistance(99);
        assertEquals(28, retained.generatedBaselineQuality());
        assertEquals(146, retained.generatedWaterColumns());
        assertEquals(4, retained.intrinsicPlantMask());
        assertEquals(RiverForm.GRAVEL, retained.form());
        assertEquals(100, retained.observedAt());
    }

    @Test
    void oneTokenOfEachPlantGroupDoesNotCountAsAWholeReachOfBiodiversity() {
        var bare = section(RiverForm.MEADOW, 0, 0);
        var water = new ArrayList<>(bare.water());
        var first = water.getFirst();
        water.set(0, new RiverSection.WaterCell(first.pos(), 0, 1, true, 15, false, 0, false));
        int almostBare = RiverEcology.quality(new RiverSection(BlockPos.ORIGIN, water, List.of(), false, false, 0));
        assertTrue(
                almostBare - RiverEcology.quality(bare) <= 2,
                "Token plants do not supply a thousand water columns of diversity");
    }
}
