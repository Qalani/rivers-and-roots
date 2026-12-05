package dev.riversandroots.restoration.survey;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.ecology.RiverForm;
import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.core.AssessedTask;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.HabitatAssessment;
import dev.riversandroots.restoration.core.HabitatPlan;
import dev.riversandroots.restoration.core.PlannedGoal;
import dev.riversandroots.restoration.core.TaskKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.util.math.BlockPos;

/** Stable, localized restoration goals assessed from current physical habitat evidence. */
public final class SurveyChallenges {
    private SurveyChallenges() {}

    public enum Kind {
        CHANNEL,
        BIODIVERSITY,
        RIFFLE,
        DEEP_REFUGE,
        SIDE_POOL,
        BRUSHWOOD,
        BALANCE,
        AQUATIC_PLANTS,
        FLOWER_BANK,
        CANOPY,
        PLANTED_MARGIN;

        private final TaskKind taskKind =
                new TaskKind(Ecosystems.RIVER, name().toLowerCase(Locale.ROOT), name(), name().equals("BALANCE"));

        /** The qualified kind, such as {@code river:riffle}; its saved name stays the enum name. */
        public TaskKind taskKind() {
            return taskKind;
        }

        public static Kind of(TaskKind kind) {
            if (!Ecosystems.RIVER.equals(kind.ecosystem())) throw new IllegalArgumentException("Not a river task");
            return valueOf(kind.saveName());
        }
    }

    public record Goal(String key, Kind kind, BlockPos anchor, int radius, int required) implements PlannedGoal {
        @Override
        public TaskKind taskKind() {
            return kind.taskKind();
        }

        public Goal {
            anchor = anchor.toImmutable();
            radius = Math.clamp(radius, 1, 300);
            required = Math.clamp(required, 1, 4096);
        }
    }

    public record Plan(BlockPos seed, int range, List<Goal> goals) implements HabitatPlan {
        public Plan {
            seed = seed.toImmutable();
            range = Math.clamp(range, 8, 300);
            goals = List.copyOf(goals);
        }
    }

    public record Task(
            Goal goal,
            String title,
            String instruction,
            int current,
            int required,
            boolean complete,
            List<BlockPos> targets,
            int color)
            implements AssessedTask {
        public Task {
            targets = List.copyOf(targets);
        }
    }

    public record Assessment(
            int quality,
            String summary,
            List<Task> tasks,
            int waterCells,
            int biodiversityGroups,
            int shallowCells,
            int deepCells,
            int vegetatedCells,
            int openCells,
            int barrierEdges)
            implements HabitatAssessment {
        public Assessment {
            tasks = List.copyOf(tasks);
        }

        @Override
        public boolean complete() {
            return !tasks.isEmpty() && tasks.stream().allMatch(Task::complete);
        }
    }

