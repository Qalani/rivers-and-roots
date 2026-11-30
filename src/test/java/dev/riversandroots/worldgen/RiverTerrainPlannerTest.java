package dev.riversandroots.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.ecology.RiverForm;
import dev.riversandroots.ecology.RiverLandscape;
import java.util.*;
import org.junit.jupiter.api.Test;

final class RiverTerrainPlannerTest {
    private static RiverTerrainPlanner.OriginalTerrain river(RiverForm form, int width) {
        return (x, z) ->
                new RiverTerrainPlanner.OriginalColumn(Math.abs(x) <= width ? 60 : 64, Math.abs(x) <= width, form);
    }

    @Test
    void wetlandTerrainActuallyWidensTheRiverAndBuildsBothShallowsAndRefuges() {
        var input = river(RiverForm.WETLAND, 4);
        int expanded = 0, shallow = 0, deep = 0;
        for (int seed = 0; seed < 12; seed++)
            for (int z = 0; z < 64; z++)
                for (int x = -10; x <= 10; x++) {
                    var p = RiverTerrainPlanner.plan(seed, x, z, 62, input);
                    if (p == null) continue;
                    if (p.expanded()) expanded++;
                    if (p.depth() == 1) shallow++;
                    if (p.depth() >= 2) deep++;
                }
        assertTrue(expanded > 50);
        assertTrue(shallow > 0 && deep > 0, "The output must change real channel geometry, not only vegetation");
    }

    @Test
    void thePlanLeavesFarGroundAndHighCliffsUntouched() {
        var input = river(RiverForm.MEADOW, 3);
        assertNull(RiverTerrainPlanner.plan(1, 20, 0, 62, input));
        RiverTerrainPlanner.OriginalTerrain cliffs = (x, z) ->
                new RiverTerrainPlanner.OriginalColumn(Math.abs(x) <= 3 ? 60 : 90, Math.abs(x) <= 3, RiverForm.MEADOW);
        assertNull(RiverTerrainPlanner.plan(1, 4, 0, 62, cliffs));
    }

    @Test
    void chunkPartitionAndIterationOrderDoNotChangeTheTerrainPlan() {
        var input = river(RiverForm.GRAVEL, 4);
        Map<String, RiverTerrainPlanner.Column> straight = new HashMap<>(), chunked = new HashMap<>();
        for (int x = -16; x < 16; x++)
            for (int z = -16; z < 16; z++) straight.put(x + ":" + z, RiverTerrainPlanner.plan(123, x, z, 62, input));
        for (int cx = 0; cx >= -1; cx--)
            for (int cz = 0; cz >= -1; cz--)
                for (int x = cx * 16 + 15; x >= cx * 16; x--)
                    for (int z = cz * 16 + 15; z >= cz * 16; z--)
                        chunked.put(x + ":" + z, RiverTerrainPlanner.plan(123, x, z, 62, input));
        assertEquals(straight, chunked);
    }

    @Test
    void shoaledStretchesHaveLessDeepWaterThanHealthyOnes() {
        long good = seedFor(RiverLandscape.Condition.EXCELLENT), poor = seedFor(RiverLandscape.Condition.SEVERE);
        int goodDepth = 0, poorDepth = 0;
        var input = river(RiverForm.MEADOW, 4);
        for (int z = 40; z < 150; z++)
            for (int x = -2; x <= 2; x++) {
                goodDepth += RiverTerrainPlanner.plan(good, x + 96, z, 62, shift(input))
                        .depth();
                poorDepth += RiverTerrainPlanner.plan(poor, x + 96, z, 62, shift(input))
                        .depth();
            }
        assertTrue(goodDepth > poorDepth, "Natural impairment must exist in the depth profile itself");
    }

    @Test
    void gravelBarsDoNotSealTheWholeMainChannel() {
        int bars = 0;
        var input = river(RiverForm.GRAVEL, 4);
        for (int seed = 0; seed < 20; seed++)
            for (int z = 0; z < 96; z++) {
                int open = 0;
                for (int x = -4; x <= 4; x++) {
                    var p = RiverTerrainPlanner.plan(seed, x, z, 62, input);
                    if (p.gravelBar()) bars++;
                    if (p.depth() > 0) open++;
                }
                assertTrue(open >= 3, "Every transverse row keeps a passage");
            }
        assertTrue(bars > 0, "The generator must actually create exposed gravel bars");
    }

    private static RiverTerrainPlanner.OriginalTerrain shift(RiverTerrainPlanner.OriginalTerrain original) {
        return (x, z) -> original.at(x - 96, z);
    }

    private static long seedFor(RiverLandscape.Condition wanted) {
        for (long seed = 0; seed < 10000; seed++) if (RiverLandscape.condition(seed, 96, 96) == wanted) return seed;
        throw new AssertionError();
    }
}
