package dev.riversandroots.journal;

import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.TaskKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.world.PersistentState;

/** Saved in the overworld, so discoveries and rewards follow players across dimensions. */
public final class FieldJournalState extends PersistentState {
    public static final Type<FieldJournalState> TYPE =
            new Type<>(FieldJournalState::new, FieldJournalState::readNbt, null);
    private static final int MAX_PLAYERS = 4096;
    /** Record limits, per ecosystem: a full woodland ledger never blocks river records, nor the reverse. */
    public static final int MAX_TASK_REWARD_PATCHES = 4096,
            MAX_REWARDED_TASKS = 16384,
            MAX_REWARD_PATCHES = 4096,
            MAX_COMPLETED_SITES = 256;
    /** Saved ledgers of ecosystems this build does not know are kept verbatim, up to this many. */
    private static final int MAX_UNKNOWN_LEDGERS = 8;

    private final Map<UUID, Notes> players = new LinkedHashMap<>();

    public Notes notes(UUID uuid) {
        Notes existing = players.get(uuid);
        if (existing != null) return existing;
        if (players.size() >= MAX_PLAYERS) return null; // never evict completed rewards and allow a repeat claim
        Notes notes = new Notes();
        players.put(uuid, notes);
        markDirty();
        return notes;
    }

    public Notes existing(UUID uuid) {
        return players.get(uuid);
    }

    public static final class Notes {
        public final LinkedHashSet<String> discoveries = new LinkedHashSet<>();
        public final List<Survey> history = new ArrayList<>();
        public final LinkedHashSet<String> completedSites = new LinkedHashSet<>();
        /** Bitmask of functional tier rewards already earned at each anchored site. */
        public final LinkedHashMap<String, Integer> restorationRewards = new LinkedHashMap<>();
        /** Stable spatial evidence and paid high-water marks survive moving or resizing a table. */
        public final LinkedHashMap<String, RewardPatch> rewardPatches = new LinkedHashMap<>();
        /** Permanent physical task evidence, independent of a table's position, plan or selected range. */
        public final LinkedHashMap<String, TaskRewardPatch> taskRewardPatches = new LinkedHashMap<>();

        public final LinkedHashSet<String> rewardedTasks = new LinkedHashSet<>();
        /** One wallet for every ecosystem. */
        public int restorationMarks;

        public int restorationMarksEarned;
        /** The river ledger's fractional credit, 0 to 49. */
        public int restorationCreditRemainder;

        public Project project;
        private final Ledger river = new RiverLedger(this);
        private final LinkedHashMap<String, StoredLedger> ledgers = new LinkedHashMap<>();
        private final LinkedHashMap<String, NbtCompound> unknownLedgers = new LinkedHashMap<>();

        /** The ecosystem's own records: uplift patches, task receipts, credit remainder and completed sites. */
        public Ledger ledger(Ecosystem ecosystem) {
            if (Ecosystems.RIVER.equals(ecosystem.id())) return river;
            return ledgers.computeIfAbsent(ecosystem.id(), id -> new StoredLedger(ecosystem));
        }

        /** Every ledger with records, rivers first, for checks that no column is paid twice. */
        public List<Ledger> ledgers() {
            List<Ledger> all = new ArrayList<>();
            all.add(river);
            all.addAll(ledgers.values());
            return all;
        }
    }

    /**
     * One ecosystem's records for a player. Record limits apply to each ledger separately; Marks are shared.
     * Patch keys are {@code dimension:chunk} inside each ledger.
     */
    public abstract static class Ledger {
        public abstract String ecosystem();

        public abstract Map<String, RewardPatch> rewardPatches();

        public abstract Map<String, TaskRewardPatch> taskRewardPatches();

        public abstract Set<String> rewardedTasks();

        public abstract Set<String> completedSites();

        public abstract int creditRemainder();

        public abstract void creditRemainder(int value);

        boolean isEmpty() {
            return rewardPatches().isEmpty()
                    && taskRewardPatches().isEmpty()
                    && rewardedTasks().isEmpty()
                    && completedSites().isEmpty()
                    && creditRemainder() == 0;
        }
    }

    /** The river ledger is the journal's original fields, saved under their original names. */
    private static final class RiverLedger extends Ledger {
        private final Notes notes;

        RiverLedger(Notes notes) {
            this.notes = notes;
        }

        @Override
        public String ecosystem() {
            return Ecosystems.RIVER;
        }