    /** Generate once from real deficiencies, then retain the anchors/quantities on resurvey. */
    public static Plan createPlan(RiverSection section, int range) {
        if (section.water().isEmpty()) return new Plan(section.seed(), range, List.of());
        RestorationTier tier = RestorationTier.fromRange(range);
        Index index = new Index(section);
        List<Zone> zones = index.zones();
        // At most64 spatially distributed analysis patches, regardless of reach size.
        List<Zone> sampled = new ArrayList<>();
        int bands = Math.max(1, tier.ordinal() + 1), span = Math.max(1, section.maxPathDistance());
        for (int band = 0; band < bands; band++) {
            final int wanted = band;
            zones.stream()
                    .filter(z -> Math.min(bands - 1, z.path * bands / (span + 1)) == wanted)
                    .sorted(Comparator.comparingDouble(Zone::deficiency)
                            .reversed()
                            .thenComparingLong(z -> z.anchor.asLong()))
                    .limit(64 / bands)
                    .forEach(sampled::add);
        }
        Map<String, Candidate> unique = new java.util.LinkedHashMap<>();
        for (Zone zone : sampled)
            for (Candidate candidate : candidates(zone, index, tier))
                if (!assessGoal(candidate.goal, section, index, 0).complete())
                    unique.putIfAbsent(candidate.goal.key(), candidate);
        List<Candidate> pool = new ArrayList<>(unique.values()), chosen = new ArrayList<>();
        Map<Kind, Integer> kinds = new java.util.EnumMap<>(Kind.class);
        int maxPerKind = tier == RestorationTier.SMALL ? 1 : tier == RestorationTier.MEDIUM ? 2 : 3;
        while (chosen.size() < tier.goalBudget() - 1 && !pool.isEmpty()) {
            Candidate best = null;
            double bestScore = -Double.MAX_VALUE;
            for (Candidate c : pool) {
                if (kinds.getOrDefault(c.goal.kind(), 0) >= maxPerKind) continue;
                if (c.goal.kind() == Kind.SIDE_POOL
                        && kinds.getOrDefault(Kind.SIDE_POOL, 0) >= (tier.ordinal() >= 2 ? 2 : 1)) continue;
                double distance = chosen.isEmpty()
                        ? 20
                        : chosen.stream()
                                .mapToDouble(v -> Math.sqrt(horizontal(v.goal.anchor(), c.goal.anchor())))
                                .min()
                                .orElse(20);
                boolean conflict = chosen.stream()
                        .anyMatch(v -> depthWork(v.goal.kind())
                                && depthWork(c.goal.kind())
                                && v.goal.kind() != c.goal.kind()
                                && horizontal(v.goal.anchor(), c.goal.anchor()) < 81);
                if (conflict) continue;
                double score = c.priority + (kinds.containsKey(c.goal.kind()) ? 0 : 20) + Math.min(32, distance * 1.5);
                // A close repeat of the same kind adds little useful work.
                if (chosen.stream()
                        .anyMatch(v ->
                                v.goal.kind() == c.goal.kind() && horizontal(v.goal.anchor(), c.goal.anchor()) < 144))
                    score -= 100;
                if (score > bestScore
                        || (score == bestScore && best != null && c.goal.key().compareTo(best.goal.key()) < 0)) {
                    best = c;
                    bestScore = score;
                }
            }
            if (best == null || bestScore < 0) break;
            chosen.add(best);
            pool.remove(best);
            kinds.merge(best.goal.kind(), 1, Integer::sum);
        }
        // Geographic ordering makes the sequence a walk through the reach.
        chosen.sort(Comparator.comparingInt((Candidate c) -> c.path).thenComparing(c -> c.goal.key()));
        List<Goal> goals = new ArrayList<>();
        chosen.forEach(c -> goals.add(c.goal));
        goals.add(new Goal("living_reach", Kind.BALANCE, section.seed(), range, 70 + tier.ordinal() * 3));
        return new Plan(section.seed(), range, goals);
    }

    private static boolean depthWork(Kind kind) {
        return kind == Kind.RIFFLE || kind == Kind.DEEP_REFUGE;
    }

