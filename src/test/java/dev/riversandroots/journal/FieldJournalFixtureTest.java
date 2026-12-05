package dev.riversandroots.journal;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.NbtFixtures;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtLongArray;
import net.minecraft.nbt.NbtString;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

/**
 * A field journal saved before restoration was generalised beyond rivers must load with the same wallet,
 * baselines, paid units, receipts, history and project, and must save back unchanged.
 */
final class FieldJournalFixtureTest {
    private static final String FIXTURE = "field_journal_schema1.snbt";
    static final UUID KEEPER = UUID.fromString("6f1d0c1e-2a3b-4c5d-8e9f-0a1b2c3d4e5f");
    static final UUID NEWCOMER = UUID.fromString("0b7e8a12-55c4-4d3e-9a10-7c6b5a493827");
    static final String OVERWORLD = "minecraft:overworld";
    static final List<String> RIVER_KINDS = List.of(
            "CHANNEL",
            "BIODIVERSITY",
            "RIFFLE",
            "DEEP_REFUGE",
            "SIDE_POOL",
            "BRUSHWOOD",
            "BALANCE",
            "AQUATIC_PLANTS",
            "FLOWER_BANK",
            "CANOPY",
            "PLANTED_MARGIN");

    @Test
    void aSchemaOneJournalLoadsAndSavesUnchanged() {
        if (NbtFixtures.updating()) {
            NbtFixtures.write(FIXTURE, FieldJournalState.readNbt(sample(), null).writeNbt(new NbtCompound(), null));
            return;
        }
        NbtCompound fixture = NbtFixtures.read(FIXTURE);
        NbtCompound saved = FieldJournalState.readNbt(fixture, null).writeNbt(new NbtCompound(), null);
        assertEquals(fixture, saved, "Saving a loaded journal must reproduce it exactly");
    }

    @Test
    void aSchemaOneJournalKeepsEveryRestorationRecord() {
        var state = FieldJournalState.readNbt(NbtFixtures.read(FIXTURE), null);
        var notes = state.existing(KEEPER);
        assertNotNull(notes);
        assertEquals(1234, notes.restorationMarks);
        assertEquals(5678, notes.restorationMarksEarned);
        assertEquals(37, notes.restorationCreditRemainder);
        assertEquals(List.of("heron", "beaver", "water_vole"), List.copyOf(notes.discoveries));
        assertEquals(2, notes.completedSites.size());
        assertEquals(5, notes.restorationRewards.get(OVERWORLD + ":42"));
        assertEquals(RIVER_KINDS.size() + 2, notes.rewardedTasks.size());
        assertTrue(notes.rewardedTasks.contains(OVERWORLD + ":RIFFLE:120:-48"));

        assertEquals(3, notes.rewardPatches.size());
        var patch = notes.rewardPatches.get(patchKey(7, -3));
        assertEquals(41, patch.baselineQuality);
        assertEquals(12_345, patch.creditedUnits);
        assertTrue(patch.completed);
        assertEquals(Long.bitCount(0x00FF00FF00FF00FFL) * 4, patch.waterColumns());

        var tasks = notes.taskRewardPatches.get(patchKey(7, -3));
        assertEquals(RIVER_KINDS, List.copyOf(tasks.columns.keySet()));
        assertTrue(tasks.contains("RIFFLE", 7 * 16, -3 * 16));

        assertEquals(12, notes.history.size(), "Only the twelve most recent surveys are kept");
        assertEquals(1, notes.history.getFirst().chunkX());
        assertEquals("minecraft:overworld", notes.project.dimension);
        assertEquals(1200, notes.project.progress.thrivingTicks());

        var newcomer = state.existing(NEWCOMER);
        assertEquals(7, newcomer.restorationMarks);
        assertTrue(newcomer.rewardPatches.isEmpty());
        assertNull(newcomer.project);
    }

    static String patchKey(int chunkX, int chunkZ) {
        return OVERWORLD + ":" + ChunkPos.toLong(chunkX, chunkZ);
    }

