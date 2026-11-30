package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class FisheryPolicyTest {
    @Test
    void theEightyPointGateAndQualityUpliftAreContinuousAboveIt() {
        assertEquals(0, FisheryPolicy.catchUnits(79, 4, 4, 1));
        assertEquals(500_000, FisheryPolicy.catchUnits(80, 1, 1, 1));
        assertEquals(750_000, FisheryPolicy.catchUnits(90, 1, 1, 1));
        assertEquals(1_000_000, FisheryPolicy.catchUnits(100, 1, 1, 1));
    }

    @Test
    void physicalBerthsAndMeasuredZonesMultiplyProductionExactly() {
        for (int tier = 1; tier <= 5; tier++)
            for (int zone = 1; zone <= 4; zone++)
                assertEquals(750_000L * tier * zone, FisheryPolicy.catchUnits(90, zone, tier, 1));
        assertEquals(0, FisheryPolicy.catchUnits(100, 0, 4, 1));
        assertEquals(0, FisheryPolicy.catchUnits(100, 4, 4, 0));
    }

    @Test
    void patchesBoostOnlyBoundedActualBerthOutput() {
        assertEquals(0, FisheryPolicy.catchUnits(100, 4, 0, 1));
        assertEquals(1_250_000, FisheryPolicy.withPatchBonus(1_000_000, 1250));
        assertEquals(
                30 * FisheryPolicy.UNIT, FisheryPolicy.withPatchBonus(FisheryPolicy.catchUnits(100, 4, 5, 1), 1500));
        assertEquals(30 * FisheryPolicy.UNIT, FisheryPolicy.withPatchBonus(Long.MAX_VALUE, Integer.MAX_VALUE));
        assertEquals(0, FisheryPolicy.withPatchBonus(-10, 1500));
    }

    @Test
    void lowOutputAccumulatesUntilAWholeFishCanActuallyBeLanded() {
        long carry = 0;
        int fish = 0;
        for (int trip = 0; trip < 20; trip++) {
            fish += FisheryPolicy.earnedFish(carry, FisheryPolicy.catchUnits(80, 1, 1, 1));
            carry = FisheryPolicy.remainingUnits(carry, FisheryPolicy.catchUnits(80, 1, 1, 1));
        }
        assertEquals(10, fish);
        assertEquals(0, carry);
    }

    @Test
    void overlappingMachinesShareTheFiniteCatchRatherThanMultiplyingTheReach() {
        for (int count : new int[] {1, 2, 4, 8, 16}) {
            long total = FisheryPolicy.catchUnits(100, 4, 4, count) * count;
            assertEquals(16 * FisheryPolicy.UNIT, total);
        }
    }

    @Test
    void corruptAccountingInputsCannotProduceUnboundedItemsOrNegativeCarry() {
        assertEquals(30, FisheryPolicy.earnedFish(Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(999_999, FisheryPolicy.remainingUnits(Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(0, FisheryPolicy.earnedFish(-10, -10));
        assertEquals(0, FisheryPolicy.remainingUnits(-10, -10));
    }
}
