package dev.riversandroots.restoration.river;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.content.WetlandContent;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.restoration.RestorationCredit;
import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.core.CreditPolicy;
import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.EvidencePart;
import dev.riversandroots.restoration.core.FieldOverlay;
import dev.riversandroots.restoration.core.HabitatAssessment;
import dev.riversandroots.restoration.core.HabitatColumn;
import dev.riversandroots.restoration.core.HabitatForm;
import dev.riversandroots.restoration.core.HabitatPlan;
import dev.riversandroots.restoration.core.HabitatScanner;
import dev.riversandroots.restoration.core.HabitatScorer;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.core.PlannedGoal;
import dev.riversandroots.restoration.core.SurveyStyle;
import dev.riversandroots.restoration.core.TaskKind;
import dev.riversandroots.restoration.core.TaskPlanner;
import dev.riversandroots.restoration.core.TierSpec;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import dev.riversandroots.restoration.survey.TaskRewardEvidence;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import org.jetbrains.annotations.Nullable;

/**
 * Rivers as the first restorable ecosystem. Every method delegates to the river code that existed before
 * restoration was generalised, so river scores, plans, receipts and messages are unchanged.
 */
public final class RiverEcosystem implements Ecosystem, HabitatScorer, TaskPlanner {
    public static final RiverEcosystem INSTANCE = new RiverEcosystem();

    /** Fifty observed water-column quality points earn one Mark; a river chunk counts up to 256 columns. */
    public static final CreditPolicy CREDIT = RestorationCredit.RIVER;

    private static final int RIVER_COLOUR = 0x68D5D0;
    private static final SurveyStyle STYLE = new SurveyStyle(
            "RIVER SURVEY",
            "water blocks",
            RIVER_COLOUR,
            true,
            "River",
            "Choose a project size. This table follows connected freshwater from its bank.",
            "Following connected water and checking bank planting, depth and cover…",
            "No connected freshwater at the saved anchor. Place a new table within 12 blocks of exposed water, or restore the water at this table's original anchor.",
            "Other river surveys are running. This table will try again shortly.",
            "Survey this reach",
            "Track this task, close the camera and walk along the highlighted connected river frontier. Surveyed sections stay recorded while you explore. ",
            "Track Survey this reach, close the view and walk along the marked frontier. The table keeps surveyed ground while you explore.",
            RIVER_COLOUR,
            "Each local task pays 5 Marks automatically once; A living river reach pays 10. Collect any quality-uplift bonus separately. The first 10 earned Marks also grant a Beaver Forage Bundle.",
            "Finish surveying the selected reach before claiming. ",
            "Revisit older parts of the reach, then refresh. Field evidence must be recent; time spent running the survey is allowed.");

    private static final List<TaskKind> KINDS = Arrays.stream(SurveyChallenges.Kind.values())
            .map(SurveyChallenges.Kind::taskKind)
            .toList();

    private RiverEcosystem() {}

    @Override
    public String id() {
        return Ecosystems.RIVER;
    }

    @Override
    public String title() {
        return "River";
    }

    @Override
    public HabitatScorer scorer() {
        return this;
    }

    @Override
    public TaskPlanner planner() {
        return this;
    }

    @Override
    public CreditPolicy credit() {
        return CREDIT;
    }

    @Override
    public SurveyStyle style() {
        return STYLE;
    }

    @Override
    public TierSpec tier(RestorationTier size) {
        return new TierSpec(
                size,
                size.range(),
                size.goalBudget(),
                size.maxWaterCells(),
                size.minSpan(),
                size.minWater(),
                70 + size.ordinal() * 3);
    }

    @Override
    public RestorationTier.Eligibility eligibility(RestorationTier size, HabitatSection section) {
        return size.eligibility(river(section));
    }

    @Override
    public List<TaskKind> taskKinds() {
        return KINDS;
    }

    @Override
    public HabitatScanner newSurvey(
            ServerWorld world,
            BlockPos table,
            @Nullable BlockPos previousSeed,
            int range,
            @Nullable HabitatSection previous) {
        return new ConnectedRiverScanner(world, table, previousSeed, range, (RiverSection) previous);
    }

