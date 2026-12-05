package dev.riversandroots.journal;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.NbtFixtures;
import dev.riversandroots.restoration.core.CreditPolicy;
import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.TaskKind;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import org.junit.jupiter.api.Test;

/**
 * Each ecosystem keeps its own ledger, with its own record limits and credit remainder, beside one wallet. A
 * river-only journal saves exactly as before, and ledgers of ecosystems this build does not know survive unchanged.
 */
final class EcosystemLedgerTest {
    private static final UUID PLAYER = UUID.fromString("3c1f6a2e-9d4b-4e51-8a77-2f0c5b6d8e91");

    /** An unregistered ecosystem: it answers only what a ledger asks of it. */
    private static Ecosystem ecosystem(String id, CreditPolicy policy) {
        InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
            case "id" -> id;
            case "title" -> id;
            case "credit" -> policy;
            case "taskKinds" -> List.of(TaskKind.qualified(id, "canopy", false));
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> id;
            default -> throw new UnsupportedOperationException(method.getName());
        };
        return (Ecosystem)
                Proxy.newProxyInstance(Ecosystem.class.getClassLoader(), new Class<?>[] {Ecosystem.class}, handler);
    }

    @Test
    void theRiverLedgerIsTheJournalsOriginalRecords() {
        var notes = FieldJournalState.readNbt(NbtFixtures.read("field_journal_schema1.snbt"), null)
                .existing(FieldJournalFixtureTest.KEEPER);
        var river = notes.ledger(Ecosystems.river());
        assertEquals(Ecosystems.RIVER, river.ecosystem());
        assertSame(notes.rewardPatches, river.rewardPatches());
        assertSame(notes.taskRewardPatches, river.taskRewardPatches());
        assertSame(notes.rewardedTasks, river.rewardedTasks());
        assertSame(notes.completedSites, river.completedSites());
        assertEquals(37, river.creditRemainder());
        river.creditRemainder(12);
        assertEquals(12, notes.restorationCreditRemainder);
        assertEquals(List.of(river), notes.ledgers(), "A river-only journal has only the river ledger");
    }

    @Test
    void ledgersAreSeparateAndKeepTheirOwnLimits() {
        var state = new FieldJournalState();
        var notes = state.notes(PLAYER);
        var heath = ecosystem("heathland", new CreditPolicy(150, 256, false));
        var river = notes.ledger(Ecosystems.river());
        var other = notes.ledger(heath);
        assertSame(other, notes.ledger(heath), "The same ledger is returned each time");
        assertNotSame(river, other);
        assertEquals(List.of(river, other), notes.ledgers(), "Rivers come first");

        for (int i = 0; i < FieldJournalState.MAX_REWARD_PATCHES; i++)
            river.rewardPatches()
                    .put("minecraft:overworld:" + i, new FieldJournalState.RewardPatch(10, new long[] {1, 0, 0, 0}, 0));
        assertEquals(FieldJournalState.MAX_REWARD_PATCHES, river.rewardPatches().size());
        assertTrue(other.rewardPatches().isEmpty(), "A full river ledger leaves the other ledger empty");

        other.creditRemainder(149);
        assertEquals(149, other.creditRemainder(), "The remainder follows the ecosystem's own credit policy");
        other.creditRemainder(500);
        assertEquals(149, other.creditRemainder());
        assertEquals(0, river.creditRemainder(), "Remainders are not shared");
    }

    @Test
    void anEmptyOtherLedgerIsNotSaved() {
        var state = new FieldJournalState();
        var notes = state.notes(PLAYER);
        notes.ledger(ecosystem("heathland", new CreditPolicy(150, 256, false)));
        notes.restorationMarks = 3;
        NbtCompound player = state.writeNbt(new NbtCompound(), null)
                .getList("Players", NbtElement.COMPOUND_TYPE)
                .getCompound(0);
        assertFalse(player.contains("Ecosystems"), "Only ledgers with records are written: " + player);
    }

    @Test
    void anotherEcosystemsLedgerIsSavedApartFromTheRiversAndSurvivesALoad() {
        var state = new FieldJournalState();
        var notes = state.notes(PLAYER);
        notes.restorationMarks = 40;
        notes.restorationMarksEarned = 90;
        var heath = notes.ledger(ecosystem("heathland", new CreditPolicy(150, 256, false)));
        var patch = new FieldJournalState.RewardPatch(22, new long[] {0xF0, 0, 0, 1}, 300);
        patch.completed = true;
        heath.rewardPatches().put("minecraft:overworld:77", patch);
        var tasks = new FieldJournalState.TaskRewardPatch();
        tasks.columns.put("heathland:canopy", new long[] {5, 0, 0, 0});
        heath.taskRewardPatches().put("minecraft:overworld:77", tasks);
        heath.rewardedTasks().add("minecraft:overworld:heathland:canopy:4:-9");
        heath.completedSites().add("minecraft:overworld:77");
        heath.creditRemainder(120);

        NbtCompound saved = state.writeNbt(new NbtCompound(), null);
        NbtCompound player = saved.getList("Players", NbtElement.COMPOUND_TYPE).getCompound(0);
        assertEquals(
                0, player.getList("RewardPatches", NbtElement.COMPOUND_TYPE).size(), "River records stay empty");
        assertEquals(0, player.getList("RewardedTasks", NbtElement.STRING_TYPE).size());
        assertEquals(40, player.getInt("RestorationMarks"), "One wallet for every ecosystem");
        NbtCompound ledger = player.getCompound("Ecosystems").getCompound("heathland");
        assertEquals(
                java.util.Set.of("RewardPatches", "TaskRewardPatches", "RewardedTasks", "Completed", "CreditRemainder"),
                ledger.getKeys());
        NbtCompound savedPatch =
                ledger.getList("RewardPatches", NbtElement.COMPOUND_TYPE).getCompound(0);
        assertArrayEquals(new long[] {0xF0, 0, 0, 1}, savedPatch.getLongArray("ColumnMask"));
        assertFalse(savedPatch.contains("WaterMask"), "Only river patches measure water");
        assertEquals(22, savedPatch.getInt("Baseline"));
        assertEquals(300, savedPatch.getLong("CreditedUnits"));
        assertTrue(savedPatch.getBoolean("Completed"));
        assertEquals(120, ledger.getInt("CreditRemainder"));
        assertEquals(
                "heathland:canopy",
                ledger.getList("TaskRewardPatches", NbtElement.COMPOUND_TYPE)
                        .getCompound(0)
                        .getList("Kinds", NbtElement.COMPOUND_TYPE)
                        .getCompound(0)
                        .getString("Kind"));

        // This build does not know heathland, so its ledger is kept exactly as saved.
        NbtCompound again = FieldJournalState.readNbt(saved, null).writeNbt(new NbtCompound(), null);
        assertEquals(saved, again);
    }

    @Test
    void aWoodlandLedgerSavesAndReloadsWithItsOwnLimits() {
        var state = new FieldJournalState();
        var notes = state.notes(PLAYER);
        notes.restorationMarks = 85;
        var woodland = notes.ledger(Ecosystems.woodland());
        assertEquals(Ecosystems.WOODLAND, woodland.ecosystem());
        var patch = new FieldJournalState.RewardPatch(41, new long[] {0b11, 0, 0, 0}, 12_800);
        woodland.rewardPatches().put("minecraft:overworld:5", patch);
        var tasks = new FieldJournalState.TaskRewardPatch();
        tasks.columns.put("woodland:deadwood", new long[] {0b1100, 0, 0, 0});
        tasks.columns.put("woodland:not_a_kind", new long[] {1, 0, 0, 0});
        woodland.taskRewardPatches().put("minecraft:overworld:5", tasks);
        woodland.rewardedTasks().add("minecraft:overworld:woodland:deadwood:10:-4");
        woodland.completedSites().add("minecraft:overworld:12:64:-30");
        woodland.creditRemainder(500);
        assertEquals(149, woodland.creditRemainder(), "Woodland keeps less than one Mark of 150 units");
        for (int i = 0; i < FieldJournalState.MAX_REWARD_PATCHES; i++)
            notes.rewardPatches.put(
                    "minecraft:overworld:r" + i, new FieldJournalState.RewardPatch(5, new long[] {1, 0, 0, 0}, 0));

        NbtCompound saved = state.writeNbt(new NbtCompound(), null);
        var loaded = FieldJournalState.readNbt(saved, null).existing(PLAYER);
        var again = loaded.ledger(Ecosystems.woodland());
        assertEquals(85, loaded.restorationMarks, "One wallet");
        assertEquals(FieldJournalState.MAX_REWARD_PATCHES, loaded.rewardPatches.size(), "A full river ledger...");
        assertEquals(1, again.rewardPatches().size(), "...leaves room in the woodland ledger");
        var reloaded = again.rewardPatches().get("minecraft:overworld:5");
        assertEquals(41, reloaded.baselineQuality);
        assertEquals(12_800, reloaded.creditedUnits);
        assertArrayEquals(new long[] {0b11, 0, 0, 0}, reloaded.waterMask);
        assertEquals(
                List.of("woodland:deadwood"),
                List.copyOf(again.taskRewardPatches()
                        .get("minecraft:overworld:5")
                        .columns
                        .keySet()),
                "Only woodland's own task kinds load");
        assertEquals(java.util.Set.of("minecraft:overworld:woodland:deadwood:10:-4"), again.rewardedTasks());
        assertEquals(java.util.Set.of("minecraft:overworld:12:64:-30"), again.completedSites());
        assertEquals(149, again.creditRemainder());
        assertEquals(List.of(loaded.ledger(Ecosystems.river()), again), loaded.ledgers());
        assertFalse(
                loaded.rewardPatches.containsKey("minecraft:overworld:5"), "Woodland records never reach the river's");
        NbtCompound once = FieldJournalState.readNbt(saved, null).writeNbt(new NbtCompound(), null);
        assertEquals(
                once, FieldJournalState.readNbt(once, null).writeNbt(new NbtCompound(), null), "Stable after a load");
    }

    @Test
    void unknownLedgersAreKeptVerbatimBesideRiverRecords() {
        NbtCompound root = NbtFixtures.read("field_journal_schema1.snbt");
        NbtCompound keeper = root.getList("Players", NbtElement.COMPOUND_TYPE).getCompound(0);
        NbtCompound ecosystems = new NbtCompound();
        NbtCompound future = new NbtCompound();
        future.putInt("CreditRemainder", 7);
        future.putString("SomethingNew", "kept");
        NbtList receipts = new NbtList();
        receipts.add(NbtString.of("minecraft:overworld:moorland:bog_pool:1:2"));
        future.put("RewardedTasks", receipts);
        ecosystems.put("moorland", future);
        ecosystems.put("river", new NbtCompound()); // never a second river ledger
        keeper.put("Ecosystems", ecosystems);

        var state = FieldJournalState.readNbt(root, null);
        var notes = state.existing(FieldJournalFixtureTest.KEEPER);
        assertEquals(1234, notes.restorationMarks);
        assertEquals(1, notes.ledgers().size(), "Unknown ledgers are not ledgers of this build");
        NbtCompound saved = state.writeNbt(new NbtCompound(), null)
                .getList("Players", NbtElement.COMPOUND_TYPE)
                .getCompound(0);
        NbtCompound expected = new NbtCompound();
        expected.put("moorland", future);
        assertEquals(expected, saved.getCompound("Ecosystems"));
        saved.remove("Ecosystems");
        NbtCompound original = NbtFixtures.read("field_journal_schema1.snbt")
                .getList("Players", NbtElement.COMPOUND_TYPE)
                .getCompound(0);
        assertEquals(original, saved, "The river records are unchanged");
    }
}