    private static List<Candidate> candidates(Zone zone, Index index, RestorationTier tier) {
        int radius = 4 + tier.ordinal(), size = zone.cells.size(), groups = Integer.bitCount(zone.mask & 15);
        RiverForm form = zone.form();
        double greenTarget = form.greeneryTarget();
        int groupTarget = form.groupTarget();
        if (size == 0) return List.of();
        double open = zone.open / (double) size,
                green = zone.green / (double) size,
                shallow = zone.shallow / (double) size,
                deep = zone.deep / (double) size;
        // An already balanced natural patch is preserved; tasks are not a fixed checklist.
        if (open >= .75
                && green >= greenTarget
                && groups >= groupTarget
                && shallow >= form.shallowTarget() * .8
                && deep >= form.deepTarget() * .8
                && zone.barriers <= size / 2) return List.of();
        BlockPos anchor = zone.anchor;
        var local = index.waterNear(anchor, radius);
        var banks = index.banksNear(anchor, radius);
        int available =
                (int) banks.stream().filter(RiverSection.BankCell::plantable).count();
        List<Candidate> out = new ArrayList<>();
        int scale = tier.ordinal();
        if (open < .70 || zone.barriers > size * .7) {
            BlockPos worst = local.stream()
                    .max(Comparator.comparingInt(c -> c.barrierEdges() * 2 + (c.open() ? 0 : 4)))
                    .map(RiverSection.WaterCell::pos)
                    .orElse(anchor);
            var patch = index.waterNear(worst, radius);
            int need = Math.max(1, (int) Math.ceil(patch.size() * .75));
            add(
                    out,
                    Kind.CHANNEL,
                    worst,
                    radius,
                    need,
                    80 + (1 - open) * 30 + zone.barriers / (double) size,
                    zone.path);
        }
        if (green < greenTarget && available > 0)
            add(
                    out,
                    Kind.PLANTED_MARGIN,
                    anchor,
                    radius,
                    Math.max(1, (int) Math.ceil(local.size() * greenTarget)),
                    65 + (1 - green) * 30,
                    zone.path);
        if (groups < groupTarget && available > 0)
            add(
                    out,
                    Kind.BIODIVERSITY,
                    anchor,
                    radius,
                    size < 4 ? Math.min(2, groupTarget) : groupTarget,
                    62 + (groupTarget - groups) * 8,
                    zone.path);
        if ((zone.mask & RiverSection.FLOWERS) == 0 && available >= 2 && groups < groupTarget)
            add(out, Kind.FLOWER_BANK, anchor, radius, Math.min(available, 2 + scale), 56, zone.path);
        if ((zone.mask & RiverSection.AQUATIC) == 0 && open > .45)
            add(
                    out,
                    Kind.AQUATIC_PLANTS,
                    anchor,
                    radius,
                    Math.max(1, Math.min(local.size() / 2, 4 + scale * 3)),
                    53,
                    zone.path);
        if (shallow < .15 && deep > .45) {
            int n = Math.clamp(index.waterNear(anchor, 2).size() / 3, 1, 3 + scale * 2);
            add(out, Kind.RIFFLE, anchor, 2, n, 72 + (1 - shallow) * 12, zone.path);
        }
        if (deep < .15 && shallow > .45) {
            int n = Math.clamp(index.waterNear(anchor, 2).size() / 3, 1, 3 + scale * 2);
            add(out, Kind.DEEP_REFUGE, anchor, 2, n, 74 + (1 - deep) * 12, zone.path);
        }
        int cover =
                (int) banks.stream().filter(RiverSection.BankCell::woodyCover).count();
        if (cover < 2 && available >= 2 && form.woodyTarget() > 0)
            add(out, Kind.BRUSHWOOD, anchor, radius, Math.min(available, 2 + scale), 48, zone.path);
        if (form.wantsCanopy() && zone.canopy < Math.max(1, size / 8) && available >= 3 && green < greenTarget)
            add(
                    out,
                    Kind.CANOPY,
                    anchor,
                    radius,
                    Math.max(1, Math.min(local.size() / 3, 4 + scale * 3)),
                    45,
                    zone.path);
        // Side pools suit narrow, unsheltered reaches; wide wetlands and existing
        // diverse pools do not receive obligatory excavation jobs.
        int length = Math.max(zone.maxX - zone.minX + 1, zone.maxZ - zone.minZ + 1);
        if (size / (double) Math.max(1, length) <= 4.2 && cover < 2 && available >= 4 && (deep < .2 || green < .5)) {
            BlockPos site = poolSite(index, zone);
            if (site != null) add(out, Kind.SIDE_POOL, site, 1, 6 + scale, 58, zone.path);
        }
        return out;
    }

    private static void add(
            List<Candidate> list, Kind kind, BlockPos anchor, int radius, int required, double priority, int path) {
        String key = kind.name().toLowerCase(java.util.Locale.ROOT) + "_" + anchor.getX() + "_" + anchor.getZ();
        list.add(new Candidate(new Goal(key, kind, anchor, radius, required), priority, path));
    }

