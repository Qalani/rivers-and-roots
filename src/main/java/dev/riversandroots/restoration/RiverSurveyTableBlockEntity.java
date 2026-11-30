package dev.riversandroots.restoration;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** A chosen tier and stable habitat plan persist; field observations must be surveyed again after loading. */
public final class RiverSurveyTableBlockEntity extends BlockEntity {
    @Nullable
    private SurveyChallenges.Plan plan;

    @Nullable
    private RiverSection section;

    @Nullable
    private SurveyChallenges.Assessment assessment;

    @Nullable
    private BlockPos seed;

    private int selectedRange = 50;
    private final Set<Long> rewardFootprint = new LinkedHashSet<>();
    private long revision;
    private long lastRequest = -100000;
    private long scanStartedAt = Long.MIN_VALUE, acceptedScanDuration;
    private boolean scanning;
    private int progress;
    private String message = "Choose a project size. This table follows connected freshwater from its bank.";

    public RiverSurveyTableBlockEntity(BlockPos pos, BlockState state) {
        super(RestorationContent.SURVEY_TABLE_ENTITY, pos, state);
        if (RiversAndRoots.CONFIG != null)
            selectedRange = RestorationTier.fromRange(RiversAndRoots.CONFIG.restorationRange)
                    .range();
    }

    @Nullable
    public SurveyChallenges.Plan plan() {
        return plan;
    }

    @Nullable
    public RiverSection section() {
        return section;
    }

    @Nullable
    public SurveyChallenges.Assessment assessment() {
        return assessment;
    }

    @Nullable
    public BlockPos seed() {
        return seed;
    }

    public int selectedRange() {
        return selectedRange;
    }

    public RestorationTier tier() {
        return RestorationTier.fromRange(selectedRange);
    }