    @Override
    @Nullable
    public PatchRegistration register(
            ServerWorld world, HabitatSection section, ChunkPos chunk, List<? extends HabitatColumn> cells) {
        var generated = RiverEcology.generatedBaseline(world, chunk);
        int generatedQuality =
                generated.map(RiverEcology.GeneratedBaseline::quality).orElse(-1);
        int generatedWater =
                generated.map(RiverEcology.GeneratedBaseline::waterColumns).orElse(-1);
        for (var cell : cells)
            if (cell.generatedBaselineQuality() >= 0) {
                generatedQuality = Math.max(generatedQuality, cell.generatedBaselineQuality());
                generatedWater = Math.max(generatedWater, cell.generatedColumns());
            }
        // A boundary slice cannot stand in for a whole generated patch reference.
        if (generatedWater > cells.size()) return null;
        int current = patchQuality(section, chunk, cells);
        return new PatchRegistration(Math.max(current, generatedQuality), cells);
    }

    @Override
    public int patchQuality(HabitatSection section, ChunkPos chunk, List<? extends HabitatColumn> registered) {
        var source = river(section);
        long key = chunk.toLong();
        var banks = source.banks().stream()
                .filter(b -> ChunkPos.toLong(b.pos().getX() >> 4, b.pos().getZ() >> 4) == key)
                .toList();
        var water = registered.stream().map(c -> (RiverSection.WaterCell) c).toList();
        return RiverEcology.patchQuality(
                new RiverSection(source.seed(), water, banks, false, false, source.surveyedAt()), chunk);
    }

    @Override
    public FieldOverlay newFieldOverlay() {
        return new RiverFieldOverlay();
    }

    @Override
    public void captureGeneratedBaseline(ServerWorld world, Chunk chunk) {
        RiverEcology.captureGeneratedBaseline(world, chunk);
    }

    @Override
    public void projectCompleted(ServerPlayerEntity player, boolean marksAwarded) {
        ItemStack plaque = new ItemStack(WetlandContent.RIVER_STEWARD_PLAQUE.asItem());
        if (!player.getInventory().insertStack(plaque)) player.dropItem(plaque, false);
        for (String name : List.of("field_notes", "green_banks", "open_channel", "living_river")) {
            var advancement = player.getServer().getAdvancementLoader().get(RiversAndRoots.id("restoration/" + name));
            if (advancement != null) player.getAdvancementTracker().grantCriterion(advancement, "complete");
        }
        if (!marksAwarded)
            player.sendMessage(
                    Text.literal(
                            "Restoration plan complete. Your River Steward Plaque is ready; previously earned Marks remain in your balance."),
                    false);
    }

    // Scoring

    @Override
    public int quality(HabitatSection section) {
        return RiverEcology.quality(river(section));
    }

    @Override
    public int patchQuality(HabitatSection section, ChunkPos patch) {
        return RiverEcology.patchQuality(river(section), patch);
    }

    @Override
    public HabitatForm dominantForm(HabitatSection section) {
        return RiverEcology.dominantForm(river(section));
    }

    // Planning

    @Override
    public HabitatPlan createPlan(HabitatSection section, int range) {
        return SurveyChallenges.createPlan(river(section), range);
    }

    @Override
    public HabitatAssessment assess(HabitatPlan plan, HabitatSection section) {
        return SurveyChallenges.assess((SurveyChallenges.Plan) plan, river(section));
    }

    @Override
    public HabitatPlan plan(BlockPos seed, int range, List<PlannedGoal> goals) {
        return new SurveyChallenges.Plan(
                seed, range, goals.stream().map(g -> (SurveyChallenges.Goal) g).toList());
    }

    @Override
    public PlannedGoal goal(String key, TaskKind kind, BlockPos anchor, int radius, int required) {
        return new SurveyChallenges.Goal(key, SurveyChallenges.Kind.of(kind), anchor, radius, required);
    }

    @Override
    public TaskEvidence evidence(HabitatSection section) {
        return new TaskRewardEvidence(river(section));
    }

    @Override
    public int newContribution(TaskKind kind, List<? extends EvidencePart> parts, Predicate<BlockPos> paid) {
        return TaskRewardEvidence.newContribution(SurveyChallenges.Kind.of(kind), parts, paid);
    }

    @Override
    public int requiredEvidence(PlannedGoal goal, TierSpec tier) {
        return goal.taskKind().wholeHabitat() ? tier.minColumns() : goal.required();
    }

    private static RiverSection river(HabitatSection section) {
        return (RiverSection) section;
    }
}