        @Override
        public Map<String, RewardPatch> rewardPatches() {
            return notes.rewardPatches;
        }

        @Override
        public Map<String, TaskRewardPatch> taskRewardPatches() {
            return notes.taskRewardPatches;
        }

        @Override
        public Set<String> rewardedTasks() {
            return notes.rewardedTasks;
        }

        @Override
        public Set<String> completedSites() {
            return notes.completedSites;
        }

        @Override
        public int creditRemainder() {
            return notes.restorationCreditRemainder;
        }

        @Override
        public void creditRemainder(int value) {
            notes.restorationCreditRemainder = value;
        }
    }

    /** Any later ecosystem's ledger, saved under {@code Ecosystems/<id>} and written only when it has records. */
    private static final class StoredLedger extends Ledger {
        final Ecosystem ecosystem;
        final LinkedHashMap<String, RewardPatch> rewardPatches = new LinkedHashMap<>();
        final LinkedHashMap<String, TaskRewardPatch> taskRewardPatches = new LinkedHashMap<>();
        final LinkedHashSet<String> rewardedTasks = new LinkedHashSet<>();
        final LinkedHashSet<String> completedSites = new LinkedHashSet<>();
        int creditRemainder;

        StoredLedger(Ecosystem ecosystem) {
            this.ecosystem = ecosystem;
        }

        @Override
        public String ecosystem() {
            return ecosystem.id();
        }

        @Override
        public Map<String, RewardPatch> rewardPatches() {
            return rewardPatches;
        }

        @Override
        public Map<String, TaskRewardPatch> taskRewardPatches() {
            return taskRewardPatches;
        }

        @Override
        public Set<String> rewardedTasks() {
            return rewardedTasks;
        }

        @Override
        public Set<String> completedSites() {
            return completedSites;
        }

        @Override
        public int creditRemainder() {
            return creditRemainder;
        }

        @Override
        public void creditRemainder(int value) {
            creditRemainder = Math.clamp(value, 0, ecosystem.credit().maxRemainder());
        }
    }

    public static final class TaskRewardPatch {
        /**
         * Sparse, stable kind names; each four-word mask describes the chunk's 256 horizontal columns. River kinds
         * keep their bare names (such as {@code RIFFLE}); later ecosystems use qualified names.
         */
        public final LinkedHashMap<String, long[]> columns = new LinkedHashMap<>();

        public boolean contains(String kind, int x, int z) {
            long[] mask = columns.get(kind);
            int bit = (x & 15) + ((z & 15) << 4);
            return mask != null && (mask[bit >>> 6] & (1L << (bit & 63))) != 0;
        }

        /** Whether any kind has paid for this column. */
        public boolean containsAny(int x, int z) {
            int bit = (x & 15) + ((z & 15) << 4);
            for (long[] mask : columns.values()) if ((mask[bit >>> 6] & (1L << (bit & 63))) != 0) return true;
            return false;
        }

        public void credit(String kind, int x, int z) {
            if (!savedKind(kind)) return;
            long[] mask = columns.computeIfAbsent(kind, ignored -> new long[4]);
            int bit = (x & 15) + ((z & 15) << 4);
            mask[bit >>> 6] |= 1L << (bit & 63);
        }
    }

    public static final class RewardPatch {
        public final int baselineQuality;
        public final long[] waterMask;
        public long creditedUnits;
        public boolean completed;

        public RewardPatch(int baselineQuality, long[] waterMask, long creditedUnits) {
            this.baselineQuality = Math.clamp(baselineQuality, 0, 100);
            this.waterMask = waterMask.length == 4 ? waterMask.clone() : new long[4];
            this.creditedUnits = Math.clamp(creditedUnits, 0, 25_600);
        }

        public int waterColumns() {
            int n = 0;
            for (long word : waterMask) n += Long.bitCount(word);
            return n;
        }

        /** The fixed measured columns: water for rivers, and each ecosystem's own unit for the others. */
        public long[] columnMask() {
            return waterMask;
        }

        public int columnCount() {
            return waterColumns();
        }

        public boolean contains(int x, int z) {
            int bit = (x & 15) + ((z & 15) << 4);
            return (waterMask[bit >>> 6] & (1L << (bit & 63))) != 0;
        }
    }

    public record Survey(
            String dimension,
            int chunkX,
            int chunkZ,
            String state,
            double score,
            int water,
            int open,
            int vegetation,
            int barriers,
            long assessedAt) {}

