package dev.riversandroots.restoration;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.HabitatPlan;
import dev.riversandroots.restoration.core.PlannedGoal;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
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

/**
 * A chosen size and stable habitat plan persist for each ecosystem; field observations must be surveyed again after
 * loading. The river project keeps the table's original accessors and save keys, so fisheries, beaver site
 * surveys and deliveries always read river evidence, whichever ecosystem the table shows.
 */
public final class RiverSurveyTableBlockEntity extends BlockEntity {
    private final LinkedHashMap<String, SurveyProject> projects = new LinkedHashMap<>();
    private final SurveyProject river;
    /** Saved projects of ecosystems this build does not know, kept verbatim. */
    private final LinkedHashMap<String, NbtCompound> unknownProjects = new LinkedHashMap<>();

    private String selected = Ecosystems.RIVER;
    private boolean defaultEcosystemChosen;
    private long revision;

    public RiverSurveyTableBlockEntity(BlockPos pos, BlockState state) {
        super(RestorationContent.SURVEY_TABLE_ENTITY, pos, state);
        RestorationTier size = RiversAndRoots.CONFIG != null
                ? RestorationTier.fromRange(RiversAndRoots.CONFIG.restorationRange)
                : RestorationTier.SMALL;
        for (var ecosystem : Ecosystems.all()) projects.put(ecosystem.id(), new SurveyProject(this, ecosystem, size));
        river = projects.get(Ecosystems.RIVER);
    }

    /** The river project; the accessors below read it. */
    public SurveyProject river() {
        return river;
    }

    public SurveyProject project(Ecosystem ecosystem) {
        return projects.get(ecosystem.id());
    }

    public Collection<SurveyProject> projects() {
        return Collections.unmodifiableCollection(projects.values());
    }

    /** The project the table's view and tracking currently show. */
    public SurveyProject selected() {
        return projects.getOrDefault(selected, river);
    }

    public void select(Ecosystem ecosystem) {
        defaultEcosystemChosen = true;
        if (!projects.containsKey(ecosystem.id()) || selected.equals(ecosystem.id())) return;
        selected = ecosystem.id();
        revision++;
        markDirty();
    }

    /** Whether this table has never surveyed or planned anything, and no ecosystem has been chosen for it. */
    boolean needsDefaultEcosystem() {
        if (defaultEcosystemChosen || !Ecosystems.RIVER.equals(selected)) return false;
        for (var project : projects.values()) if (project.seed != null || project.plan != null) return false;
        return true;
    }

    void defaultEcosystemChosen() {
        defaultEcosystemChosen = true;
    }

    @Nullable
    public SurveyChallenges.Plan plan() {
        return (SurveyChallenges.Plan) river.plan;
    }

    @Nullable
    public RiverSection section() {
        return (RiverSection) river.section;
    }

    @Nullable
    public SurveyChallenges.Assessment assessment() {
        return (SurveyChallenges.Assessment) river.assessment;
    }

    @Nullable
    public BlockPos seed() {
        return river.seed;
    }

    public int selectedRange() {
        return river.range();
    }

    public RestorationTier tier() {
        return river.size;
    }

    public long revision() {
        return revision;
    }
    /** A display-only field result changed; accepted survey evidence remains untouched. */
    void fieldProgressChanged() {
        revision++;
    }

    public long lastRequest() {
        return river.lastRequest;
    }

    public long acceptedScanDuration() {
        return river.acceptedScanDuration;
    }

    public boolean scanning() {
        return river.scanning;
    }

    public int progress() {
        return river.progress;
    }

    public String message() {
        return river.message;
    }

    public Set<Long> rewardFootprint() {
        return river.rewardFootprint();
    }

    public void selectRange(int range) {
        river.selectSize(RestorationTier.fromRange(range));
    }

    public void beginScan(long now) {
        river.beginScan(now);
    }

    public void scanProgress(int value) {
        river.scanProgress(value);
    }

    public void cancelScan(String reason) {
        river.cancelScan(reason);
    }

    /** Accepts a river survey; the range is the river project's own selected size. */
    public void accept(RiverSection result, int range) {
        river.accept(result);
    }

