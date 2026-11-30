package dev.riversandroots.restoration.survey;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.restoration.RestorationTier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

final class SurveyChallengesTest {
    private static RiverSection bare(int length, int width) {
        List<RiverSection.WaterCell> water = new ArrayList<>();
        List<RiverSection.BankCell> banks = new ArrayList<>();
        for (int x = 0; x < length; x++)
            for (int z = 0; z < width; z++)
                water.add(new RiverSection.WaterCell(new BlockPos(x, 64, z), x + z, 1, true, 0, false, 0, false));
        for (int x = -3; x < length + 3; x++)
            for (int z = -3; z < width + 3; z++)
                if (x < 0 || x >= length || z < 0 || z >= width)
                    banks.add(new RiverSection.BankCell(new BlockPos(x, 65, z), 0, false, false, true));
        return new RiverSection(new BlockPos(0, 64, 0), water, banks, false, false, 100);
    }

    private static RiverSection profile(RiverSection section, int depth, int mask, boolean open, int barriers) {
        return new RiverSection(
                section.seed(),
                section.water().stream()
                        .map(c -> new RiverSection.WaterCell(
                                c.pos(), c.pathDistance(), depth, open, mask, false, barriers, false))
                        .toList(),
                section.banks(),
                false,
                false,
                100);
    }

    private static Set<SurveyChallenges.Kind> kinds(SurveyChallenges.Plan p) {
        return p.goals().stream().map(SurveyChallenges.Goal::kind).collect(Collectors.toSet());
    }

    private static SurveyChallenges.Task task(SurveyChallenges.Assessment a, SurveyChallenges.Kind k) {
        return a.tasks().stream().filter(t -> t.goal().kind() == k).findFirst().orElseThrow();
    }

