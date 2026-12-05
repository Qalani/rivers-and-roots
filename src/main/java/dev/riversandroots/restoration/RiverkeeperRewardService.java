package dev.riversandroots.restoration;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.journal.FieldJournalState;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.restoration.core.HabitatColumn;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.riverkeeper.RiverkeeperBuildings;
import dev.riversandroots.riverkeeper.RiverkeeperPennants;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.ChunkPos;

/** Spatial uplift bonuses, automatic task payments, equipment/building shop and old-item migration. */
public final class RiverkeeperRewardService {
    public record Offer(String key, String title, String description, int cost) {}

    public static final List<Offer> OFFERS = List.of(
            new Offer("hood", "Riverkeeper Hood", "Extra underwater breathing time; repair with leather.", 10),
            new Offer("trousers", "Riverkeeper Trousers", "Walk through Reed Beds without their slowness.", 12),
            new Offer("coat", "Riverkeeper Coat", "Crouch to brace against water currents.", 16),
            new Offer("waders", "Marsh Waders", "Durable boots with Depth Strider III.", 20),
            new Offer("spade", "Riverbed Spade", "Diamond shovel speed without the normal water mining penalty.", 12),
            new Offer("forage", "Beaver Forage Bundle", "Encourage beavers to settle beside suitable freshwater.", 4),
            new Offer(
                    "boardwalk",
                    "8 Riverkeeper Boardwalks",
                    "Weathered timber decking for a waterside path. Can be waterlogged.",
                    2),
            new Offer("boardwalk_steps", "4 Boardwalk Steps", "Gentle four-tread steps up to your raised walkway.", 2),
            new Offer(
                    "footbridge",
                    "Riverkeeper Footbridge",
                    "One item places a three-block bridge with rope-and-timber rails.",
                    4),
            new Offer(
                    "viewing_hide",
                    "Riverkeeper Viewing Hide",
                    "A 3-by-3 reed-roof hide. Crouch inside to watch nearby herons quietly.",
                    8),
            new Offer(
                    "marker_sign",
                    "2 Riverkeeper Marker Signs",
                    "Editable wooden signs for trails, fishing spots and restoration sites.",
                    1),
            new Offer(
                    "habitat_basket",
                    "2 Planted Habitat Baskets",
                    "Woven baskets of rushes for the bank or shallow water. Count as reed habitat.",
                    2),
            new Offer(
                    "lantern",
                    "2 Riverkeeper Lanterns",
                    "Warm patinated-copper lanterns. Stand them on a surface or hang them above a dock.",
                    2),
            new Offer(
                    "boat_pennant",
                    "Riverkeeper Boat Pennant",
                    "Dye it, then use it on a fishery boat. Shears recover the pennant.",
                    1));

    public record RewardPreview(int baselineQuality, int currentQuality, int uplift, int availableMarks, int balance) {}

    private record PatchChange(FieldJournalState.RewardPatch record, long unpaid) {}

    private record Evaluation(RewardPreview preview, long availableUnits, List<PatchChange> changes) {}

    private RiverkeeperRewardService() {}

    public static int marks(ServerPlayerEntity player) {
        var notes = RiverJournal.state(player.getServerWorld()).existing(player.getUuid());
        return notes == null ? 0 : notes.restorationMarks;
    }

    private static String patchKey(ServerPlayerEntity player, long chunk) {
        return player.getServerWorld().getRegistryKey().getValue() + ":" + chunk;
    }

    private static long chunk(HabitatColumn cell) {
        return ChunkPos.toLong(cell.pos().getX() >> 4, cell.pos().getZ() >> 4);
    }

    private static Map<Long, List<HabitatColumn>> byChunk(HabitatSection section) {
        Map<Long, List<HabitatColumn>> chunks = new HashMap<>();
        for (var cell : section.columns())
            chunks.computeIfAbsent(chunk(cell), ignored -> new ArrayList<>()).add(cell);
        return chunks;
    }

    private static long[] mask(List<? extends HabitatColumn> cells) {
        long[] mask = new long[4];
        for (var cell : cells)
            for (var column : cell.columnsCovered()) {
                int bit = (column.getX() & 15) + ((column.getZ() & 15) << 4);
                mask[bit >>> 6] |= 1L << (bit & 63);
            }
        return mask;
    }

