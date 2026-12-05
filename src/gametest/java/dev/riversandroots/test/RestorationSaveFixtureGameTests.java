package dev.riversandroots.test;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.ecology.RiverForm;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import java.util.Set;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.attachment.AttachmentRegistryImpl;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.storage.StorageKey;

/**
 * Saved survey tables and chunks written before restoration was generalised beyond rivers must load and save back
 * unchanged. The table is detached from the world at a fixed position, so its saved positions never depend on
 * where the test runs.
 */
public final class RestorationSaveFixtureGameTests implements FabricGameTest {
    private static final BlockPos TABLE = new BlockPos(1000, 64, 2000);
    private static final String SCHEMA_TWO = "survey_table_schema2.snbt";
    private static final String SCHEMA_ONE_MIGRATED = "survey_table_schema1_migrated.snbt";

    private static RiverSurveyTableBlockEntity detachedTable() {
        return new RiverSurveyTableBlockEntity(TABLE, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
    }

    private static NbtCompound plan(BlockPos seed, int range, boolean everyKind) {
        NbtCompound plan = new NbtCompound();
        plan.putLong("Seed", seed.asLong());
        plan.putInt("Range", range);
        NbtList goals = new NbtList();
        int n = 0;
        for (var kind : SurveyChallenges.Kind.values()) {
            if (!everyKind && n > 2) break;
            BlockPos anchor = seed.add(n * 9 - 40, n % 3 - 1, 30 - n * 7);
            NbtCompound goal = new NbtCompound();
            goal.putString(
                    "Key",
                    kind == SurveyChallenges.Kind.BALANCE
                            ? "living_reach"
                            : kind.name().toLowerCase() + "_" + anchor.getX() + "_" + anchor.getZ());
            goal.putString("Kind", kind.name());
            goal.putLong("Anchor", anchor.asLong());
            goal.putInt("Radius", 3 + n);
            goal.putInt("Required", 1 + n * 3);
            goals.add(goal);
            n++;
        }
        plan.put("Goals", goals);
        return plan;
    }

    private static NbtCompound schemaTwoSample() {
        BlockPos seed = TABLE.add(5, -2, 7);
        NbtCompound nbt = new NbtCompound();
        nbt.putInt("SurveySchema", 2);
        nbt.putLong("Revision", 17);
        nbt.putInt("SelectedRange", 175);
        ChunkPos home = new ChunkPos(TABLE);
        nbt.putLongArray("RewardFootprint", new long[] {
            home.toLong(),
            ChunkPos.toLong(home.x + 1, home.z),
            ChunkPos.toLong(home.x - 3, home.z + 2),
            ChunkPos.toLong(home.x + 10, home.z - 9)
        });
        nbt.putLong("SurveySeed", seed.asLong());
        nbt.put("Plan", plan(seed, 175, true));
        return nbt;
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void aSchemaTwoSurveyTableLoadsAndSavesUnchanged(TestContext context) {
        var lookup = context.getWorld().getRegistryManager();
        NbtCompound input = SaveFixtures.updating() ? schemaTwoSample() : SaveFixtures.read(SCHEMA_TWO);
        var table = detachedTable();
        table.read(input, lookup);
        NbtCompound saved = table.createNbt(lookup);
        if (SaveFixtures.updating()) SaveFixtures.write(SCHEMA_TWO, saved);
        else context.assertTrue(input.equals(saved), "Saving a loaded table must reproduce it exactly: " + saved);
        context.assertTrue(table.plan() != null, "The saved plan loads");
        context.assertTrue(
                table.plan().goals().size() == SurveyChallenges.Kind.values().length,
                "Every river task kind loads from its saved name");
        context.assertTrue(table.selectedRange() == 175, "Large stays selected");
        context.assertTrue(table.seed().equals(TABLE.add(5, -2, 7)), "The survey seed loads");
        context.assertTrue(table.rewardFootprint().size() == 4, "The reward footprint loads");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void aSchemaOneSurveyTableStillMigratesToNewChallenges(TestContext context) {
        var lookup = context.getWorld().getRegistryManager();
        BlockPos seed = TABLE.add(-6, 0, 4);
        NbtCompound legacy = new NbtCompound();
        legacy.putInt("SurveySchema", 1);
        legacy.putLong("Revision", 3);
        legacy.putLong("SurveySeed", seed.asLong());
        legacy.put("Plan", plan(seed, 100, false));
        var table = detachedTable();
        table.read(legacy, lookup);
        NbtCompound saved = table.createNbt(lookup);
        if (SaveFixtures.updating()) SaveFixtures.write(SCHEMA_ONE_MIGRATED, saved);
        else
            context.assertTrue(
                    SaveFixtures.read(SCHEMA_ONE_MIGRATED).equals(saved),
                    "A schema 1 table must migrate as before: " + saved);
        context.assertTrue(table.plan() == null, "Schema 1 plans are replaced by condition-based challenges");
        context.assertTrue(table.seed().equals(seed), "The legacy survey seed is kept");
        context.assertTrue(table.selectedRange() == 100, "The legacy range is kept");
        context.assertTrue(table.message().contains("older table"), "The player is told why the plan changes");

        var fresh = detachedTable();
        NbtCompound empty = fresh.createNbt(lookup);
        context.assertTrue(
                empty.getKeys().equals(Set.of("SurveySchema", "Revision", "SelectedRange", "RewardFootprint"))
                        && empty.getInt("SurveySchema") == 2
                        && empty.getLongArray("RewardFootprint").length == 0,
                "A fresh table saves only its schema, revision, size and empty footprint: " + empty);
        context.complete();
    }

    /** A project saved by an ecosystem this build does not know is kept exactly, beside the river's records. */
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void aTableKeepsAProjectOfAnEcosystemItDoesNotKnow(TestContext context) {
        var lookup = context.getWorld().getRegistryManager();
        var reference = detachedTable();
        reference.read(schemaTwoSample(), lookup);
        NbtCompound riverOnly = reference.createNbt(lookup);
        context.assertTrue(
                !riverOnly.contains("Projects") && !riverOnly.contains("Ecosystem"),
                "A river-only table writes no other projects and no selection: " + riverOnly);

        BlockPos seed = TABLE.add(3, 1, -4);
        NbtCompound moorland = new NbtCompound();
        moorland.putString("Tier", "medium");
        moorland.putLongArray("RewardFootprint", new long[] {new ChunkPos(TABLE).toLong()});
        moorland.putLong("Seed", seed.asLong());
        NbtCompound plan = new NbtCompound();
        plan.putLong("Seed", seed.asLong());
        NbtList goals = new NbtList();
        NbtCompound goal = new NbtCompound();
        goal.putString("Key", "bog_pool_1_2");
        goal.putString("Kind", "moorland:bog_pool");
        goal.putLong("Anchor", seed.add(4, 0, 4).asLong());
        goal.putInt("Radius", 4);
        goal.putInt("Required", 6);
        goals.add(goal);
        plan.put("Goals", goals);
        moorland.put("Plan", plan);
        moorland.putString("AddedLater", "kept");
        NbtCompound projects = new NbtCompound();
        projects.put("moorland", moorland);
        projects.put("river", new NbtCompound());
        NbtCompound input = riverOnly.copy();
        input.put("Projects", projects);
        input.putString("Ecosystem", "moorland");

        var table = detachedTable();
        table.read(input, lookup);
        context.assertTrue(table.selected() == table.river(), "An unknown selection falls back to the river");
        context.assertTrue(
                table.projects().size() == Ecosystems.all().size()
                        && table.projects().stream()
                                .noneMatch(p -> p.ecosystem().id().equals("moorland")),
                "Only this build's ecosystems have projects");
        NbtCompound saved = table.createNbt(lookup);
        NbtCompound expected = new NbtCompound();
        expected.put("moorland", moorland);
        context.assertTrue(
                expected.equals(saved.getCompound("Projects")),
                "The unknown project is saved exactly as loaded: " + saved.getCompound("Projects"));
        context.assertTrue(!saved.contains("Ecosystem"), "The river is selected and needs no saved selection");
        saved.remove("Projects");
        context.assertTrue(riverOnly.equals(saved), "The river project is unchanged: " + saved);
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    @SuppressWarnings("unchecked")
    public void aGeneratedRiverBaselineSurvivesAChunkSaveAndLoad(TestContext context) {
        var world = context.getWorld();
        var chunk = world.getWorldChunk(context.getAbsolutePos(BlockPos.ORIGIN));
        var type = (AttachmentType<RiverEcology.GeneratedBaseline>)
                AttachmentRegistryImpl.get(RiversAndRoots.id("generated_river_baseline"));
        context.assertTrue(type != null, "The generated river baseline attachment is registered");
        var previous = chunk.getAttached(type);
        var baseline = new RiverEcology.GeneratedBaseline(1, 63, 117, RiverForm.WETLAND);
        try {
            chunk.setAttached(type, baseline);
            NbtCompound saved = ChunkSerializer.serialize(world, chunk);
            NbtCompound expected = new NbtCompound();
            expected.putInt("version", 1);
            expected.putInt("quality", 63);
            expected.putInt("water_columns", 117);
            expected.putString("form", "wetland");
            NbtCompound stored = saved.getCompound(AttachmentTarget.NBT_ATTACHMENT_KEY)
                    .getCompound("riversandroots:generated_river_baseline");
            context.assertTrue(expected.equals(stored), "The baseline keeps its saved chunk layout: " + stored);
            var loaded = ChunkSerializer.deserialize(
                    world,
                    world.getPointOfInterestStorage(),
                    new StorageKey("fixture", world.getRegistryKey(), "chunk"),
                    chunk.getPos(),
                    saved);
            context.assertTrue(
                    RiverEcology.generatedBaseline(loaded).equals(java.util.Optional.of(baseline)),
                    "A reloaded chunk keeps its generated river baseline");
        } finally {
            if (previous == null) chunk.removeAttached(type);
            else chunk.setAttached(type, previous);
        }
        context.complete();
    }
}
