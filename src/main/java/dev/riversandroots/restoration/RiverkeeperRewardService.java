package dev.riversandroots.restoration;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.journal.FieldJournalState;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.restoration.survey.RiverSection;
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
            new Offer(
                    "boardwalk_corner",
                    "4 Boardwalk Corners",
                    "Turn your boardwalk with a matching corner pattern.",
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

    private static long chunk(RiverSection.WaterCell cell) {
        return ChunkPos.toLong(cell.pos().getX() >> 4, cell.pos().getZ() >> 4);
    }

    private static RiverSection patchSection(
            RiverSection source, long chunk, List<RiverSection.WaterCell> cells, FieldJournalState.RewardPatch fixed) {
        var water = fixed == null
                ? cells
                : cells.stream()
                        .filter(c -> fixed.contains(c.pos().getX(), c.pos().getZ()))
                        .toList();
        var banks = source.banks().stream()
                .filter(b -> ChunkPos.toLong(b.pos().getX() >> 4, b.pos().getZ() >> 4) == chunk)
                .toList();
        return new RiverSection(source.seed(), water, banks, false, false, source.surveyedAt());
    }

    private static long[] mask(List<RiverSection.WaterCell> cells) {
        long[] mask = new long[4];
        for (var cell : cells) {
            int bit = (cell.pos().getX() & 15) + ((cell.pos().getZ() & 15) << 4);
            mask[bit >>> 6] |= 1L << (bit & 63);
        }
        return mask;
    }
    /** Register actual evidence before work, never resetting an existing spatial baseline. */
    public static void observe(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        var section = table.section();
        if (section == null || section.water().isEmpty()) return;
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return;
        Map<Long, List<RiverSection.WaterCell>> chunks = new HashMap<>();
        for (var cell : section.water())
            chunks.computeIfAbsent(chunk(cell), ignored -> new ArrayList<>()).add(cell);
        boolean changed = false;
        for (var entry : chunks.entrySet()) {
            String key = patchKey(player, entry.getKey());
            if (notes.rewardPatches.containsKey(key) || notes.rewardPatches.size() >= 4096) continue;
            var cells = entry.getValue();
            var generated = RiverEcology.generatedBaseline(player.getServerWorld(), new ChunkPos(entry.getKey()));
            int generatedQuality =
                    generated.map(RiverEcology.GeneratedBaseline::quality).orElse(-1);
            int generatedWater =
                    generated.map(RiverEcology.GeneratedBaseline::waterColumns).orElse(-1);
            for (var cell : cells)
                if (cell.generatedBaselineQuality() >= 0) {
                    generatedQuality = Math.max(generatedQuality, cell.generatedBaselineQuality());
                    generatedWater = Math.max(generatedWater, cell.generatedWaterColumns());
                }
            // A boundary slice cannot stand in for a whole generated patch reference.
            if (generatedWater > cells.size()) continue;
            int current = RiverEcology.patchQuality(
                    patchSection(section, entry.getKey(), cells, null), new ChunkPos(entry.getKey()));
            notes.rewardPatches.put(
                    key, new FieldJournalState.RewardPatch(Math.max(current, generatedQuality), mask(cells), 0));
            changed = true;
        }
        if (changed) saved.markDirty();
    }

    private static Evaluation evaluate(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        observe(player, table);
        var section = table.section();
        var notes = RiverJournal.state(player.getServerWorld()).existing(player.getUuid());
        if (section == null || notes == null)
            return new Evaluation(new RewardPreview(0, 0, 0, 0, marks(player)), 0, List.of());
        Map<Long, List<RiverSection.WaterCell>> chunks = new HashMap<>();
        for (var cell : section.water())
            chunks.computeIfAbsent(chunk(cell), ignored -> new ArrayList<>()).add(cell);
        var footprint = new LinkedHashSet<>(table.rewardFootprint());
        footprint.addAll(chunks.keySet());
        long baselineSum = 0, currentSum = 0, paid = 0, positiveUnpaid = 0;
        int weight = 0;
        List<PatchChange> changes = new ArrayList<>();
        for (long chunk : footprint) {
            var record = notes.rewardPatches.get(patchKey(player, chunk));
            if (record == null) continue;
            int columns = record.waterColumns();
            var cells = chunks.getOrDefault(chunk, List.of());
            var patch = patchSection(section, chunk, cells, record);
            // Removing or disconnecting previously measured water loses quality rather than dropping its weight.
            int current = patch.water().size() == columns ? RiverEcology.patchQuality(patch, new ChunkPos(chunk)) : 0;
            baselineSum += (long) record.baselineQuality * columns;
            currentSum += (long) current * columns;
            weight += columns;
            long unpaid = RestorationCredit.unpaidUnits(record.baselineQuality, current, columns, record.creditedUnits);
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
                RestorationCredit.marks(available, notes.restorationCreditRemainder));
        return new Evaluation(
                new RewardPreview(
                        baseline, current, RestorationCredit.uplift(baseline, current), marks, notes.restorationMarks),
                available,
                changes);
    }

    public static RewardPreview preview(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        return evaluate(player, table).preview;
    }

    public static boolean completionClaimed(ServerPlayerEntity player, RiverSurveyTableBlockEntity table, String site) {
        var notes = RiverJournal.state(player.getServerWorld()).existing(player.getUuid());
        if (notes == null) return false;
        if (notes.completedSites.contains(site) || notes.completedSites.size() >= 256) return true;
        boolean observed = false;
        for (long chunk : table.rewardFootprint()) {
            var patch = notes.rewardPatches.get(patchKey(player, chunk));
            if (patch == null) continue;
            observed = true;
            if (!patch.completed) return false;
        }
        return observed;
    }
    /** Completion is independent of whole-Mark rounding, and follows habitat when a table moves. */
    public static boolean completeProject(ServerPlayerEntity player, RiverSurveyTableBlockEntity table, String site) {
        observe(player, table);
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null || notes.completedSites.contains(site) || notes.completedSites.size() >= 256) return false;
        var patches = new ArrayList<FieldJournalState.RewardPatch>();
        for (long chunk : table.rewardFootprint()) {
            var patch = notes.rewardPatches.get(patchKey(player, chunk));
            if (patch != null) patches.add(patch);
        }
        if (patches.stream().allMatch(p -> p.completed)) return false;
        notes.completedSites.add(site);
        patches.forEach(p -> p.completed = true);
        saved.markDirty();
        return true;
    }
    /** Called only after RestorationManager has freshly verified the selected reach. */
    public static int award(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        Evaluation evaluation = evaluate(player, table);
        int marks = evaluation.preview.availableMarks();
        if (marks <= 0) return 0;
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return 0;
        // Cap allocation with the wallet; overflow evidence remains available for later claims.
        long limit = Math.min(
                evaluation.availableUnits,
                (long) marks * RestorationCredit.UNITS_PER_MARK + 49 - notes.restorationCreditRemainder);
        long remaining = limit;
        for (var change : evaluation.changes) {
            long amount = Math.min(remaining, change.unpaid);
            change.record.creditedUnits += amount;
            remaining -= amount;
            if (remaining == 0) break;
        }
        long allocated = limit - remaining;
        int before = notes.restorationMarksEarned;
        notes.restorationCreditRemainder =
                (int) ((notes.restorationCreditRemainder + allocated) % RestorationCredit.UNITS_PER_MARK);
        notes.restorationMarks += marks;
        notes.restorationMarksEarned = Math.min(1_000_000, before + marks);
        saved.markDirty();
        int forage = RestorationCredit.forageAwards(before, notes.restorationMarksEarned);
        if (forage > 0) give(player, new ItemStack(BeaverContent.FORAGE_BUNDLE, forage));
        player.sendMessage(
                Text.literal("River quality improved by " + evaluation.preview.uplift() + " points. Earned " + marks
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
                    case "boardwalk_corner" -> new ItemStack(RiverkeeperBuildings.BOARDWALK_CORNER, 4);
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
