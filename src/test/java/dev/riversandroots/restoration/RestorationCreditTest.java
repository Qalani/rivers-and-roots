package dev.riversandroots.restoration;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class RestorationCreditTest {
    @Test
    void restoringPoorHabitatPaysForTheAbsoluteGain() {
        long major = RestorationCredit.entitlementUnits(25, 80, 100);
        long polish = RestorationCredit.entitlementUnits(85, 92, 100);
        assertEquals(110, RestorationCredit.marks(major, 0));
        assertEquals(14, RestorationCredit.marks(polish, 0));
        assertTrue(major > polish * 7);
    }

    @Test
    void measuredExtentScalesTheSameQualityGain() {
        assertEquals(20, RestorationCredit.marks(RestorationCredit.entitlementUnits(30, 80, 20), 0));
        assertEquals(200, RestorationCredit.marks(RestorationCredit.entitlementUnits(30, 80, 200), 0));
        assertEquals(0, RestorationCredit.entitlementUnits(30, 80, 0));
    }

    @Test
    void degradingThenRepairingCannotRepayAnEarnedHighWaterMark() {
        long paid = RestorationCredit.entitlementUnits(30, 80, 100);
        assertEquals(0, RestorationCredit.unpaidUnits(30, 10, 100, paid));
        assertEquals(0, RestorationCredit.unpaidUnits(30, 80, 100, paid));
        assertEquals(10, RestorationCredit.marks(RestorationCredit.unpaidUnits(30, 85, 100, paid), 0));
    }

    @Test
    void fractionalCreditCarriesAcrossClaimsWithoutRoundingUpEachPatch() {
        assertEquals(0, RestorationCredit.marks(24, 25));
        assertEquals(1, RestorationCredit.marks(25, 25));
        assertEquals(0, RestorationCredit.marks(0, 49));
    }

    @Test
    void firstUsefulRestorationSuppliesBeaversBeforeTheEquipmentSet() {
        assertEquals(0, RestorationCredit.forageAwards(0, 9));
        assertEquals(1, RestorationCredit.forageAwards(0, 10));
        assertEquals(0, RestorationCredit.forageAwards(10, 79));
        assertEquals(1, RestorationCredit.forageAwards(79, 80));
        assertEquals(3, RestorationCredit.forageAwards(0, 160));
        assertEquals(0, RestorationCredit.forageAwards(160, 160));
    }
}
