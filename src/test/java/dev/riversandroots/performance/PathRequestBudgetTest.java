package dev.riversandroots.performance;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PathRequestBudgetTest {
    private static UUID animal(int n) {
        return new UUID(0, n);
    }

    @Test
    void capsActualRequestsEvenWhenTheSameAnimalRetries() {
        PathRequestBudget budget = new PathRequestBudget();
        for (int i = 0; i < 16; i++) assertTrue(budget.tryAcquire(100, animal(1), 16));
        assertFalse(budget.tryAcquire(100, animal(1), 16));
        assertFalse(budget.tryAcquire(100, animal(2), 16));
        assertEquals(16, budget.used());
        assertTrue(budget.tryAcquire(101, animal(1), 16));
    }

    @Test
    void repeatedWorldOrderCannotStarveDeferredAnimals() {
        PathRequestBudget budget = new PathRequestBudget();
        Set<UUID> granted = new HashSet<>();
        for (int tick = 0; tick < 4; tick++) {
            int count = 0;
            for (int id = 0; id < 64; id++)
                if (budget.tryAcquire(tick, animal(id), 16)) {
                    granted.add(animal(id));
                    count++;
                }
            assertEquals(16, count);
        }
        assertEquals(64, granted.size(), "All 64 animals receive a turn in four ticks");
    }

    @Test
    void staleWaitersDoNotReserveCapacityForever() {
        PathRequestBudget budget = new PathRequestBudget();
        assertTrue(budget.tryAcquire(0, animal(1), 1));
        assertFalse(budget.tryAcquire(0, animal(2), 1));
        assertTrue(budget.tryAcquire(5, animal(3), 1));
        assertEquals(0, budget.waitingCount());
    }

    @Test
    void separateWorldBudgetsHaveSeparateCapacity() {
        PathRequestBudget first = new PathRequestBudget(), second = new PathRequestBudget();
        assertTrue(first.tryAcquire(0, animal(1), 1));
        assertFalse(first.tryAcquire(0, animal(2), 1));
        assertTrue(second.tryAcquire(0, animal(2), 1));
    }

    @Test
    void waitingMemoryIsBounded() {
        PathRequestBudget budget = new PathRequestBudget();
        for (int i = 0; i < 10000; i++) budget.tryAcquire(0, animal(i), 1);
        assertEquals(PathRequestBudget.MAX_WAITERS, budget.waitingCount());
        assertTrue(budget.tryAcquire(5, animal(10001), 1));
        assertEquals(0, budget.waitingCount());
    }

    @Test
    void timeRollbackAndInvalidConfigurationStayBounded() {
        PathRequestBudget budget = new PathRequestBudget();
        assertTrue(budget.tryAcquire(100, animal(1), 0));
        assertFalse(budget.tryAcquire(100, animal(2), 0));
        assertTrue(budget.tryAcquire(1, animal(3), 1));
        PathRequestBudget large = new PathRequestBudget();
        int granted = 0;
        for (int i = 0; i < 1000; i++) if (large.tryAcquire(0, animal(i), 1000)) granted++;
        assertEquals(128, granted);
    }
}
