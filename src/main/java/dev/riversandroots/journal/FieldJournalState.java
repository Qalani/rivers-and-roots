package dev.riversandroots.journal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
    public static final int MAX_TASK_REWARD_PATCHES = 4096, MAX_REWARDED_TASKS = 16384;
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
        public int restorationMarks;
        public int restorationMarksEarned;
        public int restorationCreditRemainder;
        public Project project;
    }

    public static final class TaskRewardPatch {
        /** Sparse, stable kind names; each four-word mask describes the chunk's 256 horizontal columns. */
        public final LinkedHashMap<String, long[]> columns = new LinkedHashMap<>();

        private static final java.util.Set<String> KINDS = java.util.Set.of(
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

        public boolean contains(String kind, int x, int z) {
            long[] mask = columns.get(kind);
            int bit = (x & 15) + ((z & 15) << 4);
            return mask != null && (mask[bit >>> 6] & (1L << (bit & 63))) != 0;
        }

        public void credit(String kind, int x, int z) {
            if (!KINDS.contains(kind)) return;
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
            NbtList taskPatches = p.getList("TaskRewardPatches", NbtElement.COMPOUND_TYPE);
            for (int j = 0; j < Math.min(MAX_TASK_REWARD_PATCHES, taskPatches.size()); j++) {
                NbtCompound r = taskPatches.getCompound(j);
                String key = r.getString("Patch");
                if (key.isEmpty() || key.length() > 180) continue;
                TaskRewardPatch patch = new TaskRewardPatch();
                NbtList kinds = r.getList("Kinds", NbtElement.COMPOUND_TYPE);
                for (int k = 0; k < Math.min(TaskRewardPatch.KINDS.size(), kinds.size()); k++) {
                    NbtCompound entry = kinds.getCompound(k);
                    String kind = entry.getString("Kind");
                    long[] mask = entry.getLongArray("Columns");
                    if (TaskRewardPatch.KINDS.contains(kind) && mask.length == 4) patch.columns.putIfAbsent(kind, mask);
                }
                if (!patch.columns.isEmpty()) notes.taskRewardPatches.putIfAbsent(key, patch);
            }
            NbtList patches = p.getList("RewardPatches", NbtElement.COMPOUND_TYPE);
            for (int j = 0; j < Math.min(4096, patches.size()); j++) {
                NbtCompound r = patches.getCompound(j);
                String key = r.getString("Patch");
                long[] mask = r.getLongArray("WaterMask");
                if (key.isEmpty() || key.length() > 180 || mask.length != 4) continue;
                RewardPatch patch = new RewardPatch(r.getInt("Baseline"), mask, r.getLong("CreditedUnits"));
                patch.completed = r.getBoolean("Completed");
                if (patch.waterColumns() > 0) notes.rewardPatches.putIfAbsent(key, patch);
            }
            readStrings(p.getList("Discoveries", NbtElement.STRING_TYPE), notes.discoveries, 64, 80);
            readStrings(p.getList("Completed", NbtElement.STRING_TYPE), notes.completedSites, 256, 180);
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
            NbtList taskPatches = new NbtList();
            for (var taskPatch : notes.taskRewardPatches.entrySet()) {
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
            p.put("TaskRewardPatches", taskPatches);
            NbtList patches = new NbtList();
            for (var patchEntry : notes.rewardPatches.entrySet()) {
                RewardPatch patch = patchEntry.getValue();
                NbtCompound r = new NbtCompound();
                r.putString("Patch", patchEntry.getKey());
                r.putInt("Baseline", patch.baselineQuality);
                r.putLongArray("WaterMask", patch.waterMask);
                r.putLong("CreditedUnits", patch.creditedUnits);
                r.putBoolean("Completed", patch.completed);
                patches.add(r);
            }
            p.put("RewardPatches", patches);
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