    private record Candidate(Goal goal, double priority, int path) {}

    public static Assessment assess(Plan plan, RiverSection section) {
        Index index = new Index(section);
        int water = section.water().size(), open = 0, green = 0, shallow = 0, deep = 0, barriers = 0, mask = 0;
        for (var c : section.water()) {
            if (c.open()) open++;
            if (c.plantMask() != 0) green++;
            if (c.depth() == 1) shallow++;
            if (c.depth() >= 2) deep++;
            barriers += c.barrierEdges();
            mask |= c.plantMask();
        }
        int cover = (int) section.banks().stream()
                .filter(RiverSection.BankCell::woodyCover)
                .count();
        int groups = Integer.bitCount(mask & 15);
        int quality = RiverEcology.quality(section);
        List<Task> tasks = new ArrayList<>();
        for (Goal goal : plan.goals()) tasks.add(assessGoal(goal, section, index, quality));
        String summary = water == 0
                ? "No connected water at the saved river anchor. Restore water there and survey again."
                : RiverEcology.dominantForm(section).title() + " • Connected water: " + water + " blocks • Open: "
                        + percent(open, water) + "% • Vegetated: " + percent(green, water) + "% • Plant groups: "
                        + groups + "/4 • Shallows: " + shallow + " • Refuge depth: " + deep;
        if (section.missingColumns() > 0)
            summary += ". " + section.missingColumns()
                    + " unknown terrain columns remain; follow the exploration markers.";
        if (section.retainedWaterCells() > 0)
            summary +=
                    ". Includes " + section.retainedWaterCells() + " saved water observations from earlier fieldwork.";
        if (section.capacityLimited()) summary += ". Explicit survey capacity reached; this result is incomplete.";
        if (section.limited())
            summary += ". Survey boundary follows up to " + plan.range() + " water steps from its anchor.";
        return new Assessment(quality, summary, tasks, water, groups, shallow, deep, green, open, barriers);
    }