    public static void tick(World world, BlockPos pos, BlockState state, RiverSurveyTableBlockEntity table) {
        if (!(world instanceof ServerWorld server) || Math.floorMod(world.getTime() + pos.asLong(), 40) != 0) return;
        if (world.getClosestPlayer(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, 80, false) != null)
            RestorationManager.requestSurvey(server, table.selected(), false);
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        nbt.putInt("SurveySchema", 2);
        nbt.putLong("Revision", revision);
        nbt.putInt("SelectedRange", river.range());
        nbt.putLongArray(
                "RewardFootprint",
                river.rewardFootprint.stream().mapToLong(Long::longValue).toArray());
        if (river.seed != null) nbt.putLong("SurveySeed", river.seed.asLong());
        if (!Ecosystems.RIVER.equals(selected)) nbt.putString("Ecosystem", selected);
        writeProjects(nbt);
        if (river.plan == null) return;
        NbtCompound p = writePlan(river.plan);
        p.putInt("Range", river.plan.range());
        nbt.put("Plan", p);
    }

    private static NbtCompound writePlan(HabitatPlan plan) {
        NbtCompound p = new NbtCompound();
        p.putLong("Seed", plan.seed().asLong());
        NbtList goals = new NbtList();
        for (var goal : plan.goals()) {
            NbtCompound g = new NbtCompound();
            g.putString("Key", goal.key());
            g.putString("Kind", goal.taskKind().saveName());
            g.putLong("Anchor", goal.anchor().asLong());
            g.putInt("Radius", goal.radius());
            g.putInt("Required", goal.required());
            goals.add(g);
        }
        p.put("Goals", goals);
        return p;
    }

    /** Projects other than the river, written only when they hold something, so river tables save as before. */
    private void writeProjects(NbtCompound nbt) {
        NbtCompound saved = new NbtCompound();
        for (var project : projects.values()) {
            if (project == river) continue;
            if (project.seed == null
                    && project.plan == null
                    && project.rewardFootprint.isEmpty()
                    && !selected.equals(project.ecosystem().id())) continue;
            NbtCompound p = new NbtCompound();
            p.putString("Tier", project.size.id());
            p.putLongArray(
                    "RewardFootprint",
                    project.rewardFootprint.stream().mapToLong(Long::longValue).toArray());
            if (project.seed != null) p.putLong("Seed", project.seed.asLong());
            if (project.plan != null) p.put("Plan", writePlan(project.plan));
            saved.put(project.ecosystem().id(), p);
        }
        for (var entry : unknownProjects.entrySet())
            if (!saved.contains(entry.getKey()))
                saved.put(entry.getKey(), entry.getValue().copy());
        if (!saved.isEmpty()) nbt.put("Projects", saved);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        for (var project : projects.values()) project.clearForLoad();
        unknownProjects.clear();
        selected = Ecosystems.RIVER;
        revision = Math.max(0, nbt.getLong("Revision"));
        river.size = RestorationTier.SMALL;
        int schema = nbt.getInt("SurveySchema");
        if (schema != 1 && schema != 2) return;
        if (schema == 2) {
            readProjects(nbt.getCompound("Projects"));
            String saved = nbt.getString("Ecosystem");
            if (projects.containsKey(saved)) selected = saved;
            river.size = RestorationTier.fromRange(nbt.getInt("SelectedRange"));
        }
        readRiver(nbt, schema);
    }

    private void readRiver(NbtCompound nbt, int schema) {
        long[] footprint = nbt.getLongArray("RewardFootprint");
        for (int i = 0; i < Math.min(2048, footprint.length); i++) {
            ChunkPos chunk = new ChunkPos(footprint[i]);
            if (Math.abs((long) chunk.x * 16 - pos.getX()) <= river.range() + 48
                    && Math.abs((long) chunk.z * 16 - pos.getZ()) <= river.range() + 48)
                river.rewardFootprint.add(footprint[i]);
        }
        if (nbt.contains("SurveySeed", NbtElement.LONG_TYPE)) {
            BlockPos candidate = BlockPos.fromLong(nbt.getLong("SurveySeed"));
            if (candidate.getSquaredDistance(pos) <= 128 * 128) river.seed = candidate;
        }
        if (!nbt.contains("Plan", NbtElement.COMPOUND_TYPE)) return;
        NbtCompound p = nbt.getCompound("Plan");
        BlockPos candidate = BlockPos.fromLong(p.getLong("Seed"));
        if (candidate.getSquaredDistance(pos) > 128 * 128) return;
        river.seed = candidate;
        river.size = RestorationTier.fromRange(p.getInt("Range"));
        // 1.4 used the same seven goals everywhere. Migrate once to a condition-based plan; actual habitat still
        // counts.
        if (schema == 1) {
            river.message = "This older table will select new local challenges from your existing habitat.";
            return;
        }
        river.plan = readGoals(river, p.getList("Goals", NbtElement.COMPOUND_TYPE));
    }

