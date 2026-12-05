package dev.riversandroots.restoration.woodland;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.core.AssessedTask;
import dev.riversandroots.restoration.core.EvidencePart;
import dev.riversandroots.restoration.core.HabitatAssessment;
import dev.riversandroots.restoration.core.HabitatPlan;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.core.PlannedGoal;
import dev.riversandroots.restoration.core.TaskKind;
import dev.riversandroots.restoration.core.TaskPlanner;
import dev.riversandroots.restoration.core.TierSpec;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import net.minecraft.util.math.BlockPos;

/**
 * Woodland tasks: chosen once from real deficiencies in spread-out patches of the wood, then kept on resurvey. Each
 * goal is assessed, and its receipts evidenced, from observed cells only.
 */
public final class WoodlandPlanner implements TaskPlanner {
    public static final WoodlandPlanner INSTANCE = new WoodlandPlanner();

    public enum Kind {
        DEADWOOD("deadwood", "Leave dead wood", 0x9C7A4E),
        CLEARING("clearing", "Open a clearing", 0xE7D36F),
        UNDERSTOREY("understorey", "Thicken the understorey", 0x7DBF5A),
        SPECIES("species", "Mix the tree species", 0x4FA36B),
        SOFT_EDGE("soft_edge", "Soften a hard edge", 0xC9A0DC),
        STREAM_SHADE("stream_shade", "Shade the stream with bankside trees", 0x5FB7C9),
        LIVING_WOOD("living_wood", "A living wood", 0x2E8B57);

        private final TaskKind taskKind;
        private final String title;
        private final int colour;

        Kind(String path, String title, int colour) {
            this.taskKind = TaskKind.qualified(WoodlandEcosystem.ID, path, path.equals("living_wood"));
            this.title = title;
            this.colour = colour;
        }

        public TaskKind taskKind() {
            return taskKind;
        }

        public String title() {
            return title;
        }

        public static Kind of(TaskKind kind) {
            for (var k : values()) if (k.taskKind.equals(kind) || k.taskKind.named(kind.saveName())) return k;
            throw new IllegalArgumentException("Not a woodland task: " + kind);
        }
    }

    public record Goal(String key, Kind kind, BlockPos anchor, int radius, int required) implements PlannedGoal {
        public Goal {
            anchor = anchor.toImmutable();
            radius = Math.clamp(radius, 1, 256);
            required = Math.clamp(required, 1, 4096);
        }

        @Override
        public TaskKind taskKind() {
            return kind.taskKind();
        }
    }