    private static Task assessGoal(Goal goal, RiverSection section, Index index, int quality) {
        var local = goal.kind() == Kind.BALANCE
                ? List.<RiverSection.WaterCell>of()
                : index.waterNear(goal.anchor(), goal.radius());
        var localBanks = goal.kind() == Kind.BALANCE
                ? List.<RiverSection.BankCell>of()
                : index.banksNear(goal.anchor(), goal.radius());
        List<BlockPos> targets = new ArrayList<>();
        int current = 0;
        String title, instruction;
        int color;
        switch (goal.kind()) {
            case CHANNEL -> {
                title = "Give the river room";
                color = 0x4CBED4;
                current = (int) local.stream()
                        .filter(c -> c.open() && c.barrierEdges() <= 1)
                        .count();
                instruction = "Keep " + goal.required()
                        + " water blocks in this reach open, with at most one built barrier beside each. Thin obstructing reeds and remove highlighted walls/fences; keep bank vegetation.";
                localBanks.stream()
                        .filter(RiverSection.BankCell::barrier)
                        .map(b -> b.pos().down())
                        .limit(12)
                        .forEach(targets::add);
                local.stream()
                        .filter(c -> !c.open() || c.barrierEdges() > 1)
                        .map(RiverSection.WaterCell::pos)
                        .limit(16 - targets.size())
                        .forEach(targets::add);
            }
            case BIODIVERSITY -> {
                title = "Mix the bank planting";
                color = 0xA6D36C;
                int mask = 0;
                for (var c : local) mask |= c.plantMask();
                for (var b : localBanks) mask |= b.plantMask();
                current = Integer.bitCount(mask & 15);
                instruction = "Establish " + goal.required()
                        + " plant groups around this bank: reeds/rushes, flowers/Marsh Iris, aquatic plants, and woody growth. Groups here: "
                        + plantNames(mask) + ".";
                localBanks.stream()
                        .filter(b -> b.plantable() && (b.plantMask() & 15) == 0)
                        .map(RiverSection.BankCell::pos)
                        .limit(12)
                        .forEach(targets::add);
                if (targets.isEmpty())
                    local.stream().map(RiverSection.WaterCell::pos).limit(6).forEach(targets::add);
            }
            case RIFFLE -> {
                title = "Shape a shallow riffle";
                color = 0xE5C76F;
                current = (int) local.stream()
                        .filter(c -> c.depth() == 1 && c.riffleBed())
                        .count();
                instruction = "Make " + goal.required()
                        + " highlighted water columns one block deep over Riffle Gravel (natural gravel also counts). Raise a deep bed by placing gravel one block below the surface; leave water above it.";
                local.stream()
                        .filter(c -> c.depth() != 1 || !c.riffleBed())
                        .map(c -> c.pos().down())
                        .limit(12)
                        .forEach(targets::add);
            }
            case DEEP_REFUGE -> {
                title = "Make a cool refuge";
                color = 0x648FD8;
                current = (int) local.stream()
                        .filter(c -> c.depth() >= 2 && c.depth() <= 3)
                        .count();
                instruction = "Create " + goal.required()
                        + " connected water columns two or three blocks deep in this pocket. Dig the marked bed, then let water fill it. If too deep, raise the bottom with Riffle Gravel.";
                local.stream()
                        .filter(c -> c.depth() < 2 || c.depth() > 3)
                        .map(c -> c.pos().down(c.depth() < 2 ? c.depth() : 3))
                        .limit(12)
                        .forEach(targets::add);
            }
            case SIDE_POOL -> {
                title = "Reconnect a side pool";
                color = 0xB697DB;
                current = (int) local.stream()
                        .filter(c -> c.depth() >= 1 && c.depth() <= 2)
                        .count();
                instruction = "Excavate and fill at least " + goal.required()
                        + " cells of this 3×3 bank footprint with one- or two-block-deep water. Connect its near edge to the river at the same level. This prepares future beaver habitat; no beavers are required.";
                Set<Long> suitable = new HashSet<>();
                local.stream()
                        .filter(c -> c.depth() >= 1 && c.depth() <= 2)
                        .forEach(c -> suitable.add(column(c.pos())));
                for (int dx = -goal.radius(); dx <= goal.radius(); dx++)
                    for (int dz = -goal.radius(); dz <= goal.radius(); dz++) {
                        BlockPos p = goal.anchor().add(dx, 0, dz);
                        if (!suitable.contains(column(p))) targets.add(p);
                    }
            }
            case BRUSHWOOD -> {
                title = "Add woody shelter";
                color = 0xC28B5C;
                current = (int) localBanks.stream()
                        .filter(RiverSection.BankCell::woodyCover)
                        .count();
                instruction = "Place " + goal.required()
                        + " Brushwood Bundles or natural logs on the nearby dry bank. Keep the pool mouth open. Existing logs and mangrove roots also provide shelter.";
                localBanks.stream()
                        .filter(b -> !b.woodyCover() && !b.barrier() && b.plantable())
                        .map(RiverSection.BankCell::pos)
                        .limit(8)
                        .forEach(targets::add);
            }
            case AQUATIC_PLANTS -> {
                title = "Bring back aquatic planting";
                color = 0x64C7BB;
                current = (int) local.stream()
                        .filter(c -> (c.plantMask() & RiverSection.AQUATIC) != 0)
                        .count();
                instruction = "Support aquatic plants beside " + goal.required()
                        + " water columns in this patch. Plant seagrass on the submerged bed or place lily pads, leaving the main passage open.";
                local.stream()
                        .filter(c -> (c.plantMask() & RiverSection.AQUATIC) == 0)
                        .map(RiverSection.WaterCell::pos)
                        .limit(12)
                        .forEach(targets::add);
            }
            case FLOWER_BANK -> {
                title = "Create a flowering bank";
                color = 0xD5A1DD;
                current = (int) localBanks.stream()
                        .filter(b -> (b.plantMask() & RiverSection.FLOWERS) != 0)
                        .count();
                instruction = "Establish " + goal.required()
                        + " separate flowered bank columns here. Marsh Iris suits wet margins; other flowers count on suitable dry soil. Keep flowers around the water rather than filling it.";
                localBanks.stream()
                        .filter(b -> b.plantable() && (b.plantMask() & RiverSection.FLOWERS) == 0)
                        .map(RiverSection.BankCell::pos)
                        .limit(12)
                        .forEach(targets::add);
            }
            case CANOPY -> {
                title = "Restore patches of leafy shade";
                color = 0x7EA85B;
                current = (int) local.stream()
                        .filter(c -> (c.plantMask() & RiverSection.CANOPY) != 0)
                        .count();
                instruction = "Bring leafy shade beside or above " + goal.required()
                        + " water columns. Grow bank saplings or add leaf blocks within eight blocks above the water; keep the channel open beneath the canopy.";
                local.stream()
                        .filter(c -> (c.plantMask() & RiverSection.CANOPY) == 0)
                        .map(c -> c.pos().up(3))
                        .limit(12)
                        .forEach(targets::add);
            }
            case PLANTED_MARGIN -> {
                title = "Reconnect the planted margins";
                color = 0x8BCB6D;
                current = (int)
                        local.stream().filter(c -> (c.plantMask() & 15) != 0).count();
                instruction = "Plant beside " + goal.required()
                        + " water columns in this bare section. Spread reeds, rushes, Marsh Iris, aquatic plants and woody growth along the marked margins; vegetation within three blocks of water counts.";
                localBanks.stream()
                        .filter(b -> b.plantable() && (b.plantMask() & 15) == 0)
                        .map(RiverSection.BankCell::pos)
                        .limit(12)
                        .forEach(targets::add);
                if (targets.isEmpty())
                    local.stream()
                            .filter(c -> (c.plantMask() & 15) == 0)
                            .map(RiverSection.WaterCell::pos)
                            .limit(8)
                            .forEach(targets::add);
            }
            case BALANCE -> {
                title = "A living river reach";
                color = 0x71C995;
                current = quality;
                instruction = "Reach habitat quality " + goal.required()
                        + "/100 by retaining open water, spreading mixed plants along the banks, keeping shallow and deeper pockets, and adding woody cover. "
                        + balanceAdvice(section);
                section.water().stream()
                        .filter(c -> c.plantMask() == 0 || !c.open() || c.barrierEdges() > 1)
                        .map(RiverSection.WaterCell::pos)
                        .limit(12)
                        .forEach(targets::add);
            }
            default -> throw new IllegalStateException("Unknown restoration task");
        }
        boolean complete = !section.water().isEmpty() && current >= goal.required();
        if (complete) targets = List.of(goal.anchor());
        else if (targets.isEmpty()) targets = List.of(goal.anchor());
        return new Task(
                goal,
                title,
                instruction,
                Math.min(current, goal.required()),
                goal.required(),
                complete,
                targets,
                color);
    }