    public long revision() {
        return revision;
    }
    /** A display-only field result changed; accepted survey evidence remains untouched. */
    void fieldProgressChanged() {
        revision++;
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

    public void selectRange(int range) {
        selectedRange = RestorationTier.fromRange(range).range();
        plan = null;
        assessment = null;
        scanning = false;
        rewardFootprint.clear();
        progress = 0;
        lastRequest = -100000;
        revision++;
        // Keep the same anchor and observations while expanding; the next scanner clips them to the new range.
        message = "Surveying the " + tier().displayName().toLowerCase()
                + " project before choosing its local improvements.";
        markDirty();
    }

    public void beginScan(long now) {
        scanning = true;
        progress = 0;
        lastRequest = now;
        scanStartedAt = now;
        message = "Following connected water and checking bank planting, depth and cover…";
    }

    public void scanProgress(int value) {
        progress = Math.clamp(value, 0, 99);
    }

    public void cancelScan(String reason) {
        scanning = false;
        message = reason;
        revision++;
    }

    public void accept(RiverSection result, int range) {
        acceptedScanDuration = scanning && scanStartedAt != Long.MIN_VALUE && result.surveyedAt() >= scanStartedAt
                ? result.surveyedAt() - scanStartedAt
                : 0;
        section = result;
        scanning = false;
        progress = 100;
        revision++;
        boolean footprintChanged = false;
        for (var cell : result.water())
            if (rewardFootprint.size() < 2048)
                footprintChanged |= rewardFootprint.add(
                        ChunkPos.toLong(cell.pos().getX() >> 4, cell.pos().getZ() >> 4));
        if (footprintChanged) markDirty();
        if (!result.water().isEmpty() && seed == null) {
            seed = result.seed();
            markDirty();
        }
        if (result.water().size() < 4) {
            assessment = null;
            message =
                    "No connected freshwater at the saved anchor. Place a new table within 12 blocks of exposed water, or restore the water at this table's original anchor.";
            return;
        }
        if (plan == null) {
            var eligibility = tier().eligibility(result);
            if (result.missingColumns() > 0 || result.capacityLimited() || !eligibility.eligible()) {
                assessment = null;
                message = result.missingColumns() > 0
                        ? "Track Survey this reach, close the view and walk along the marked frontier. The table keeps surveyed ground while you explore."
                        : eligibility.message();
                return;
            }
            plan = SurveyChallenges.createPlan(result, selectedRange);
            markDirty();
        }
        assessment = SurveyChallenges.assess(plan, result);
        message = assessment.summary();
        if (result.missingColumns() > 0)
            message += " Some connected ground is still unknown; walk the marked reach to survey it.";
        if (result.retainedWaterCells() > 0) message += " Includes field observations from your recent walk.";
        if (result.capacityLimited()) message += " Survey capacity reached; reduce the project size before claiming.";
    }

    public static void tick(World world, BlockPos pos, BlockState state, RiverSurveyTableBlockEntity table) {
        if (!(world instanceof ServerWorld server) || Math.floorMod(world.getTime() + pos.asLong(), 40) != 0) return;
        if (world.getClosestPlayer(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, 80, false) != null)
            RestorationManager.requestSurvey(server, table, false);
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        nbt.putInt("SurveySchema", 2);
        nbt.putLong("Revision", revision);
        nbt.putInt("SelectedRange", selectedRange);
        nbt.putLongArray(
                "RewardFootprint",
                rewardFootprint.stream().mapToLong(Long::longValue).toArray());
        if (seed != null) nbt.putLong("SurveySeed", seed.asLong());
        if (plan == null) return;
        NbtCompound p = new NbtCompound();
        p.putLong("Seed", plan.seed().asLong());
        p.putInt("Range", plan.range());
        NbtList goals = new NbtList();
        for (var goal : plan.goals()) {
            NbtCompound g = new NbtCompound();
            g.putString("Key", goal.key());
            g.putString("Kind", goal.kind().name());
            g.putLong("Anchor", goal.anchor().asLong());
            g.putInt("Radius", goal.radius());
            g.putInt("Required", goal.required());
            goals.add(g);
        }
        p.put("Goals", goals);
        nbt.put("Plan", p);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        plan = null;
        section = null;
        assessment = null;
        seed = null;
        scanning = false;
        lastRequest = -100000;
        progress = 0;
        scanStartedAt = Long.MIN_VALUE;
        acceptedScanDuration = 0;
        revision = Math.max(0, nbt.getLong("Revision"));
        selectedRange = 50;
        rewardFootprint.clear();
        int schema = nbt.getInt("SurveySchema");
        if (schema != 1 && schema != 2) return;
        if (schema == 2)
            selectedRange =
                    RestorationTier.fromRange(nbt.getInt("SelectedRange")).range();
        long[] footprint = nbt.getLongArray("RewardFootprint");
        for (int i = 0; i < Math.min(2048, footprint.length); i++) {
            ChunkPos chunk = new ChunkPos(footprint[i]);
            if (Math.abs((long) chunk.x * 16 - pos.getX()) <= selectedRange + 48
                    && Math.abs((long) chunk.z * 16 - pos.getZ()) <= selectedRange + 48)
                rewardFootprint.add(footprint[i]);
        }
        if (nbt.contains("SurveySeed", NbtElement.LONG_TYPE)) {
            BlockPos candidate = BlockPos.fromLong(nbt.getLong("SurveySeed"));
            if (candidate.getSquaredDistance(pos) <= 128 * 128) seed = candidate;
        }
        if (!nbt.contains("Plan", NbtElement.COMPOUND_TYPE)) return;
        NbtCompound p = nbt.getCompound("Plan");
        BlockPos candidate = BlockPos.fromLong(p.getLong("Seed"));
        if (candidate.getSquaredDistance(pos) > 128 * 128) return;
        seed = candidate;
        selectedRange = RestorationTier.fromRange(p.getInt("Range")).range();
        // 1.4 used the same seven goals everywhere. Migrate once to a condition-based plan; actual habitat still
        // counts.
        if (schema == 1) {
            message = "This older table will select new local challenges from your existing habitat.";
            return;
        }
        NbtList list = p.getList("Goals", NbtElement.COMPOUND_TYPE);
        if (list.isEmpty() || list.size() > 24) return;
        var goals = new ArrayList<SurveyChallenges.Goal>();
        var keys = new HashSet<String>();
        try {
            for (int i = 0; i < list.size(); i++) {
                NbtCompound g = list.getCompound(i);
                String key = g.getString("Key");
                BlockPos anchor = BlockPos.fromLong(g.getLong("Anchor"));
                long dx = (long) anchor.getX() - seed.getX(), dz = (long) anchor.getZ() - seed.getZ();
                if (key.isEmpty()
                        || key.length() > 80
                        || !keys.add(key)
                        || dx * dx + dz * dz > (long) (selectedRange + 16) * (selectedRange + 16)
                        || Math.abs(anchor.getY() - seed.getY()) > 320) return;
                goals.add(new SurveyChallenges.Goal(
                        key,
                        SurveyChallenges.Kind.valueOf(g.getString("Kind")),
                        anchor,
                        g.getInt("Radius"),
                        g.getInt("Required")));
            }
            plan = new SurveyChallenges.Plan(seed, selectedRange, goals);
        } catch (IllegalArgumentException invalid) {
            plan = null;
        }
    }

    @Override
    public void removeFromCopiedStackNbt(NbtCompound nbt) {
        super.removeFromCopiedStackNbt(nbt);
        for (String key :
                new String[] {"Plan", "Revision", "SurveySchema", "SelectedRange", "SurveySeed", "RewardFootprint"})
            nbt.remove(key);
    }
}