    /** This chunk's columns that no other ecosystem's ledger has registered: one column never pays twice. */
    private static List<HabitatColumn> unclaimed(
            FieldJournalState.Notes notes, FieldJournalState.Ledger ledger, String key, List<HabitatColumn> cells) {
        List<HabitatColumn> kept = null;
        for (var other : notes.ledgers()) {
            if (other == ledger) continue;
            var registered = other.rewardPatches().get(key);
            if (registered == null) continue;
            if (kept == null) kept = new ArrayList<>(cells);
            kept.removeIf(c -> c.columnsCovered().stream().anyMatch(p -> registered.contains(p.getX(), p.getZ())));
        }
        return kept == null ? cells : kept;
    }

    public static void observe(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        observe(player, table.river());
    }

    /** Register actual evidence before work, never resetting an existing spatial baseline. */
    public static void observe(ServerPlayerEntity player, SurveyProject project) {
        var section = project.section();
        if (section == null || section.columns().isEmpty()) return;
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return;
        var ecosystem = project.ecosystem();
        var ledger = notes.ledger(ecosystem);
        boolean changed = false;
        for (var entry : byChunk(section).entrySet()) {
            String key = patchKey(player, entry.getKey());
            if (ledger.rewardPatches().containsKey(key)
                    || ledger.rewardPatches().size() >= FieldJournalState.MAX_REWARD_PATCHES) continue;
            var cells = unclaimed(notes, ledger, key, entry.getValue());
            if (cells.isEmpty()) continue;
            var registration =
                    ecosystem.register(player.getServerWorld(), section, new ChunkPos(entry.getKey()), cells);
            if (registration == null || registration.columns().isEmpty()) continue;
            ledger.rewardPatches()
                    .put(
                            key,
                            new FieldJournalState.RewardPatch(
                                    registration.baseline(), mask(registration.columns()), 0));
            changed = true;
        }
        if (changed) saved.markDirty();
    }

    private static Evaluation evaluate(ServerPlayerEntity player, SurveyProject project) {
        observe(player, project);
        var section = project.section();
        var notes = RiverJournal.state(player.getServerWorld()).existing(player.getUuid());
        if (section == null || notes == null)
            return new Evaluation(new RewardPreview(0, 0, 0, 0, marks(player)), 0, List.of());
        var ecosystem = project.ecosystem();
        var policy = ecosystem.credit();
        var ledger = notes.ledger(ecosystem);
        var chunks = byChunk(section);
        var footprint = new LinkedHashSet<>(project.rewardFootprint());
        footprint.addAll(chunks.keySet());
        long baselineSum = 0, currentSum = 0, paid = 0, positiveUnpaid = 0;
        int weight = 0;
        List<PatchChange> changes = new ArrayList<>();
        for (long chunk : footprint) {
            var record = ledger.rewardPatches().get(patchKey(player, chunk));
            if (record == null) continue;
            int columns = policy.units(record.columnCount());
            var present = chunks.getOrDefault(chunk, List.of()).stream()
                    .filter(c -> record.contains(c.pos().getX(), c.pos().getZ()))
                    .toList();
            // Removing or disconnecting previously measured habitat loses quality rather than dropping its weight.
            boolean scored = present.size() == columns || (!policy.zeroPatchWhenColumnMissing() && !present.isEmpty());
            int quality = scored ? ecosystem.patchQuality(section, new ChunkPos(chunk), present) : 0;
            int current = policy.currentQuality(quality, present.size(), columns);
            baselineSum += (long) record.baselineQuality * columns;
            currentSum += (long) current * columns;
            weight += columns;
            long unpaid = RestorationCredit.unpaidUnits(
                    policy, record.baselineQuality, current, columns, record.creditedUnits);
            paid += record.creditedUnits;
            positiveUnpaid += unpaid;
            if (unpaid > 0) changes.add(new PatchChange(record, unpaid));
        }
        long net = Math.max(0, currentSum - baselineSum - paid);
        long available = Math.min(positiveUnpaid, net);
        int baseline = weight == 0 ? 0 : (int) Math.round(baselineSum / (double) weight);
        int current = weight == 0 ? 0 : (int) Math.round(currentSum / (double) weight);
        int marks = Math.min(
                1_000_000 - notes.restorationMarks,
                RestorationCredit.marks(policy, available, ledger.creditRemainder()));
        return new Evaluation(
                new RewardPreview(
                        baseline, current, RestorationCredit.uplift(baseline, current), marks, notes.restorationMarks),
                available,
                changes);
    }