    private void readProjects(NbtCompound saved) {
        for (String id : saved.getKeys()) {
            if (!saved.contains(id, NbtElement.COMPOUND_TYPE) || Ecosystems.RIVER.equals(id) || id.length() > 64)
                continue;
            NbtCompound p = saved.getCompound(id);
            var ecosystem = Ecosystems.get(id);
            if (ecosystem.isEmpty()) {
                if (unknownProjects.size() < 8) unknownProjects.put(id, p.copy());
                continue;
            }
            SurveyProject project = projects.get(id);
            project.size = RestorationTier.fromId(p.getString("Tier"));
            long[] footprint = p.getLongArray("RewardFootprint");
            for (int i = 0; i < Math.min(2048, footprint.length); i++) {
                ChunkPos chunk = new ChunkPos(footprint[i]);
                if (Math.abs((long) chunk.x * 16 - pos.getX()) <= project.range() + 48
                        && Math.abs((long) chunk.z * 16 - pos.getZ()) <= project.range() + 48)
                    project.rewardFootprint.add(footprint[i]);
            }
            if (p.contains("Seed", NbtElement.LONG_TYPE)) {
                BlockPos candidate = BlockPos.fromLong(p.getLong("Seed"));
                if (candidate.getSquaredDistance(pos) <= 128 * 128) project.seed = candidate;
            }
            if (project.seed == null || !p.contains("Plan", NbtElement.COMPOUND_TYPE)) continue;
            NbtCompound plan = p.getCompound("Plan");
            if (BlockPos.fromLong(plan.getLong("Seed")).equals(project.seed))
                project.plan = readGoals(project, plan.getList("Goals", NbtElement.COMPOUND_TYPE));
        }
    }

    /** A saved plan loads only if every goal is valid; otherwise the project plans again from real habitat. */
    @Nullable
    private static HabitatPlan readGoals(SurveyProject project, NbtList list) {
        if (list.isEmpty() || list.size() > 24) return null;
        var planner = project.ecosystem().planner();
        var goals = new ArrayList<PlannedGoal>();
        var keys = new HashSet<String>();
        BlockPos seed = project.seed;
        int range = project.range();
        for (int i = 0; i < list.size(); i++) {
            NbtCompound g = list.getCompound(i);
            String key = g.getString("Key");
            BlockPos anchor = BlockPos.fromLong(g.getLong("Anchor"));
            long dx = (long) anchor.getX() - seed.getX(), dz = (long) anchor.getZ() - seed.getZ();
            if (key.isEmpty()
                    || key.length() > 80
                    || !keys.add(key)
                    || dx * dx + dz * dz > (long) (range + 16) * (range + 16)
                    || Math.abs(anchor.getY() - seed.getY()) > 320) return null;
            String name = g.getString("Kind");
            var kind = project.ecosystem().taskKinds().stream()
                    .filter(k -> k.saveName().equals(name))
                    .findFirst();
            if (kind.isEmpty()) return null;
            goals.add(planner.goal(key, kind.get(), anchor, g.getInt("Radius"), g.getInt("Required")));
        }
        return planner.plan(seed, range, goals);
    }

    @Override
    public void removeFromCopiedStackNbt(NbtCompound nbt) {
        super.removeFromCopiedStackNbt(nbt);
        for (String key : new String[] {
            "Plan",
            "Revision",
            "SurveySchema",
            "SelectedRange",
            "SurveySeed",
            "RewardFootprint",
            "Ecosystem",
            "Projects"
        }) nbt.remove(key);
    }
}
