package dev.riversandroots.restoration.woodland;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.core.CreditPolicy;
import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.FieldOverlay;
import dev.riversandroots.restoration.core.HabitatColumn;
import dev.riversandroots.restoration.core.HabitatForm;
import dev.riversandroots.restoration.core.HabitatScanner;
import dev.riversandroots.restoration.core.HabitatScorer;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.core.SurveyStyle;
import dev.riversandroots.restoration.core.TaskKind;
import dev.riversandroots.restoration.core.TaskPlanner;
import dev.riversandroots.restoration.core.TierSpec;
import java.util.Arrays;
import java.util.List;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import org.jetbrains.annotations.Nullable;

/** Woodland, the second restorable ecosystem: surveyed over a two-column cell lattice and paid per cell. */
public final class WoodlandEcosystem implements Ecosystem, HabitatScorer {
    public static final String ID = "woodland";
    public static final WoodlandEcosystem INSTANCE = new WoodlandEcosystem();

    /**
     * 150 woodland cell-quality points earn one Mark (provisional; see the design document). A chunk has 128 cells,
     * each of two block columns, and a missing cell counts as quality 0 rather than zeroing its patch.
     */
    public static final int UNITS_PER_MARK = 150;

    public static final CreditPolicy CREDIT = new CreditPolicy(UNITS_PER_MARK, 128, false, 2);

    private static final int OUTLINE = 0x6FBF4A;
    private static final SurveyStyle STYLE = new SurveyStyle(
            "WOODLAND SURVEY",
            "woodland cells",
            OUTLINE,
            false,
            "Woodland",
            "Choose a project size. This table surveys the wood around it.",
            "Reading the canopy, shrubs, dead wood and edges of the wood…",
            "No woodland canopy at the saved anchor. Place a new table within 12 blocks of tree canopy, or regrow the trees at this table's original anchor.",
            "Other surveys are running. This table will try again shortly.",
            "Survey this wood",
            "Track this task, close the camera and walk to the highlighted unknown parts of the wood. Surveyed ground stays recorded while you explore. ",
            "Track Survey this wood, close the view and walk to the marked unknown ground. The table keeps surveyed ground while you explore.",
            0x9BD36C,
            "Each local task pays 5 Marks automatically once; A living wood pays 10. Collect any quality-uplift bonus separately. Uplift is paid only for woodland that was here before the work, never for new woodland on open grassland.",
            "Finish surveying the selected wood before claiming. ",
            "Revisit older parts of the wood, then refresh. Field evidence must be recent; time spent running the survey is allowed.");

    private static final List<TaskKind> KINDS = Arrays.stream(WoodlandPlanner.Kind.values())
            .map(WoodlandPlanner.Kind::taskKind)
            .toList();

    private WoodlandEcosystem() {}

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String title() {
        return "Woodland";
    }

    @Override
    public HabitatScorer scorer() {
        return this;
    }

    @Override
    public TaskPlanner planner() {
        return WoodlandPlanner.INSTANCE;
    }

    @Override
    public CreditPolicy credit() {
        return CREDIT;
    }

    @Override
    public SurveyStyle style() {
        return STYLE;
    }

    /** A wood is an area, so woodland ranges are far shorter than river ranges. Targets match the river's. */
    @Override
    public TierSpec tier(RestorationTier size) {
        return switch (size) {
            case SMALL -> new TierSpec(size, 24, 5, 1536, 12, 300, 70);
            case MEDIUM -> new TierSpec(size, 36, 8, 3072, 20, 900, 73);
            case LARGE -> new TierSpec(size, 48, 12, 4096, 28, 1800, 76);
            case HUGE -> new TierSpec(size, 64, 16, 7168, 40, 3200, 79);
        };
    }

