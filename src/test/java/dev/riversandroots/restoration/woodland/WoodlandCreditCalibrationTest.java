package dev.riversandroots.restoration.woodland;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.restoration.RestorationCredit;
import dev.riversandroots.restoration.core.Ecosystems;
import org.junit.jupiter.api.Test;

/**
 * Pins the arithmetic behind woodland's units per Mark: a complete Huge woodland plan pays about what a complete
 * Huge river plan pays. See section 5.2 of the ecosystem restoration design.
 */
final class WoodlandCreditCalibrationTest {
    /** The documented reference plans. */
    private static final int RIVER_COLUMNS = 4000, RIVER_UPLIFT = 20, WOOD_CELLS = 6000, WOOD_UPLIFT = 40;

    @Test
    void unitsPerMarkIsTheDocumentedConstant() {
        assertEquals(150, WoodlandEcosystem.UNITS_PER_MARK);
        var policy = Ecosystems.woodland().credit();
        assertSame(WoodlandEcosystem.CREDIT, policy);
        assertEquals(150, policy.unitsPerMark());
        assertEquals(149, policy.maxRemainder());
        assertEquals(128, policy.maxColumnsPerPatch(), "A chunk has 128 cells");
        assertEquals(2, policy.columnsPerUnit(), "A cell is two block columns");
        assertFalse(policy.zeroPatchWhenColumnMissing(), "A missing cell counts as quality 0");
        assertTrue(policy.unitsPerMark() >= 120 && policy.unitsPerMark() <= 200, "The accepted range");
    }

    @Test
    void aHugeWoodlandPlanPaysAboutWhatAHugeRiverPlanPays() {
        long riverUnits = (long) RIVER_COLUMNS * RIVER_UPLIFT;
        int riverMarks = RestorationCredit.marks(riverUnits, 0);
        assertEquals(1600, riverMarks);
        long woodUnits = (long) WOOD_CELLS * WOOD_UPLIFT;
        int woodMarks = RestorationCredit.marks(WoodlandEcosystem.CREDIT, woodUnits, 0);
        assertEquals(1600, woodMarks);
        assertTrue(Math.abs(woodMarks - riverMarks) <= riverMarks / 10, "Within 10%");
    }

    @Test
    void aWoodlandChunkPaysAtMostEightyFiveMarks() {
        var policy = WoodlandEcosystem.CREDIT;
        long units = RestorationCredit.entitlementUnits(policy, 0, 100, policy.units(256));
        assertEquals(12_800, units);
        assertEquals(85, RestorationCredit.marks(policy, units, 0));
        assertEquals(128, policy.units(256), "A full mask of both columns of every cell is 128 cells");
        assertEquals(256, RestorationCredit.RIVER.units(256), "River masks count one column each");
    }

    @Test
    void missingCellsCountAsQualityZeroRatherThanZeroingThePatch() {
        var policy = WoodlandEcosystem.CREDIT;
        assertEquals(60, policy.currentQuality(60, 100, 100));
        assertEquals(30, policy.currentQuality(60, 50, 100), "Felling half the cells halves the patch");
        assertEquals(0, RestorationCredit.RIVER.currentQuality(60, 50, 100), "Rivers still score 0");
    }

    @Test
    void theVanillaStandAndItsRestorationMatchTheUpliftAssumption() {
        int vanilla = WoodlandEcology.quality(Stands.section(Stands.vanillaForest()));
        int restored = WoodlandEcology.quality(Stands.section(Stands.restoredForest()));
        assertTrue(vanilla >= 35 && vanilla <= 45, "A vanilla-like stand scores 35 to 45: " + vanilla);
        assertTrue(restored >= 79, "The same stand with the plan's work done reaches the Huge target: " + restored);
        assertTrue(restored - vanilla >= 35, "An uplift of about 40 points: " + (restored - vanilla));
    }
}