    public record Plan(BlockPos seed, int range, List<Goal> goals) implements HabitatPlan {
        public Plan {
            seed = seed.toImmutable();
            range = Math.clamp(range, 8, 256);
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

    public record Assessment(int quality, String summary, List<Task> tasks) implements HabitatAssessment {
        public Assessment {
            tasks = List.copyOf(tasks);
        }

        @Override
        public boolean complete() {
            return !tasks.isEmpty() && tasks.stream().allMatch(Task::complete);
        }
    }

    /**
     * Receipt evidence: a cell's even column, with its odd column as the source, so a part is already paid when
     * either column is. Soft edges are paid by the open-land columns that soften them.
     */
    public record Part(BlockPos pos, int groups, List<BlockPos> sources) implements EvidencePart {
        public Part {
            pos = pos.toImmutable();
            sources = List.copyOf(sources);
        }

        static Part cell(WoodlandSection.Cell cell, int groups) {
            return new Part(cell.pos(), groups, List.of(cell.pos().east()));
        }
    }

    /** Groups for understorey evidence: a shrub counts fully, a sapling at most as much again as the shrubs. */
    static final int SHRUB = 1, SAPLING = 2;

    private WoodlandPlanner() {}

    // Planning

    @Override
    public Plan createPlan(HabitatSection habitat, int range) {
        var section = (WoodlandSection) habitat;
        var tier = WoodlandEcosystem.INSTANCE.tier(RestorationTier.fromId(sizeIndex(range)));
        if (section.cells().isEmpty()) return new Plan(section.seed(), range, List.of());
        var index = new Index(section);
        int bands = tier.size().ordinal() + 1, span = Math.max(1, section.maxPathDistance());
        List<Zone> zones = index.zones();
        List<Zone> sampled = new ArrayList<>();
        for (int band = 0; band < bands; band++) {
            final int wanted = band;
            zones.stream()
                    .filter(z -> Math.min(bands - 1, z.distance * bands / (span + 1)) == wanted)
                    .sorted(Comparator.comparingDouble(Zone::deficiency)
                            .reversed()
                            .thenComparingLong(z -> z.anchor.pos().asLong()))
                    .limit(64 / bands)
                    .forEach(sampled::add);
        }
        Map<String, Candidate> unique = new LinkedHashMap<>();
        for (Zone zone : sampled)
            for (Candidate candidate : candidates(zone, index, tier))
                if (!assessGoal(candidate.goal, index, 0).complete())
                    unique.putIfAbsent(candidate.goal.key(), candidate);
        List<Candidate> pool = new ArrayList<>(unique.values()), chosen = new ArrayList<>();
        Map<Kind, Integer> kinds = new EnumMap<>(Kind.class);
        int maxPerKind = Math.min(3, tier.size().ordinal() + 1);
        while (chosen.size() < tier.goalBudget() - 1 && !pool.isEmpty()) {
            Candidate best = null;
            double bestScore = -Double.MAX_VALUE;
            for (Candidate c : pool) {
                if (kinds.getOrDefault(c.goal.kind(), 0) >= maxPerKind) continue;
                double distance = chosen.isEmpty()
                        ? 20
                        : chosen.stream()
                                .mapToDouble(v -> Math.sqrt(horizontal(v.goal.anchor(), c.goal.anchor())))
                                .min()
                                .orElse(20);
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
        // Ordering by distance from the table makes the sequence a walk through the wood.
        chosen.sort(Comparator.comparingInt((Candidate c) -> c.distance).thenComparing(c -> c.goal.key()));
        List<Goal> goals = new ArrayList<>();
        chosen.forEach(c -> goals.add(c.goal));
        goals.add(new Goal("living_wood", Kind.LIVING_WOOD, section.seed(), range, tier.wholeHabitatTarget()));
        return new Plan(section.seed(), range, goals);
    }

    /** The size whose woodland range covers {@code range}. */
    static int sizeIndex(int range) {
        for (var size : RestorationTier.values())
            if (range <= WoodlandEcosystem.INSTANCE.tier(size).range()) return size.ordinal();
        return RestorationTier.HUGE.ordinal();
    }

    private record Candidate(Goal goal, double priority, int distance) {}

    private static List<Candidate> candidates(Zone zone, Index index, TierSpec tier) {
        int scale = tier.size().ordinal(), radius = 5 + scale;
        var form = zone.form();
        var t = form.targets();
        int n = zone.cells.size();
        if (n < 8) return List.of();
        List<Candidate> out = new ArrayList<>();
        var anchor = zone.anchor;
        double dead = zone.count(c -> c.deadWood() != 0) / (double) n,
                canopy = zone.count(WoodlandSection.Cell::hasCanopy) / (double) n,
                shrubs = zone.count(c -> c.understorey() != 0) / (double) n;
        if (dead < t.deadWood())
            add(out, Kind.DEADWOOD, anchor.pos(), radius, 3 + scale, 70 + (t.deadWood() - dead) * 200, zone.distance);
        if (canopy > t.canopyMax()) {
            var site = index.cellsNear(anchor.pos(), radius).stream()
                    .filter(c -> c.hasCanopy() && !index.nearVeteran(c))
                    .min(Comparator.comparingLong(c -> horizontal(c.pos(), anchor.pos())))
                    .orElse(null);
            if (site != null)
                add(
                        out,
                        Kind.CLEARING,
                        site.pos(),
                        radius,
                        6 + 2 * scale,
                        60 + (canopy - t.canopyMax()) * 150,
                        zone.distance);
        }
        if (shrubs < t.understorey()) {
            int local = index.cellsNear(anchor.pos(), radius).size();
            int need = Math.max(2, (int) Math.ceil(local * t.understorey()));
            add(
                    out,
                    Kind.UNDERSTOREY,
                    anchor.pos(),
                    radius,
                    need,
                    65 + (t.understorey() - shrubs) * 150,
                    zone.distance);
        }
        int species = speciesNear(index, anchor.pos(), radius + 2).size();
        if (species < t.species())
            add(
                    out,
                    Kind.SPECIES,
                    anchor.pos(),
                    radius + 2,
                    t.species(),
                    55 + (t.species() - species) * 10,
                    zone.distance);
        var edges = index.edgeCellsNear(anchor.pos(), radius);
        if (edges.size() >= 4) {
            double soft = edges.stream().mapToDouble(index::softness).sum() / edges.size();
            if (soft < t.softEdges() * .5) {
                var hard = edges.stream()
                        .filter(c -> index.softness(c) < 1)
                        .min(Comparator.comparingLong(c -> horizontal(c.pos(), anchor.pos())))
                        .orElse(edges.getFirst());
                add(out, Kind.SOFT_EDGE, hard.pos(), radius, edgeTarget(scale), 50 + (1 - soft) * 30, zone.distance);
            }
        }
        var banks = index.bankCellsNear(anchor.pos(), radius);
        long shaded = banks.stream().filter(WoodlandSection.Cell::hasCanopy).count();
        if (banks.size() >= edgeTarget(scale) && shaded < banks.size() * .5) {
            var bank = banks.stream()
                    .filter(c -> !c.hasCanopy())
                    .min(Comparator.comparingLong(c -> horizontal(c.pos(), anchor.pos())))
                    .orElse(banks.getFirst());
            add(
                    out,
                    Kind.STREAM_SHADE,
                    bank.pos(),
                    radius,
                    edgeTarget(scale),
                    45 + (banks.size() - shaded),
                    zone.distance);
        }
        return out;
    }

    private static int edgeTarget(int scale) {
        return scale == 3 ? 8 : 4 + scale;
    }

    private static void add(
            List<Candidate> list, Kind kind, BlockPos anchor, int radius, int required, double priority, int distance) {
        String key = kind.name().toLowerCase(Locale.ROOT) + "_" + anchor.getX() + "_" + anchor.getZ();
        list.add(new Candidate(new Goal(key, kind, anchor, radius, required), priority, distance));
    }

    // Assessment

    @Override
    public Assessment assess(HabitatPlan habitatPlan, HabitatSection habitat) {
        var plan = (Plan) habitatPlan;
        var section = (WoodlandSection) habitat;
        var index = new Index(section);
        int quality = WoodlandEcology.quality(section);
        List<Task> tasks = new ArrayList<>();
        for (Goal goal : plan.goals()) tasks.add(assessGoal(goal, index, quality));
        int cells = section.cells().size();
        long canopy =
                section.cells().stream().filter(WoodlandSection.Cell::hasCanopy).count();
        long dead = section.cells().stream().filter(c -> c.deadWood() != 0).count();
        int species = (int) section.cells().stream()
                .filter(WoodlandSection.Cell::hasCanopy)
                .map(WoodlandSection.Cell::species)
                .filter(s -> !s.isEmpty())
                .distinct()
                .count();
        String summary = cells == 0
                ? "No woodland at the saved anchor. Grow canopy there, or place a new table beside a wood."
                : WoodlandEcology.dominantForm(section).title() + " • Woodland: " + cells + " cells • Canopy: "
                        + percent(canopy, cells) + "% • Tree species: " + species + " • Dead wood: "
                        + percent(dead, cells) + "%";
        if (section.missingColumns() > 0)
            summary +=
                    ". " + section.missingColumns() + " unknown terrain cells remain; follow the exploration markers.";
        if (section.retainedCells() > 0)
            summary += ". Includes " + section.retainedCells() + " saved woodland observations from earlier fieldwork.";
        if (section.capacityLimited()) summary += ". Explicit survey capacity reached; this result is incomplete.";
        if (section.limited())
            summary += ". The survey covers chunks within " + plan.range() + " blocks of its anchor.";
        return new Assessment(quality, summary, tasks);
    }

    private static int percent(long part, int whole) {
        return whole == 0 ? 0 : (int) Math.round(part * 100.0 / whole);
    }

    private static Task assessGoal(Goal goal, Index index, int quality) {
        var parts = parts(goal, index);
        int current = goal.kind() == Kind.LIVING_WOOD ? quality : contribution(goal.kind(), parts, p -> false);
        boolean complete = current >= goal.required();
        List<BlockPos> targets = new ArrayList<>();
        String instruction;
        switch (goal.kind()) {
            case DEADWOOD -> {
                int kinds = 0;
                for (var p : parts) kinds |= p.groups();
                int kindCount = Integer.bitCount(kinds & 7);
                if (goal.required() >= 4 && kindCount < 2) complete = false;
                instruction = "Leave dead wood in " + goal.required()
                        + " places here: fallen logs on the ground, standing dead trunks without leaves, or mushrooms on wood"
                        + (goal.required() >= 4 ? ", of at least two kinds" : "") + ". Kinds here: "
                        + deadNames(kinds) + ".";
                index.cellsNear(goal.anchor(), goal.radius()).stream()
                        .filter(c -> c.deadWood() == 0)
                        .sorted(Comparator.comparingLong(c -> horizontal(c.pos(), goal.anchor())))
                        .limit(8)
                        .forEach(c -> targets.add(c.pos()));
            }
            case CLEARING -> {
                long field = parts.stream().filter(p -> p.groups() != 0).count();
                if (field * 2 < goal.required()) complete = false;
                instruction = "Open a glade of " + goal.required()
                        + " connected woodland cells without canopy, at least half with flowers, ferns or grass. Fell the marked trees; keep the big old ones.";
                index.cellsNear(goal.anchor(), goal.radius()).stream()
                        .filter(c -> c.hasCanopy() && !index.nearVeteran(c))
                        .sorted(Comparator.comparingLong(c -> horizontal(c.pos(), goal.anchor())))
                        .limit(12)
                        .forEach(c -> targets.add(c.pos()));
            }
            case UNDERSTOREY -> {
                instruction = "Grow shrubs in " + goal.required()
                        + " cells here: azalea, sweet berry bushes or low leafy bushes. Saplings count, but for no more than half.";
                index.cellsNear(goal.anchor(), goal.radius()).stream()
                        .filter(c -> c.understorey() == 0)
                        .sorted(Comparator.comparingLong(c -> horizontal(c.pos(), goal.anchor())))
                        .limit(12)
                        .forEach(c -> targets.add(c.pos()));
            }
            case SPECIES -> {
                var names = speciesNear(index, goal.anchor(), goal.radius());
                instruction = "Grow " + goal.required()
                        + " different kinds of tree to full height here. Saplings do not count until they grow. Species here: "
                        + (names.isEmpty() ? "none" : String.join(", ", names)) + ".";
                index.cellsNear(goal.anchor(), goal.radius()).stream()
                        .filter(c -> !c.hasCanopy())
                        .sorted(Comparator.comparingLong(c -> horizontal(c.pos(), goal.anchor())))
                        .limit(8)
                        .forEach(c -> targets.add(c.pos()));
            }
            case SOFT_EDGE -> {
                instruction = "Soften " + goal.required()
                        + " cells of this woodland edge: plant a band of shrubs, saplings, ferns or flowers on the open ground just outside the trees, and take away fences or walls there.";
                index.edgesNear(goal.anchor(), goal.radius()).stream()
                        .filter(e -> !e.scrub() || e.barrier())
                        .sorted(Comparator.comparingLong(e -> horizontal(e.pos(), goal.anchor())))
                        .limit(12)
                        .forEach(e -> targets.add(e.pos()));
            }
            case STREAM_SHADE -> {
                instruction = "Grow trees with canopy on " + goal.required()
                        + " land cells beside this water. Woodland pays for the trees on the bank; the water itself stays the river's.";
                index.bankCellsNear(goal.anchor(), goal.radius()).stream()
                        .filter(c -> !c.hasCanopy())
                        .sorted(Comparator.comparingLong(c -> horizontal(c.pos(), goal.anchor())))
                        .limit(12)
                        .forEach(c -> targets.add(c.pos()));
            }
            case LIVING_WOOD -> instruction = "Raise the whole wood's quality to " + goal.required()
                    + ". Every layer counts: canopy with glades, shrubs, field and ground layers, a mix of trees, dead wood, old trees and soft edges.";
            default -> throw new IllegalStateException("Unknown woodland task");
        }
        return new Task(
                goal,
                goal.kind().title(),
                instruction,
                current,
                goal.required(),
                complete,
                targets,
                goal.kind().colour);
    }

    private static String deadNames(int kinds) {
        List<String> names = new ArrayList<>();
        if ((kinds & WoodlandSection.FALLEN) != 0) names.add("fallen wood");
        if ((kinds & WoodlandSection.SNAG) != 0) names.add("standing dead wood");
        if ((kinds & WoodlandSection.FUNGI) != 0) names.add("fungi on wood");
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    private static Set<String> speciesNear(Index index, BlockPos anchor, int radius) {
        Set<String> names = new TreeSet<>();
        for (var c : index.cellsNear(anchor, radius))
            if (c.hasCanopy() && !c.species().isEmpty()) names.add(c.species());
        return names;
    }

    // Evidence

    /** Each goal's physical evidence. The current count shown is exactly the evidence a receipt would record. */
    static List<Part> parts(Goal goal, Index index) {
        List<Part> parts = new ArrayList<>();
        switch (goal.kind()) {
            case DEADWOOD -> {
                for (var c : index.cellsNear(goal.anchor(), goal.radius()))
                    if (c.deadWood() != 0) parts.add(Part.cell(c, c.deadWood() & 7));
            }
            case CLEARING -> {
                for (var c : index.largestClearing(goal.anchor(), goal.radius()))
                    parts.add(Part.cell(c, c.field() != 0 ? 1 : 0));
            }
            case UNDERSTOREY -> {
                for (var c : index.cellsNear(goal.anchor(), goal.radius()))
                    if (c.understorey() != 0) parts.add(Part.cell(c, SHRUB));
                    else if (c.sapling()) parts.add(Part.cell(c, SAPLING));
            }
            case SPECIES -> {
                List<String> names = new ArrayList<>(speciesNear(index, goal.anchor(), goal.radius()));
                for (var c : index.cellsNear(goal.anchor(), goal.radius()))
                    if (c.hasCanopy() && !c.species().isEmpty()) {
                        int bit = names.indexOf(c.species());
                        parts.add(Part.cell(c, bit < 31 ? 1 << bit : 0));
                    }
            }
            case SOFT_EDGE -> {
                for (var c : index.edgeCellsNear(goal.anchor(), goal.radius())) {
                    if (index.softness(c) < 1) continue;
                    List<BlockPos> sources = new ArrayList<>();
                    for (var e : index.scrubAround(c)) {
                        sources.add(e.pos());
                        sources.add(e.pos().east());
                    }
                    parts.add(new Part(c.pos(), 0, sources));
                }
            }
            case STREAM_SHADE -> {
                for (var c : index.bankCellsNear(goal.anchor(), goal.radius()))
                    if (c.hasCanopy()) parts.add(Part.cell(c, 0));
            }
            case LIVING_WOOD -> {
                for (var c : index.section.cells()) parts.add(Part.cell(c, 0));
            }
            default -> {}
        }
        return parts;
    }

    static int contribution(Kind kind, List<? extends EvidencePart> parts, Predicate<BlockPos> paid) {
        int count = 0, groups = 0, shrubs = 0, saplings = 0;
        for (var part : parts) {
            if (paid.test(part.pos())
                    || !part.sources().isEmpty() && part.sources().stream().allMatch(paid)) continue;
            count++;
            groups |= part.groups();
            if (part.groups() == SHRUB) shrubs++;
            else if (part.groups() == SAPLING) saplings++;
        }
        return switch (kind) {
            case SPECIES -> Integer.bitCount(groups);
            case UNDERSTOREY -> shrubs + Math.min(saplings, shrubs);
            default -> count;
        };
    }

    @Override
    public HabitatPlan plan(BlockPos seed, int range, List<PlannedGoal> goals) {
        return new Plan(seed, range, goals.stream().map(g -> (Goal) g).toList());
    }

    @Override
    public PlannedGoal goal(String key, TaskKind kind, BlockPos anchor, int radius, int required) {
        return new Goal(key, Kind.of(kind), anchor, radius, required);
    }

    @Override
    public TaskEvidence evidence(HabitatSection section) {
        var index = new Index((WoodlandSection) section);
        return goal -> parts((Goal) goal, index);
    }

    @Override
    public int newContribution(TaskKind kind, List<? extends EvidencePart> parts, Predicate<BlockPos> paid) {
        return contribution(Kind.of(kind), parts, paid);
    }

    @Override
    public int requiredEvidence(PlannedGoal goal, TierSpec tier) {
        return goal.taskKind().wholeHabitat() ? tier.minColumns() : goal.required();
    }

    static long horizontal(BlockPos a, BlockPos b) {
        long dx = (long) a.getX() - b.getX(), dz = (long) a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    // Spatial index

    static final class Index {
        final WoodlandSection section;
        final Map<Long, WoodlandSection.Cell> cells = new HashMap<>();
        final Map<Long, WoodlandSection.EdgeCell> edges = new HashMap<>();
        final Set<Long> water = new HashSet<>();
        final WoodlandEcology.Derived derived;

        Index(WoodlandSection section) {
            this.section = section;
            for (var c : section.cells()) cells.put(column(c.pos()), c);
            for (var e : section.edges()) edges.put(column(e.pos()), e);
            for (var w : section.water()) water.add(column(w.pos()));
            derived = new WoodlandEcology.Derived(section.cells(), section.edges());
        }

        List<WoodlandSection.Cell> cellsNear(BlockPos p, int radius) {
            List<WoodlandSection.Cell> out = new ArrayList<>();
            for (int z = p.getZ() - radius; z <= p.getZ() + radius; z++)
                for (int x = (p.getX() - radius) & ~1; x <= p.getX() + radius; x += 2) {
                    var c = cells.get(column(x, z));
                    if (c != null) out.add(c);
                }
            return out;
        }

        List<WoodlandSection.EdgeCell> edgesNear(BlockPos p, int radius) {
            List<WoodlandSection.EdgeCell> out = new ArrayList<>();
            for (int z = p.getZ() - radius; z <= p.getZ() + radius; z++)
                for (int x = (p.getX() - radius) & ~1; x <= p.getX() + radius; x += 2) {
                    var e = edges.get(column(x, z));
                    if (e != null) out.add(e);
                }
            return out;
        }

        /** Woodland cells beside observed open land. */
        List<WoodlandSection.Cell> edgeCellsNear(BlockPos p, int radius) {
            return cellsNear(p, radius).stream()
                    .filter(c -> derived.edgeSoftness.containsKey(column(c.pos())))
                    .toList();
        }

        double softness(WoodlandSection.Cell cell) {
            return derived.edgeSoftness.getOrDefault(column(cell.pos()), 1.0);
        }

        /** The scrubby open-land cells within two lattice steps of a woodland edge cell. */
        List<WoodlandSection.EdgeCell> scrubAround(WoodlandSection.Cell cell) {
            List<WoodlandSection.EdgeCell> out = new ArrayList<>();
            int x = cell.pos().getX(), z = cell.pos().getZ();
            for (int dx = -4; dx <= 4; dx += 2)
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx / 2) + Math.abs(dz) > 2) continue;
                    var e = edges.get(column(x + dx, z + dz));
                    if (e != null && e.scrub()) out.add(e);
                }
            return out;
        }

        /** Woodland cells with water within two blocks. */
        List<WoodlandSection.Cell> bankCellsNear(BlockPos p, int radius) {
            return cellsNear(p, radius).stream().filter(this::bank).toList();
        }

        boolean bank(WoodlandSection.Cell c) {
            int x = c.pos().getX(), z = c.pos().getZ();
            for (int dx = -2; dx <= 2; dx += 2)
                for (int dz = -2; dz <= 2; dz++) if (water.contains(column(x + dx, z + dz))) return true;
            return false;
        }

        boolean nearVeteran(WoodlandSection.Cell c) {
            int x = c.pos().getX(), z = c.pos().getZ();
            for (int dx = -2; dx <= 2; dx += 2)
                for (int dz = -1; dz <= 1; dz++) {
                    var near = cells.get(column(x + dx, z + dz));
                    if (near != null && near.veteran()) return true;
                }
            return false;
        }

        /** The largest lattice-connected group of woodland cells without canopy within the radius. */
        List<WoodlandSection.Cell> largestClearing(BlockPos p, int radius) {
            Map<Long, WoodlandSection.Cell> open = new LinkedHashMap<>();
            for (var c : cellsNear(p, radius)) if (!c.hasCanopy()) open.put(column(c.pos()), c);
            Set<Long> seen = new HashSet<>();
            List<WoodlandSection.Cell> best = List.of();
            for (long start : open.keySet()) {
                if (!seen.add(start)) continue;
                List<WoodlandSection.Cell> group = new ArrayList<>();
                ArrayDeque<Long> queue = new ArrayDeque<>(List.of(start));
                while (!queue.isEmpty()) {
                    long key = queue.poll();
                    group.add(open.get(key));
                    int x = dev.riversandroots.util.Columns.columnX(key),
                            z = dev.riversandroots.util.Columns.columnZ(key);
                    for (int[] d : WoodlandEcology.LATTICE) {
                        long next = column(x + d[0], z + d[1]);
                        if (open.containsKey(next) && seen.add(next)) queue.add(next);
                    }
                }
                if (group.size() > best.size()) best = group;
            }
            return best;
        }

        List<Zone> zones() {
            Map<Long, Zone> zones = new LinkedHashMap<>();
            for (var c : section.cells()) {
                long zone = column(
                        Math.floorDiv(c.pos().getX() - section.seed().getX(), 16),
                        Math.floorDiv(c.pos().getZ() - section.seed().getZ(), 16));
                zones.computeIfAbsent(zone, k -> new Zone()).cells.add(c);
            }
            List<Zone> result = new ArrayList<>(zones.values());
            result.forEach(Zone::chooseAnchor);
            return result;
        }
    }

    static final class Zone {
        final List<WoodlandSection.Cell> cells = new ArrayList<>();
        WoodlandSection.Cell anchor;
        int distance;

        void chooseAnchor() {
            double x = 0, z = 0;
            for (var c : cells) {
                x += c.pos().getX();
                z += c.pos().getZ();
            }
            BlockPos centre = BlockPos.ofFloored(x / cells.size(), 0, z / cells.size());
            anchor = cells.stream()
                    .min(Comparator.comparingLong((WoodlandSection.Cell c) -> horizontal(c.pos(), centre))
                            .thenComparingLong(c -> c.pos().asLong()))
                    .orElseThrow();
            distance = anchor.distance();
        }

        WoodlandForm form() {
            return WoodlandEcology.dominantForm(cells);
        }

        int count(Predicate<WoodlandSection.Cell> test) {
            int n = 0;
            for (var c : cells) if (test.test(c)) n++;
            return n;
        }

        /** How far the zone falls short of its form's targets, for choosing where to look first. */
        double deficiency() {
            var t = form().targets();
            int n = Math.max(1, cells.size());
            double canopy = count(WoodlandSection.Cell::hasCanopy) / (double) n;
            return Math.max(0, t.deadWood() - count(c -> c.deadWood() != 0) / (double) n) / t.deadWood()
                    + Math.max(0, t.understorey() - count(c -> c.understorey() != 0) / (double) n) / t.understorey()
                    + (canopy > t.canopyMax() ? (canopy - t.canopyMax()) / (1 - t.canopyMax()) : 0);
        }
    }
}
