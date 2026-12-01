package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class LandingNamesTest {
    @Test
    void everyIndexIsADistinctTwoWordName() {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < LandingNames.count(); i++) {
            String name = LandingNames.name(i);
            assertEquals(2, name.split(" ").length, name);
            assertTrue(name.length() <= 48, "Fits the rename limit");
            names.add(name);
        }
        assertEquals(LandingNames.count(), names.size());
        assertFalse(names.contains("Delivery Landing"));
    }

    @Test
    void aPositionAlwaysGetsTheSameFirstChoice() {
        assertEquals(LandingNames.pick(123456789L, Set.of()), LandingNames.pick(123456789L, Set.of()));
    }

    @Test
    void takenNamesAreSkippedUntilEveryNameIsUsedThenNumbered() {
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < LandingNames.count(); i++) {
            String next = LandingNames.pick(42, taken);
            assertFalse(taken.contains(next), "Never reuses " + next);
            taken.add(next);
        }
        String overflow = LandingNames.pick(42, taken);
        assertFalse(taken.contains(overflow));
        assertTrue(overflow.endsWith(" 2"), overflow);
    }

    @Test
    void neighbouringPositionsUsuallyDiffer() {
        Set<String> names = new HashSet<>();
        for (long x = 0; x < 20; x++) names.add(LandingNames.pick(x << 38, Set.of()));
        assertTrue(names.size() >= 15, "Spread across the list: " + names.size());
    }
}
