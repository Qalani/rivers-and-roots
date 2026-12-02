package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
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
        // Real block positions: along X (the high bits), along Z, and up the column.
        for (int i = 0; i < 20; i++) names.add(LandingNames.pick(new BlockPos(i * 3, 62, 0).asLong(), Set.of()));
        assertTrue(names.size() >= 15, "Spread along X: " + names.size());
        names.clear();
        for (int i = 0; i < 20; i++) names.add(LandingNames.pick(new BlockPos(0, 62, i * 3).asLong(), Set.of()));
        assertTrue(names.size() >= 15, "Spread along Z: " + names.size());
    }

    @Test
    void wagonDepotsTakeOverlandNamesFromTheSamePlaces() {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < LandingNames.count(); i++) {
            String name = LandingNames.name(i, true);
            String kind = name.split(" ")[1];
            assertTrue(LandingNames.ROAD_KINDS.contains(kind), name);
            assertFalse(LandingNames.KINDS.contains(kind), "No river word in " + name);
            names.add(name);
        }
        assertEquals(LandingNames.count(), names.size());
        assertEquals(LandingNames.KINDS.size(), LandingNames.ROAD_KINDS.size(), "Both lists share one index space");
        String river = LandingNames.pick(99, Set.of()), road = LandingNames.pick(99, Set.of(), true);
        assertEquals(river.split(" ")[0], road.split(" ")[0], "A position picks the same place word for either kind");
    }
}