    public static final class Project {
        public final String dimension;
        public final long chunk;
        public final long startedAt;
        public final double initialScore;
        public RestorationPolicy.Progress progress;

        public Project(String dimension, long chunk, long startedAt, double initialScore) {
            this.dimension = dimension;
            this.chunk = chunk;
            this.startedAt = startedAt;
            this.initialScore = initialScore;
            this.progress = RestorationPolicy.Progress.begun(startedAt);
        }

        public String siteKey() {
            return dimension + ":" + chunk;
        }
    }

    public static FieldJournalState readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        FieldJournalState data = new FieldJournalState();
        if (nbt.getInt("Schema") != 1) return data;
        NbtList list = nbt.getList("Players", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(list.size(), MAX_PLAYERS); i++) {
            NbtCompound p = list.getCompound(i);
            if (!p.containsUuid("Uuid")) continue;
            Notes notes = new Notes();
            notes.restorationMarks = Math.clamp(p.getInt("RestorationMarks"), 0, 1_000_000);
            notes.restorationMarksEarned = Math.clamp(p.getInt("RestorationMarksEarned"), 0, 1_000_000);
            notes.restorationCreditRemainder = Math.clamp(p.getInt("RestorationCreditRemainder"), 0, 49);
            readStrings(
                    p.getList("RewardedTasks", NbtElement.STRING_TYPE), notes.rewardedTasks, MAX_REWARDED_TASKS, 180);
            readTaskPatches(
                    p.getList("TaskRewardPatches", NbtElement.COMPOUND_TYPE),
                    notes.taskRewardPatches,
                    Ecosystems.river());
            readRewardPatches(p.getList("RewardPatches", NbtElement.COMPOUND_TYPE), notes.rewardPatches, "WaterMask");
            readStrings(p.getList("Discoveries", NbtElement.STRING_TYPE), notes.discoveries, 64, 80);
            readStrings(p.getList("Completed", NbtElement.STRING_TYPE), notes.completedSites, MAX_COMPLETED_SITES, 180);
            readLedgers(p.getCompound("Ecosystems"), notes);
            NbtList rewards = p.getList("RestorationRewards", NbtElement.COMPOUND_TYPE);
            for (int j = 0; j < Math.min(256, rewards.size()); j++) {
                NbtCompound reward = rewards.getCompound(j);
                String site = reward.getString("Site");
                int mask = reward.getInt("Tiers") & 15;
                if (!site.isEmpty() && site.length() <= 180 && mask != 0) notes.restorationRewards.put(site, mask);
            }
            NbtList history = p.getList("History", NbtElement.COMPOUND_TYPE);
            for (int j = Math.max(0, history.size() - 12); j < history.size(); j++) {
                NbtCompound s = history.getCompound(j);
                double score = s.getDouble("Score");
                if (!Double.isFinite(score) || s.getString("Dimension").length() > 100) continue;
                notes.history.add(new Survey(
                        s.getString("Dimension"),
                        s.getInt("X"),
                        s.getInt("Z"),
                        s.getString("State"),
                        Math.clamp(score, 0, 1),
                        nonnegative(s, "Water"),
                        nonnegative(s, "Open"),
                        nonnegative(s, "Vegetation"),
                        nonnegative(s, "Barriers"),
                        s.getLong("Time")));
            }
            if (p.contains("Project", NbtElement.COMPOUND_TYPE)) {
                NbtCompound q = p.getCompound("Project");
                String dimension = q.getString("Dimension");
                if (!dimension.isEmpty() && dimension.length() <= 100 && Double.isFinite(q.getDouble("InitialScore"))) {
                    Project project = new Project(
                            dimension, q.getLong("Chunk"), q.getLong("Started"), q.getDouble("InitialScore"));
                    project.progress = new RestorationPolicy.Progress(
                            q.getBoolean("Green"),
                            q.getBoolean("Open"),
                            Math.clamp(q.getInt("Held"), 0, 72000),
                            q.getLong("LastObserved"));
                    notes.project = project;
                }
            }
            data.players.put(p.getUuid("Uuid"), notes);
        }
        return data;
    }

    private static boolean savedKind(String kind) {
        return Ecosystems.taskKind(kind).filter(k -> k.saveName().equals(kind)).isPresent();
    }

    private static void readTaskPatches(NbtList list, Map<String, TaskRewardPatch> target, Ecosystem ecosystem) {
        var kinds = ecosystem.taskKinds();
        for (int j = 0; j < Math.min(MAX_TASK_REWARD_PATCHES, list.size()); j++) {
            NbtCompound r = list.getCompound(j);
            String key = r.getString("Patch");
            if (key.isEmpty() || key.length() > 180) continue;
            TaskRewardPatch patch = new TaskRewardPatch();
            NbtList entries = r.getList("Kinds", NbtElement.COMPOUND_TYPE);
            for (int k = 0; k < Math.min(kinds.size(), entries.size()); k++) {
                NbtCompound entry = entries.getCompound(k);
                String kind = entry.getString("Kind");
                long[] mask = entry.getLongArray("Columns");
                if (kinds.stream().map(TaskKind::saveName).anyMatch(kind::equals) && mask.length == 4)
                    patch.columns.putIfAbsent(kind, mask);
            }
            if (!patch.columns.isEmpty()) target.putIfAbsent(key, patch);
        }
    }

    private static void readRewardPatches(NbtList list, Map<String, RewardPatch> target, String maskName) {
        for (int j = 0; j < Math.min(MAX_REWARD_PATCHES, list.size()); j++) {
            NbtCompound r = list.getCompound(j);
            String key = r.getString("Patch");
            long[] mask = r.getLongArray(maskName);
            if (key.isEmpty() || key.length() > 180 || mask.length != 4) continue;
            RewardPatch patch = new RewardPatch(r.getInt("Baseline"), mask, r.getLong("CreditedUnits"));
            patch.completed = r.getBoolean("Completed");
            if (patch.waterColumns() > 0) target.putIfAbsent(key, patch);
        }
    }

    private static void readLedgers(NbtCompound saved, Notes notes) {
        for (String id : saved.getKeys()) {
            // River records live in the journal's original fields, never in a second river ledger.
            if (!saved.contains(id, NbtElement.COMPOUND_TYPE) || Ecosystems.RIVER.equals(id) || id.length() > 64)
                continue;
            NbtCompound l = saved.getCompound(id);
            var ecosystem = Ecosystems.get(id);
            if (ecosystem.isEmpty()) {
                if (notes.unknownLedgers.size() < MAX_UNKNOWN_LEDGERS) notes.unknownLedgers.put(id, l.copy());
                continue;
            }
            StoredLedger ledger = new StoredLedger(ecosystem.get());
            readRewardPatches(l.getList("RewardPatches", NbtElement.COMPOUND_TYPE), ledger.rewardPatches, "ColumnMask");
            readTaskPatches(
                    l.getList("TaskRewardPatches", NbtElement.COMPOUND_TYPE),
                    ledger.taskRewardPatches,
                    ecosystem.get());
            readStrings(
                    l.getList("RewardedTasks", NbtElement.STRING_TYPE), ledger.rewardedTasks, MAX_REWARDED_TASKS, 180);
            readStrings(
                    l.getList("Completed", NbtElement.STRING_TYPE), ledger.completedSites, MAX_COMPLETED_SITES, 180);
            ledger.creditRemainder(l.getInt("CreditRemainder"));
            if (!ledger.isEmpty()) notes.ledgers.put(id, ledger);
        }
    }

    private static NbtList writeTaskPatches(Map<String, TaskRewardPatch> patches) {
        NbtList taskPatches = new NbtList();
        for (var taskPatch : patches.entrySet()) {
            NbtCompound r = new NbtCompound();
            r.putString("Patch", taskPatch.getKey());
            NbtList kinds = new NbtList();
            for (var kind : taskPatch.getValue().columns.entrySet()) {
                NbtCompound k = new NbtCompound();
                k.putString("Kind", kind.getKey());
                k.putLongArray("Columns", kind.getValue());
                kinds.add(k);
            }
            r.put("Kinds", kinds);
            taskPatches.add(r);
        }
        return taskPatches;
    }

    private static NbtList writeRewardPatches(Map<String, RewardPatch> rewardPatches, String maskName) {
        NbtList patches = new NbtList();
        for (var patchEntry : rewardPatches.entrySet()) {
            RewardPatch patch = patchEntry.getValue();
            NbtCompound r = new NbtCompound();
            r.putString("Patch", patchEntry.getKey());
            r.putInt("Baseline", patch.baselineQuality);
            r.putLongArray(maskName, patch.waterMask);
            r.putLong("CreditedUnits", patch.creditedUnits);
            r.putBoolean("Completed", patch.completed);
            patches.add(r);
        }
        return patches;
    }

    /** Written only when another ecosystem has records, so a river-only journal saves exactly as before. */
    private static void writeLedgers(NbtCompound p, Notes notes) {
        NbtCompound saved = new NbtCompound();
        for (var entry : notes.ledgers.entrySet()) {
            StoredLedger ledger = entry.getValue();
            if (ledger.isEmpty()) continue;
            NbtCompound l = new NbtCompound();
            l.put("RewardPatches", writeRewardPatches(ledger.rewardPatches, "ColumnMask"));
            l.put("TaskRewardPatches", writeTaskPatches(ledger.taskRewardPatches));
            l.put("RewardedTasks", strings(ledger.rewardedTasks));
            l.put("Completed", strings(ledger.completedSites));
            l.putInt("CreditRemainder", ledger.creditRemainder);
            saved.put(entry.getKey(), l);
        }
        for (var entry : notes.unknownLedgers.entrySet())
            if (!saved.contains(entry.getKey()))
                saved.put(entry.getKey(), entry.getValue().copy());
        if (!saved.isEmpty()) p.put("Ecosystems", saved);
    }

    private static int nonnegative(NbtCompound nbt, String name) {
        return Math.clamp(nbt.getInt(name), 0, 100000);
    }

    private static void readStrings(NbtList list, LinkedHashSet<String> target, int max, int maxLength) {
        for (int i = 0; i < Math.min(list.size(), max); i++) {
            String value = list.getString(i);
            if (!value.isEmpty() && value.length() <= maxLength) target.add(value);
        }
    }

    private static NbtList strings(Iterable<String> values) {
        NbtList list = new NbtList();
        for (String value : values) list.add(NbtString.of(value));
        return list;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        nbt.putInt("Schema", 1);
        NbtList list = new NbtList();
        for (Map.Entry<UUID, Notes> entry : players.entrySet()) {
            NbtCompound p = new NbtCompound();
            Notes notes = entry.getValue();
            p.putUuid("Uuid", entry.getKey());
            p.put("Discoveries", strings(notes.discoveries));
            p.put("Completed", strings(notes.completedSites));
            NbtList rewards = new NbtList();
            for (var reward : notes.restorationRewards.entrySet()) {
                NbtCompound r = new NbtCompound();
                r.putString("Site", reward.getKey());
                r.putInt("Tiers", reward.getValue() & 15);
                rewards.add(r);
            }
            p.put("RestorationRewards", rewards);
            p.putInt("RestorationMarks", notes.restorationMarks);
            p.putInt("RestorationMarksEarned", notes.restorationMarksEarned);
            p.putInt("RestorationCreditRemainder", notes.restorationCreditRemainder);
            p.put("RewardedTasks", strings(notes.rewardedTasks));
            p.put("TaskRewardPatches", writeTaskPatches(notes.taskRewardPatches));
            p.put("RewardPatches", writeRewardPatches(notes.rewardPatches, "WaterMask"));
            writeLedgers(p, notes);
            NbtList history = new NbtList();
            for (Survey s : notes.history) {
                NbtCompound q = new NbtCompound();
                q.putString("Dimension", s.dimension);
                q.putInt("X", s.chunkX);
                q.putInt("Z", s.chunkZ);
                q.putString("State", s.state);
                q.putDouble("Score", s.score);
                q.putLong("Time", s.assessedAt);
                q.putInt("Water", s.water);
                q.putInt("Open", s.open);
                q.putInt("Vegetation", s.vegetation);
                q.putInt("Barriers", s.barriers);
                history.add(q);
            }
            p.put("History", history);
            if (notes.project != null) {
                Project a = notes.project;
                NbtCompound q = new NbtCompound();
                q.putString("Dimension", a.dimension);
                q.putLong("Chunk", a.chunk);
                q.putLong("Started", a.startedAt);
                q.putDouble("InitialScore", a.initialScore);
                q.putBoolean("Green", a.progress.greenBanks());
                q.putBoolean("Open", a.progress.openChannel());
                q.putInt("Held", a.progress.thrivingTicks());
                q.putLong("LastObserved", a.progress.lastObservedAt());
                p.put("Project", q);
            }
            list.add(p);
        }
        nbt.put("Players", list);
        return nbt;
    }
}