    @Override
    public RestorationTier.Eligibility eligibility(RestorationTier size, HabitatSection section) {
        var tier = tier(size);
        int span = section.maxPathDistance(), cells = section.columns().size();
        boolean eligible = span >= tier.minSpan() && cells >= tier.minColumns() && !section.capacityLimited();
        String message = section.capacityLimited()
                ? "This survey reached its explicit safety capacity; choose a smaller size."
                : eligible
                        ? size.displayName() + " wood measured: " + span + " blocks across and " + cells
                                + " woodland cells."
                        : size.displayName() + " needs woodland reaching at least " + tier.minSpan()
                                + " blocks from the table and " + tier.minColumns()
                                + " connected woodland cells. Current: " + span + " / " + cells
                                + ". Explore the missing wood or select a smaller size.";
        return new RestorationTier.Eligibility(eligible, message, span, cells, tier.minSpan(), tier.minColumns());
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
        var size = RestorationTier.fromId(WoodlandPlanner.sizeIndex(range));
        return new WoodlandScanner(
                world, table, previousSeed, range, tier(size).maxColumns(), (WoodlandSection) previous);
    }

    /**
     * A patch registers once its eligible cells are all measured now. The mask is the live, eligible cells; the
     * baseline is the higher of the generated and the live quality.
     */
    @Override
    @Nullable
    public PatchRegistration register(
            ServerWorld world, HabitatSection section, ChunkPos chunk, List<? extends HabitatColumn> cells) {
        var woodland = (WoodlandSection) section;
        int generatedQuality = -1, generatedCells = -1;
        for (var cell : woodland.cells())
            if (WoodlandEcology.inChunk(cell.pos(), chunk) && cell.generatedBaselineQuality() >= 0) {
                generatedQuality = Math.max(generatedQuality, cell.generatedBaselineQuality());
                generatedCells = Math.max(generatedCells, cell.generatedColumns());
            }
        if (generatedCells >= 0) {
            // Every cell of the generated wood must still be measured as woodland: a felled wood cannot register.
            long covered = woodland.cells().stream()
                    .filter(c -> WoodlandEcology.inChunk(c.pos(), chunk) && c.eligible())
                    .count();
            if (generatedCells == 0 || covered < generatedCells) return null;
        }
        var mask = cells.stream()
                .map(c -> (WoodlandSection.Cell) c)
                .filter(WoodlandSection.Cell::eligible)
                .toList();
        if (mask.isEmpty()) return null;
        int current = patchQuality(section, chunk, mask);
        return new PatchRegistration(Math.max(current, generatedQuality), mask);
    }

    @Override
    public int patchQuality(HabitatSection section, ChunkPos chunk, List<? extends HabitatColumn> registered) {
        var woodland = (WoodlandSection) section;
        var cells = registered.stream().map(c -> (WoodlandSection.Cell) c).toList();
        return WoodlandEcology.quality(WoodlandEcology.clip(woodland, chunk, cells));
    }

    @Override
    public FieldOverlay newFieldOverlay() {
        return new WoodlandFieldOverlay();
    }

    @Override
    public void captureGeneratedBaseline(ServerWorld world, Chunk chunk) {
        WoodlandEcology.captureGeneratedBaseline(world, chunk);
    }

    @Override
    public void projectCompleted(ServerPlayerEntity player, boolean marksAwarded) {
        for (String name : List.of("field_notes", "living_wood")) {
            var advancement = player.getServer().getAdvancementLoader().get(RiversAndRoots.id("restoration/" + name));
            if (advancement != null) player.getAdvancementTracker().grantCriterion(advancement, "complete");
        }
        if (!marksAwarded)
            player.sendMessage(
                    Text.literal("Woodland restoration plan complete. Previously earned Marks remain in your balance."),
                    false);
    }

    // Scoring

    @Override
    public int quality(HabitatSection section) {
        return WoodlandEcology.quality((WoodlandSection) section);
    }

    @Override
    public int patchQuality(HabitatSection section, ChunkPos patch) {
        return WoodlandEcology.patchQuality((WoodlandSection) section, patch);
    }

    @Override
    public HabitatForm dominantForm(HabitatSection section) {
        return WoodlandEcology.dominantForm((WoodlandSection) section);
    }
}