    public static RewardPreview preview(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        return preview(player, table.river());
    }

    public static RewardPreview preview(ServerPlayerEntity player, SurveyProject project) {
        return evaluate(player, project).preview;
    }

    public static boolean completionClaimed(ServerPlayerEntity player, RiverSurveyTableBlockEntity table, String site) {
        return completionClaimed(player, table.river(), site);
    }

    public static boolean completionClaimed(ServerPlayerEntity player, SurveyProject project, String site) {
        var notes = RiverJournal.state(player.getServerWorld()).existing(player.getUuid());
        if (notes == null) return false;
        var ledger = notes.ledger(project.ecosystem());
        if (ledger.completedSites().contains(site)
                || ledger.completedSites().size() >= FieldJournalState.MAX_COMPLETED_SITES) return true;
        boolean observed = false;
        for (long chunk : project.rewardFootprint()) {
            var patch = ledger.rewardPatches().get(patchKey(player, chunk));
            if (patch == null) continue;
            observed = true;
            if (!patch.completed) return false;
        }
        return observed;
    }

    public static boolean completeProject(ServerPlayerEntity player, RiverSurveyTableBlockEntity table, String site) {
        return completeProject(player, table.river(), site);
    }

    /** Completion is independent of whole-Mark rounding, and follows habitat when a table moves. */
    public static boolean completeProject(ServerPlayerEntity player, SurveyProject project, String site) {
        observe(player, project);
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return false;
        var ledger = notes.ledger(project.ecosystem());
        if (ledger.completedSites().contains(site)
                || ledger.completedSites().size() >= FieldJournalState.MAX_COMPLETED_SITES) return false;
        var patches = new ArrayList<FieldJournalState.RewardPatch>();
        for (long chunk : project.rewardFootprint()) {
            var patch = ledger.rewardPatches().get(patchKey(player, chunk));
            if (patch != null) patches.add(patch);
        }
        if (patches.stream().allMatch(p -> p.completed)) return false;
        ledger.completedSites().add(site);
        patches.forEach(p -> p.completed = true);
        saved.markDirty();
        return true;
    }

    public static int award(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        return award(player, table.river());
    }

    /** Called only after RestorationManager has freshly verified the selected project. */
    public static int award(ServerPlayerEntity player, SurveyProject project) {
        Evaluation evaluation = evaluate(player, project);
        int marks = evaluation.preview.availableMarks();
        if (marks <= 0) return 0;
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return 0;
        var ecosystem = project.ecosystem();
        var policy = ecosystem.credit();
        var ledger = notes.ledger(ecosystem);
        // Cap allocation with the wallet; overflow evidence remains available for later claims.
        long limit = Math.min(
                evaluation.availableUnits,
                (long) marks * policy.unitsPerMark() + policy.maxRemainder() - ledger.creditRemainder());
        long remaining = limit;
        for (var change : evaluation.changes) {
            long amount = Math.min(remaining, change.unpaid);
            change.record.creditedUnits += amount;
            remaining -= amount;
            if (remaining == 0) break;
        }
        long allocated = limit - remaining;
        int before = notes.restorationMarksEarned;
        ledger.creditRemainder((int) ((ledger.creditRemainder() + allocated) % policy.unitsPerMark()));
        notes.restorationMarks += marks;
        notes.restorationMarksEarned = Math.min(1_000_000, before + marks);
        saved.markDirty();
        int forage = RestorationCredit.forageAwards(before, notes.restorationMarksEarned);
        if (forage > 0) give(player, new ItemStack(BeaverContent.FORAGE_BUNDLE, forage));
        player.sendMessage(
                Text.literal(ecosystem.style().qualityNoun() + " quality improved by " + evaluation.preview.uplift()
                                + " points. Earned " + marks
                                + " Restoration Marks"
                                + (forage > 0
                                        ? " and " + forage + " Beaver Forage Bundle" + (forage == 1 ? "" : "s")
                                        : "")
                                + ".")
                        .formatted(Formatting.GREEN),
                false);
        return marks;
    }
    /** Receipts have already been reserved on the server thread; wallet and progression commit together. */
    static void creditTaskMarks(ServerPlayerEntity player, int marks, int tasks, String title) {
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return;
        int before = notes.restorationMarksEarned;
        notes.restorationMarks += marks;
        notes.restorationMarksEarned = Math.min(1_000_000, before + marks);
        saved.markDirty();
        int forage = RestorationCredit.forageAwards(before, notes.restorationMarksEarned);
        if (forage > 0) give(player, new ItemStack(BeaverContent.FORAGE_BUNDLE, forage));
        String completed = tasks == 1 && !title.isBlank() ? title : tasks + " restoration tasks";
        player.sendMessage(
                Text.literal(completed + " complete: +" + marks + " Restoration Marks added automatically."
                                + (forage > 0
                                        ? " Also received " + forage + " Beaver Forage Bundle"
                                                + (forage == 1 ? "" : "s") + "."
                                        : ""))
                        .formatted(Formatting.GREEN),
                false);
    }