    private static String balanceAdvice(RiverSection s) {
        if (s.water().isEmpty()) return "First restore connected water at the survey anchor.";
        RiverForm form = RiverEcology.dominantForm(s);
        int open = 0, green = 0, mask = 0, shallow = 0, deep = 0, blocked = 0;
        for (var c : s.water()) {
            if (c.open()) open++;
            if (c.plantMask() != 0) green++;
            mask |= c.plantMask();
            if (c.depth() == 1) shallow++;
            if (c.depth() >= 2 && c.depth() <= 3) deep++;
            blocked += c.barrierEdges();
        }
        if (open < s.water().size() * .65)
            return "Next: thin vegetation growing inside the channel while preserving planted banks.";
        if (green < s.water().size() * form.greeneryTarget())
            return "Next: spread bank vegetation beside the bare highlighted water, suited to this "
                    + form.title().toLowerCase(java.util.Locale.ROOT) + ".";
        if (Integer.bitCount(mask & 15) < form.groupTarget())
            return "Next: add another plant group, such as Marsh Iris, seagrass, leaves or saplings.";
        if (shallow == 0 || deep == 0) return "Next: retain both one-block shallows and two/three-block refuge water.";
        if (blocked > s.water().size()) return "Next: replace excessive built channel barriers with planted banks.";
        return "Keep the completed features intact and refresh the survey to verify the whole reach.";
    }