    /** Hand-written in the schema-1 layout; the fixture stores what the code then saved. */
    static NbtCompound sample() {
        Random random = new Random(1_29_0);
        NbtCompound root = new NbtCompound();
        root.putInt("Schema", 1);
        NbtList players = new NbtList();

        NbtCompound keeper = new NbtCompound();
        keeper.putUuid("Uuid", KEEPER);
        keeper.put("Discoveries", strings("heron", "beaver", "water_vole"));
        keeper.put("Completed", strings(OVERWORLD + ":" + ChunkPos.toLong(2, 2), "minecraft:the_nether:99"));
        NbtList rewards = new NbtList();
        NbtCompound reward = new NbtCompound();
        reward.putString("Site", OVERWORLD + ":42");
        reward.putInt("Tiers", 5);
        rewards.add(reward);
        keeper.put("RestorationRewards", rewards);
        keeper.putInt("RestorationMarks", 1234);
        keeper.putInt("RestorationMarksEarned", 5678);
        keeper.putInt("RestorationCreditRemainder", 37);

        NbtList receipts = new NbtList();
        for (int i = 0; i < RIVER_KINDS.size(); i++)
            receipts.add(NbtString.of(OVERWORLD + ":" + RIVER_KINDS.get(i) + ":" + (100 + i * 4) + ":" + (-60 + i)));
        receipts.add(NbtString.of(OVERWORLD + ":RIFFLE:120:-48"));
        receipts.add(NbtString.of("minecraft:the_nether:CANOPY:-5:7"));
        keeper.put("RewardedTasks", receipts);

        NbtList taskPatches = new NbtList();
        for (var chunk : new int[][] {{7, -3}, {8, -3}}) {
            NbtCompound patch = new NbtCompound();
            patch.putString("Patch", patchKey(chunk[0], chunk[1]));
            NbtList kinds = new NbtList();
            for (var kind : chunk[0] == 7 ? RIVER_KINDS : RIVER_KINDS.subList(0, 3)) {
                NbtCompound entry = new NbtCompound();
                entry.putString("Kind", kind);
                long[] mask = {random.nextLong(), random.nextLong(), random.nextLong(), random.nextLong()};
                if (kind.equals("RIFFLE")) mask[0] |= 1;
                entry.put("Columns", new NbtLongArray(mask));
                kinds.add(entry);
            }
            patch.put("Kinds", kinds);
            taskPatches.add(patch);
        }
        keeper.put("TaskRewardPatches", taskPatches);

        NbtList patches = new NbtList();
        patches.add(rewardPatch(
                patchKey(7, -3),
                41,
                new long[] {0x00FF00FF00FF00FFL, 0x00FF00FF00FF00FFL, 0x00FF00FF00FF00FFL, 0x00FF00FF00FF00FFL},
                12_345,
                true));
        patches.add(rewardPatch(patchKey(8, -3), 63, new long[] {1, 0, 0, Long.MIN_VALUE}, 0, false));
        patches.add(rewardPatch(
                "minecraft:the_nether:" + ChunkPos.toLong(-1, 0), 100, new long[] {-1, -1, -1, -1}, 25_600, false));
        keeper.put("RewardPatches", patches);

        NbtList history = new NbtList();
        for (int j = 0; j < 13; j++) {
            NbtCompound survey = new NbtCompound();
            survey.putString("Dimension", OVERWORLD);
            survey.putInt("X", j);
            survey.putInt("Z", -j);
            survey.putString("State", j % 3 == 0 ? "Sparse" : j % 3 == 1 ? "Normal" : "Thriving");
            survey.putDouble("Score", .3125 + j * .03125);
            survey.putLong("Time", 1000L * j);
            survey.putInt("Water", 40 + j);
            survey.putInt("Open", 30 + j);
            survey.putInt("Vegetation", 10 + j);
            survey.putInt("Barriers", j % 4);
            history.add(survey);
        }
        keeper.put("History", history);

        NbtCompound project = new NbtCompound();
        project.putString("Dimension", OVERWORLD);
        project.putLong("Chunk", ChunkPos.toLong(7, -3));
        project.putLong("Started", 24_000);
        project.putDouble("InitialScore", .3125);
        project.putBoolean("Green", true);
        project.putBoolean("Open", false);
        project.putInt("Held", 1200);
        project.putLong("LastObserved", 36_000);
        keeper.put("Project", project);
        players.add(keeper);

        NbtCompound newcomer = new NbtCompound();
        newcomer.putUuid("Uuid", NEWCOMER);
        newcomer.putInt("RestorationMarks", 7);
        newcomer.putInt("RestorationMarksEarned", 7);
        players.add(newcomer);

        root.put("Players", players);
        return root;
    }

    private static NbtCompound rewardPatch(String key, int baseline, long[] mask, long credited, boolean completed) {
        NbtCompound patch = new NbtCompound();
        patch.putString("Patch", key);
        patch.putInt("Baseline", baseline);
        patch.putLongArray("WaterMask", mask);
        patch.putLong("CreditedUnits", credited);
        patch.putBoolean("Completed", completed);
        return patch;
    }

    private static NbtList strings(String... values) {
        NbtList list = new NbtList();
        for (String value : values) list.add(NbtString.of(value));
        return list;
    }
}