    public static boolean redeem(ServerPlayerEntity player, String key) {
        Offer offer = OFFERS.stream().filter(o -> o.key.equals(key)).findFirst().orElse(null);
        if (offer == null) return false;
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null || notes.restorationMarks < offer.cost) return false;
        ItemStack reward =
                switch (key) {
                    case "hood" -> new ItemStack(RestorationContent.HOOD);
                    case "coat" -> new ItemStack(RestorationContent.COAT);
                    case "trousers" -> new ItemStack(RestorationContent.TROUSERS);
                    case "waders" -> RestorationContent.rewardStack(2, player.getServerWorld());
                    case "spade" -> new ItemStack(RestorationContent.RIVERBED_SPADE);
                    case "forage" -> new ItemStack(BeaverContent.FORAGE_BUNDLE);
                    case "boardwalk" -> new ItemStack(RiverkeeperBuildings.BOARDWALK, 8);
                    case "boardwalk_steps" -> new ItemStack(RiverkeeperBuildings.BOARDWALK_STEPS, 4);
                    case "footbridge" -> new ItemStack(RiverkeeperBuildings.FOOTBRIDGE);
                    case "viewing_hide" -> new ItemStack(RiverkeeperBuildings.VIEWING_HIDE);
                    case "marker_sign" -> new ItemStack(RiverkeeperBuildings.MARKER_SIGN, 2);
                    case "habitat_basket" -> new ItemStack(RiverkeeperBuildings.HABITAT_BASKET, 2);
                    case "lantern" -> new ItemStack(RiverkeeperBuildings.LANTERN, 2);
                    case "boat_pennant" -> new ItemStack(RiverkeeperPennants.BOAT_PENNANT);
                    default -> ItemStack.EMPTY;
                };
        if (reward.isEmpty()) return false;
        notes.restorationMarks -= offer.cost;
        saved.markDirty();
        give(player, reward);
        player.sendMessage(Text.literal("Received " + offer.title + " for " + offer.cost + " Marks."), true);
        return true;
    }

    public static void exchangeLegacy(ServerPlayerEntity player) {
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return;
        int credit = 0;
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack stack = player.getInventory().getStack(i);
            int value = stack.isOf(RestorationContent.REED_PLANTER)
                    ? 15
                    : stack.isOf(RestorationContent.WATERSHED_STAFF) ? 45 : 0;
            if (value > 0 && notes.restorationMarks + credit + value * stack.getCount() <= 1_000_000) {
                credit += value * stack.getCount();
                player.getInventory().setStack(i, ItemStack.EMPTY);
            }
        }
        if (credit == 0) return;
        notes.restorationMarks = Math.min(1_000_000, notes.restorationMarks + credit);
        saved.markDirty();
        player.sendMessage(
                Text.literal("Retired planting tools exchanged for " + credit + " Restoration Marks."), false);
    }

    private static void give(ServerPlayerEntity player, ItemStack stack) {
        if (!player.getInventory().insertStack(stack)) player.dropItem(stack, false);
    }
}