    private static BlockPos poolSite(Index index, Zone zone) {
        for (var c : zone.cells)
            for (int[] d : new int[][] {{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
                BlockPos p = c.pos().add(d[0], 0, d[1]);
                var bank = index.bankColumns.get(column(p));
                if (bank == null
                        || !bank.plantable()
                        || bank.barrier()
                        || Math.abs(bank.pos().getY() - p.getY()) > 2) continue;
                if (index.waterNear(p, 1).size() > 2) continue;
                int dry = 0;
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++) {
                        var b = index.bankColumns.get(column(p.add(dx, 0, dz)));
                        if (b != null
                                && !b.barrier()
                                && b.plantable()
                                && Math.abs(b.pos().getY() - p.getY()) <= 2) dry++;
                    }
                if (dry >= 6) return p;
            }
        return null;
    }

    private static final class Zone {
        final List<RiverSection.WaterCell> cells = new ArrayList<>();
        final int[] forms = new int[RiverForm.values().length];
        BlockPos anchor;
        int path,
                open,
                green,
                shallow,
                deep,
                canopy,
                barriers,
                mask,
                minX = Integer.MAX_VALUE,
                maxX = Integer.MIN_VALUE,
                minZ = Integer.MAX_VALUE,
                maxZ = Integer.MIN_VALUE;

        void add(RiverSection.WaterCell c) {
            cells.add(c);
            forms[c.form().ordinal()]++;
            if (anchor == null || c.pathDistance() < path) {
                anchor = c.pos();
                path = c.pathDistance();
            }
            if (c.open()) open++;
            if ((c.plantMask() & 15) != 0) green++;
            if (c.depth() == 1) shallow++;
            if (c.depth() >= 2) deep++;
            if ((c.plantMask() & RiverSection.CANOPY) != 0) canopy++;
            barriers += c.barrierEdges();
            mask |= c.plantMask();
            minX = Math.min(minX, c.pos().getX());
            maxX = Math.max(maxX, c.pos().getX());
            minZ = Math.min(minZ, c.pos().getZ());
            maxZ = Math.max(maxZ, c.pos().getZ());
        }

        RiverForm form() {
            int best = 0;
            for (int i = 1; i < forms.length; i++) if (forms[i] > forms[best]) best = i;
            return RiverForm.values()[best];
        }

        double deficiency() {
            return cells.isEmpty()
                    ? 0
                    : 2.0 * Math.max(0, form().greeneryTarget() - green / (double) cells.size())
                            + (cells.size() - open) / (double) cells.size()
                            + barriers / (double) cells.size()
                            + (form().groupTarget() - Math.min(form().groupTarget(), Integer.bitCount(mask & 15))) * .3;
        }

        void chooseAnchor() {
            double x = (minX + maxX) * .5, z = (minZ + maxZ) * .5;
            RiverSection.WaterCell best = null;
            double score = -Double.MAX_VALUE;
            for (var c : cells) {
                double d = (c.pos().getX() - x) * (c.pos().getX() - x)
                        + (c.pos().getZ() - z) * (c.pos().getZ() - z);
                double s = c.barrierEdges() * 8 + (c.open() ? 0 : 6) + ((c.plantMask() & 15) == 0 ? 4 : 0) - d * .01;
                if (s > score) {
                    score = s;
                    best = c;
                }
            }
            if (best != null) {
                anchor = best.pos();
                path = best.pathDistance();
            }
        }
    }
    /** Eight-block buckets avoid rescanning a 98k-cell reach once per goal. */
    private static final class Index {
        final Map<Long, List<RiverSection.WaterCell>> waterBuckets = new HashMap<>();
        final Map<Long, List<RiverSection.BankCell>> bankBuckets = new HashMap<>();
        final Map<Long, RiverSection.BankCell> bankColumns = new HashMap<>();
        final Map<Long, Zone> zones = new java.util.LinkedHashMap<>();

        Index(RiverSection section) {
            for (var c : section.water()) {
                waterBuckets
                        .computeIfAbsent(bucket(c.pos().getX(), c.pos().getZ()), k -> new ArrayList<>())
                        .add(c);
                long zone = column(
                        Math.floorDiv(c.pos().getX() - section.seed().getX(), 16),
                        Math.floorDiv(c.pos().getZ() - section.seed().getZ(), 16));
                zones.computeIfAbsent(zone, k -> new Zone()).add(c);
            }
            for (var b : section.banks()) {
                bankBuckets
                        .computeIfAbsent(bucket(b.pos().getX(), b.pos().getZ()), k -> new ArrayList<>())
                        .add(b);
                bankColumns.put(column(b.pos()), b);
            }
        }

        List<Zone> zones() {
            List<Zone> result = new ArrayList<>(zones.values());
            result.forEach(Zone::chooseAnchor);
            return result;
        }

        List<RiverSection.WaterCell> waterNear(BlockPos p, int radius) {
            List<RiverSection.WaterCell> out = new ArrayList<>();
            for (int x = Math.floorDiv(p.getX() - radius, 8); x <= Math.floorDiv(p.getX() + radius, 8); x++)
                for (int z = Math.floorDiv(p.getZ() - radius, 8); z <= Math.floorDiv(p.getZ() + radius, 8); z++) {
                    var cells = waterBuckets.get(column(x, z));
                    if (cells != null)
                        for (var c : cells)
                            if (inside(c.pos(), p, radius) && Math.abs(c.pos().getY() - p.getY()) <= 3) out.add(c);
                }
            return out;
        }

        List<RiverSection.BankCell> banksNear(BlockPos p, int radius) {
            List<RiverSection.BankCell> out = new ArrayList<>();
            for (int x = Math.floorDiv(p.getX() - radius, 8); x <= Math.floorDiv(p.getX() + radius, 8); x++)
                for (int z = Math.floorDiv(p.getZ() - radius, 8); z <= Math.floorDiv(p.getZ() + radius, 8); z++) {
                    var cells = bankBuckets.get(column(x, z));
                    if (cells != null)
                        for (var b : cells)
                            if (inside(b.pos(), p, radius) && Math.abs(b.pos().getY() - p.getY()) <= 5) out.add(b);
                }
            return out;
        }

        private static long bucket(int x, int z) {
            return column(Math.floorDiv(x, 8), Math.floorDiv(z, 8));
        }
    }

    private static String plantNames(int mask) {
        List<String> names = new ArrayList<>();
        if ((mask & RiverSection.REEDS) != 0) names.add("reeds");
        if ((mask & RiverSection.FLOWERS) != 0) names.add("flowers");
        if ((mask & RiverSection.AQUATIC) != 0) names.add("aquatic");
        if ((mask & RiverSection.WOODY) != 0) names.add("woody");
        return names.isEmpty() ? "none yet" : String.join(", ", names);
    }

    private static boolean inside(BlockPos p, BlockPos anchor, int radius) {
        return Math.abs(p.getX() - anchor.getX()) <= radius && Math.abs(p.getZ() - anchor.getZ()) <= radius;
    }

    private static double horizontal(BlockPos a, BlockPos b) {
        long x = (long) a.getX() - b.getX(), z = (long) a.getZ() - b.getZ();
        return (double) x * x + (double) z * z;
    }

    private static int percent(int n, int d) {
        return d == 0 ? 0 : (int) Math.round(n * 100.0 / d);
    }
}
