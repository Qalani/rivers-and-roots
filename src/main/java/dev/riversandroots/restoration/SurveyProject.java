package dev.riversandroots.restoration;

import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.HabitatAssessment;
import dev.riversandroots.restoration.core.HabitatPlan;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.core.TierSpec;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * One ecosystem's project on a survey table: its size, anchor, stable plan, latest accepted survey and reward
 * footprint. A table holds one per ecosystem; the river project is the table's original state.
 */
public final class SurveyProject {
    private final RiverSurveyTableBlockEntity table;
    private final Ecosystem ecosystem;

    @Nullable
    HabitatPlan plan;

    @Nullable
    HabitatSection section;

    @Nullable
    HabitatAssessment assessment;

    @Nullable
    BlockPos seed;

    RestorationTier size;
    final Set<Long> rewardFootprint = new LinkedHashSet<>();
    long lastRequest = -100000;
    long scanStartedAt = Long.MIN_VALUE, acceptedScanDuration;
    boolean scanning;
    int progress;
    String message;

    SurveyProject(RiverSurveyTableBlockEntity table, Ecosystem ecosystem, RestorationTier size) {
        this.table = table;
        this.ecosystem = ecosystem;
        this.size = size;
        this.message = ecosystem.style().idleMessage();
    }

    public RiverSurveyTableBlockEntity table() {
        return table;
    }

    public Ecosystem ecosystem() {
        return ecosystem;
    }

    @Nullable
    public World world() {
        return table.getWorld();
    }

    public BlockPos pos() {
        return table.getPos();
    }

    @Nullable
    public HabitatPlan plan() {
        return plan;
    }

    @Nullable
    public HabitatSection section() {
        return section;
    }

    @Nullable
    public HabitatAssessment assessment() {
        return assessment;
    }

    @Nullable
    public BlockPos seed() {
        return seed;
    }

    public RestorationTier size() {
        return size;
    }

    public TierSpec tier() {
        return ecosystem.tier(size);
    }

    public int range() {
        return tier().range();
    }

    /** The table's revision: any project's change refreshes the table's open views. */
    public long revision() {
        return table.revision();
    }

    public long lastRequest() {
        return lastRequest;
    }

    public long acceptedScanDuration() {
        return acceptedScanDuration;
    }

    public boolean scanning() {
        return scanning;
    }

    public int progress() {
        return progress;
    }

    public String message() {
        return message;
    }

    public Set<Long> rewardFootprint() {
        return Set.copyOf(rewardFootprint);
    }

    public RestorationTier.Eligibility eligibility(HabitatSection evidence) {
        return ecosystem.eligibility(size, evidence);
    }

    /** A display-only field result changed; accepted survey evidence remains untouched. */
    void fieldProgressChanged() {
        table.fieldProgressChanged();
    }

    public void selectSize(RestorationTier next) {
        size = next;
        plan = null;
        assessment = null;
        scanning = false;
        rewardFootprint.clear();
        progress = 0;
        lastRequest = -100000;
        table.fieldProgressChanged();
        // Keep the same anchor and observations while expanding; the next scanner clips them to the new range.
        message = "Surveying the " + size.displayName().toLowerCase()
                + " project before choosing its local improvements.";
        table.markDirty();
    }

    public void beginScan(long now) {
        scanning = true;
        progress = 0;
        lastRequest = now;
        scanStartedAt = now;
        message = ecosystem.style().scanningMessage();
    }

    public void scanProgress(int value) {
        progress = Math.clamp(value, 0, 99);
    }

    public void cancelScan(String reason) {
        scanning = false;
        message = reason;
        table.fieldProgressChanged();
    }

    public void accept(HabitatSection result) {
        acceptedScanDuration = scanning && scanStartedAt != Long.MIN_VALUE && result.surveyedAt() >= scanStartedAt
                ? result.surveyedAt() - scanStartedAt
                : 0;
        section = result;
        scanning = false;
        progress = 100;
        table.fieldProgressChanged();
        boolean footprintChanged = false;
        for (var cell : result.columns())
            if (rewardFootprint.size() < 2048)
                footprintChanged |= rewardFootprint.add(
                        ChunkPos.toLong(cell.pos().getX() >> 4, cell.pos().getZ() >> 4));
        if (footprintChanged) table.markDirty();
        if (!result.columns().isEmpty() && seed == null) {
            seed = result.seed();
            table.markDirty();
        }
        if (result.columns().size() < 4) {
            assessment = null;
            message = ecosystem.style().noHabitatMessage();
            return;
        }
        if (plan == null) {
            var eligibility = eligibility(result);
            if (result.missingColumns() > 0 || result.capacityLimited() || !eligibility.eligible()) {
                assessment = null;
                message = result.missingColumns() > 0
                        ? ecosystem.style().incompleteSurveyMessage()
                        : eligibility.message();
                return;
            }
            plan = ecosystem.planner().createPlan(result, range());
            table.markDirty();
        }
        assessment = ecosystem.planner().assess(plan, result);
        message = assessment.summary();
        if (result.missingColumns() > 0)
            message += " Some connected ground is still unknown; walk the marked reach to survey it.";
        if (result.retainedColumns() > 0) message += " Includes field observations from your recent walk.";
        if (result.capacityLimited()) message += " Survey capacity reached; reduce the project size before claiming.";
    }

    /** Forgets everything but the size, as loading a table does; observations must be surveyed again. */
    void clearForLoad() {
        plan = null;
        section = null;
        assessment = null;
        seed = null;
        scanning = false;
        lastRequest = -100000;
        progress = 0;
        scanStartedAt = Long.MIN_VALUE;
        acceptedScanDuration = 0;
        rewardFootprint.clear();
    }
}
