package dev.riversandroots.restoration;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.restoration.core.CreditPolicy;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.TaskKind;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

/** The shared restoration core keeps every river name, receipt and number unchanged. */
final class RestorationCoreTest {
    @Test
    void riverTaskKindsAnswerToTheirLegacyAndQualifiedNames() {
        var river = Ecosystems.river();
        assertEquals(SurveyChallenges.Kind.values().length, river.taskKinds().size());
        for (var kind : SurveyChallenges.Kind.values()) {
            TaskKind task = kind.taskKind();
            String path = kind.name().toLowerCase(Locale.ROOT);
            assertEquals(kind.name(), task.saveName(), "River kinds keep their bare saved names");
            assertEquals("river:" + path, task.qualifiedName());
            assertEquals(task, Ecosystems.taskKind(kind.name()).orElseThrow());
            assertEquals(task, Ecosystems.taskKind("river:" + path).orElseThrow());
            assertEquals(task, river.taskKind("river:" + path).orElseThrow());
            assertSame(kind, SurveyChallenges.Kind.of(task));
            boolean whole = kind == SurveyChallenges.Kind.BALANCE;
            assertEquals(whole, task.wholeHabitat());
            assertEquals(whole ? 10 : 5, task.marks());
            assertEquals(task.marks(), RestorationTaskRewards.marks(kind));
        }
        assertEquals(
                river.taskKinds(),
                Arrays.stream(SurveyChallenges.Kind.values())
                        .map(SurveyChallenges.Kind::taskKind)
                        .toList());
        assertTrue(Ecosystems.taskKind("riffle").isEmpty(), "Names are case-sensitive");
        assertTrue(Ecosystems.taskKind("woodland:riffle").isEmpty());
        assertTrue(Ecosystems.taskKind("").isEmpty());
    }

    @Test
    void laterEcosystemsSaveQualifiedTaskNames() {
        TaskKind deadwood = TaskKind.qualified("woodland", "deadwood", false);
        assertEquals("woodland:deadwood", deadwood.saveName());
        assertEquals(deadwood.saveName(), deadwood.qualifiedName());
        assertTrue(deadwood.named("woodland:deadwood"));
        assertFalse(deadwood.named("deadwood"));
        assertEquals(5, deadwood.marks());
        assertEquals(10, TaskKind.qualified("woodland", "living_wood", true).marks());
        assertThrows(IllegalArgumentException.class, () -> SurveyChallenges.Kind.of(deadwood));
    }

    @Test
    void riverReceiptKeysKeepTheirSavedLayout() {
        var goal = new SurveyChallenges.Goal(
                "riffle_12_-40", SurveyChallenges.Kind.RIFFLE, new BlockPos(12, 63, -40), 6, 3);
        assertEquals(
                "minecraft:overworld:RIFFLE:12:-40", RestorationTaskRewards.receiptKey("minecraft:overworld", goal));
        var reach =
                new SurveyChallenges.Goal("living_reach", SurveyChallenges.Kind.BALANCE, new BlockPos(-7, 70, 3), 0, 0);
        assertEquals(
                "minecraft:the_nether:BALANCE:-7:3", RestorationTaskRewards.receiptKey("minecraft:the_nether", reach));
    }

    @Test
    void riversStillPayFiftyUnitsPerMark() {
        CreditPolicy river = Ecosystems.river().credit();
        assertSame(RestorationCredit.RIVER, river);
        assertEquals(50, river.unitsPerMark());
        assertEquals(49, river.maxRemainder());
        assertEquals(256, river.maxColumnsPerPatch());
        assertTrue(river.zeroPatchWhenColumnMissing());
        assertEquals(80, river.currentQuality(80, 12, 12));
        assertEquals(0, river.currentQuality(80, 11, 12), "Missing river water scores the whole patch 0");

        for (int baseline : new int[] {-5, 0, 30, 99, 120})
            for (int current : new int[] {-1, 0, 31, 100, 140})
                for (int water : new int[] {-3, 0, 1, 255, 256, 300}) {
                    assertEquals(
                            RestorationCredit.entitlementUnits(river, baseline, current, water),
                            RestorationCredit.entitlementUnits(baseline, current, water));
                    assertEquals(
                            RestorationCredit.unpaidUnits(river, baseline, current, water, 77),
                            RestorationCredit.unpaidUnits(baseline, current, water, 77));
                }
        for (long units : new long[] {-10, 0, 49, 50, 51, 12_345, Long.MAX_VALUE / 2})
            for (int remainder : new int[] {-1, 0, 1, 49, 50, 999})
                assertEquals(
                        RestorationCredit.marks(river, units, remainder), RestorationCredit.marks(units, remainder));
        assertEquals(1, RestorationCredit.marks(30, 20));
        assertEquals(0, RestorationCredit.marks(30, 19));
        assertEquals(0, RestorationCredit.marks(0, 999), "A remainder never exceeds 49");
        assertEquals(1, RestorationCredit.marks(1, 999));
    }

    @Test
    void otherPoliciesCountOnlyTheMissingColumnsAsZero() {
        var policy = new CreditPolicy(150, 256, false);
        assertEquals(149, policy.maxRemainder());
        assertEquals(60, policy.currentQuality(80, 9, 12));
        assertEquals(0, policy.currentQuality(80, 0, 12));
        assertEquals(1, RestorationCredit.marks(policy, 100, 50));
        assertEquals(0, RestorationCredit.marks(policy, 100, 49));
        assertEquals(0, RestorationCredit.marks(policy, 0, 999), "The remainder is clamped to the policy");
        assertEquals(1, RestorationCredit.marks(policy, 1, 999));
        assertThrows(IllegalArgumentException.class, () -> new CreditPolicy(0, 256, true));
        assertThrows(IllegalArgumentException.class, () -> new CreditPolicy(50, 257, true));
    }

    @Test
    void forageMilestonesCountEveryEcosystemsMarks() {
        assertEquals(1, RestorationCredit.forageAwards(0, 10));
        assertEquals(0, RestorationCredit.forageAwards(10, 79));
        assertEquals(1, RestorationCredit.forageAwards(79, 80));
        assertEquals(2, RestorationCredit.forageAwards(5, 80));
    }
}