    private static RiverSection improved(RiverSection before, SurveyChallenges.Plan plan) {
        List<RiverSection.WaterCell> water = new ArrayList<>();
        for (var c : before.water()) {
            int depth = before.water().size() == 1
                    ? 2
                    : Math.floorMod(c.pos().getX() + c.pos().getZ(), 2) + 1;
            water.add(new RiverSection.WaterCell(c.pos(), c.pathDistance(), depth, true, 31, true, 0, depth == 1));
        }
        for (var goal : plan.goals())
            if (goal.kind() == SurveyChallenges.Kind.SIDE_POOL) {
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos p = goal.anchor().add(dx, 0, dz);
                        if (water.stream().noneMatch(c -> c.pos().equals(p)))
                            water.add(new RiverSection.WaterCell(p, 5, 1, true, 31, true, 0, true));
                    }
            }
        List<RiverSection.BankCell> banks = before.banks().stream()
                .map(b -> new RiverSection.BankCell(b.pos(), 31, true, false, true))
                .toList();
        return new RiverSection(before.seed(), water, banks, false, false, 200);
    }

    @Test
    void generatedDeficiencyTasksCanBeCompletedWithoutMovingTheirAnchors() {
        var before = bare(40, 3);
        var plan = SurveyChallenges.createPlan(before, 50);
        var original = List.copyOf(plan.goals());
        assertTrue(plan.goals().size() >= 2 && plan.goals().size() <= 5);
        var done = SurveyChallenges.assess(plan, improved(before, plan));
        assertTrue(done.complete(), () -> done.tasks().toString());
        assertEquals(original, plan.goals());
    }

    @Test
    void deepVegetatedRiverGetsDifferentWorkFromBareShallows() {
        var shallow = SurveyChallenges.createPlan(bare(50, 4), 50);
        var deep = SurveyChallenges.createPlan(profile(bare(50, 4), 3, 7, true, 0), 50);
        assertNotEquals(kinds(shallow), kinds(deep));
        assertTrue(kinds(shallow).contains(SurveyChallenges.Kind.DEEP_REFUGE));
        assertFalse(kinds(shallow).contains(SurveyChallenges.Kind.RIFFLE));
        assertTrue(kinds(deep).contains(SurveyChallenges.Kind.RIFFLE));
        assertFalse(kinds(deep).contains(SurveyChallenges.Kind.DEEP_REFUGE));
        assertFalse(kinds(deep).contains(SurveyChallenges.Kind.SIDE_POOL));
    }

    @Test
    void constrictedReachGetsActualChannelWork() {
        var section = profile(bare(50, 4), 2, 1, false, 4);
        var plan = SurveyChallenges.createPlan(section, 50);
        assertTrue(kinds(plan).contains(SurveyChallenges.Kind.CHANNEL));
        assertFalse(task(SurveyChallenges.assess(plan, section), SurveyChallenges.Kind.CHANNEL)
                .complete());
    }

    @Test
    void pristineBalancedHabitatDoesNotReceiveCompulsoryExcavation() {
        var before = bare(50, 5);
        var healthy = improved(before, new SurveyChallenges.Plan(before.seed(), 50, List.of()));
        var plan = SurveyChallenges.createPlan(healthy, 50);
        assertEquals(
                List.of(SurveyChallenges.Kind.BALANCE),
                plan.goals().stream().map(SurveyChallenges.Goal::kind).toList());
        assertTrue(SurveyChallenges.assess(plan, healthy).complete());
    }

    @Test
    void largeTiersCreateMoreWorkSpreadAlongTheMeasuredReach() {
        var section = bare(301, 5);
        var small = SurveyChallenges.createPlan(section, 50);
        var huge = SurveyChallenges.createPlan(section, 300);
        assertTrue(huge.goals().size() > small.goals().size());
        assertTrue(huge.goals().size() <= 16);
        var work = huge.goals().stream()
                .filter(g -> g.kind() != SurveyChallenges.Kind.BALANCE)
                .toList();
        int min = work.stream().mapToInt(g -> g.anchor().getX()).min().orElseThrow(),
                max = work.stream().mapToInt(g -> g.anchor().getX()).max().orElseThrow();
        assertTrue(max - min >= 180, "Work must reach distinct sections rather than only the table's corner: " + work);
        assertTrue(SurveyChallenges.assess(huge, improved(section, huge)).complete());
    }

    @Test
    void plansAreDeterministicAndDoNotChangeOnResurvey() {
        var before = bare(150, 4);
        var plan = SurveyChallenges.createPlan(before, 175);
        assertEquals(plan, SurveyChallenges.createPlan(before, 175));
        var goals = List.copyOf(plan.goals());
        SurveyChallenges.assess(plan, improved(before, plan));
        assertEquals(goals, plan.goals());
    }

    @Test
    void aLegacyTinyPondStillHasAchievableLocalGoalsButCannotClaimAHugeTier() {
        var section = bare(1, 1);
        var plan = SurveyChallenges.createPlan(section, 50);
        assertTrue(plan.goals().stream()
                .filter(g -> g.kind() == SurveyChallenges.Kind.DEEP_REFUGE)
                .allMatch(g -> g.required() == 1));
        assertTrue(SurveyChallenges.assess(plan, improved(section, plan)).complete());
        assertFalse(RestorationTier.HUGE.eligibility(section).eligible());
    }

    @Test
    void manyPlantsOfOneGroupDoNotPretendToBeBiodiverse() {
        var section = profile(bare(50, 3), 1, RiverSection.REEDS, true, 0);
        var plan = SurveyChallenges.createPlan(section, 50);
        var result = task(SurveyChallenges.assess(plan, section), SurveyChallenges.Kind.BIODIVERSITY);
        assertEquals(1, result.current());
        assertFalse(result.complete());
    }

    @Test
    void canopyEvidenceDoesNotInventAFifthBiodiversityGroup() {
        var section = profile(bare(50, 3), 1, RiverSection.WOODY | RiverSection.CANOPY, true, 0);
        var plan = SurveyChallenges.createPlan(section, 50);
        assertEquals(1, SurveyChallenges.assess(plan, section).biodiversityGroups());
    }

    @Test
    void aDeepGravelBedIsNotAShallowRiffle() {
        var section = profile(bare(40, 4), 3, 7, true, 0);
        var plan = SurveyChallenges.createPlan(section, 50);
        var tooDeep = new RiverSection(
                section.seed(),
                section.water().stream()
                        .map(c -> new RiverSection.WaterCell(c.pos(), c.pathDistance(), 8, true, 7, false, 0, true))
                        .toList(),
                section.banks(),
                false,
                false,
                200);
        assertFalse(task(SurveyChallenges.assess(plan, tooDeep), SurveyChallenges.Kind.RIFFLE)
                .complete());
    }

    @Test
    void drainedSurveyNeverCompletesAPlan() {
        var section = bare(50, 3);
        var plan = SurveyChallenges.createPlan(section, 50);
        var empty = new RiverSection(section.seed(), List.of(), section.banks(), false, false, 200);
        var result = SurveyChallenges.assess(plan, empty);
        assertEquals(0, result.quality());
        assertFalse(result.complete());
        assertTrue(result.tasks().stream().noneMatch(SurveyChallenges.Task::complete));
    }

    @Test
    void deteriorationRemovesCurrentCompletion() {
        var section = bare(50, 3);
        var plan = SurveyChallenges.createPlan(section, 50);
        assertTrue(SurveyChallenges.assess(plan, improved(section, plan)).complete());
        assertFalse(SurveyChallenges.assess(plan, section).complete());
    }

    @Test
    void tierEligibilityUsesRealMeasuredWaterAndSpan() {
        assertEquals(
                List.of(50, 100, 175, 300),
                java.util.Arrays.stream(RestorationTier.values())
                        .map(RestorationTier::range)
                        .toList());
        assertFalse(RestorationTier.HUGE.eligibility(bare(20, 5)).eligible());
        assertTrue(RestorationTier.MEDIUM.eligibility(bare(80, 3)).eligible());
        assertTrue(RestorationTier.LARGE.eligibility(bare(150, 3)).eligible());
        assertTrue(RestorationTier.HUGE.eligibility(bare(250, 4)).eligible());
    }

    @Test
    void capacityTruncationIsExplicitAndCannotEarnTierEligibility() {
        var section = bare(250, 4);
        var truncated = new RiverSection(
                section.seed(), section.water(), section.banks(), true, false, 100, true, 0, 0, 0, List.of());
        assertFalse(RestorationTier.HUGE.eligibility(truncated).eligible());
        assertTrue(RestorationTier.HUGE.eligibility(truncated).message().contains("capacity"));
    }

    @Test
    void retainedObservationAgeIsNotResetByANewScanTimestamp() {
        var p = new BlockPos(0, 64, 0);
        var section = new RiverSection(
                p,
                List.of(new RiverSection.WaterCell(p, 0, 1, true, 1, false, 0, false, 1000)),
                List.of(new RiverSection.BankCell(p.add(1, 1, 0), 1, false, false, true, 500)),
                false,
                false,
                2000,
                false,
                1,
                1,
                0,
                List.of());
        assertEquals(500, section.oldestObservedAt());
        assertEquals(2000, section.maxObservationAge(2500));
        assertFalse(section.isFreshAt(p, 4, 2500, 1500));
        assertTrue(section.isFreshAt(p, 4, 2500, 3000));
    }

    @Test
    void anUnknownFrontierCannotBeReportedFresh() {
        var section = bare(50, 3);
        var p = section.seed();
        var incomplete = new RiverSection(
                p, section.water(), section.banks(), false, true, 100, false, 0, 0, 1, List.of(p.add(1, 0, 0)));
        assertFalse(incomplete.isFreshAt(p, 4, 100, 6000));
    }
}
