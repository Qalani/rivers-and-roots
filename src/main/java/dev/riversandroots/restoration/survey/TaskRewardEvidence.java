package dev.riversandroots.restoration.survey;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.restoration.core.EvidencePart;
import dev.riversandroots.restoration.core.PlannedGoal;
import dev.riversandroots.restoration.core.TaskPlanner;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.util.math.BlockPos;

/**
 * Physical receipts derived only from already observed habitat. No terrain reads,
 * chunk requests or new scans are needed to decide which work has already paid.
 */
public final class TaskRewardEvidence implements TaskPlanner.TaskEvidence {
    public record Part(BlockPos pos, int groups, List<BlockPos> sources) implements EvidencePart {
        public Part {
            pos = pos.toImmutable();
            sources = List.copyOf(sources);
        }
    }

    private final RiverSection section;
    private final Map<Long, RiverSection.WaterCell> water = new LinkedHashMap<>();
    private final Map<Long, RiverSection.BankCell> banks = new LinkedHashMap<>();

    /** Indexed once for all completed goals in an accepted survey. */
    public TaskRewardEvidence(RiverSection section) {
        this.section = section;
        for (var cell : section.water()) water.put(column(cell.pos()), cell);
        for (var bank : section.banks()) banks.put(column(bank.pos()), bank);
    }

    @Override
    public List<Part> parts(PlannedGoal goal) {
        return parts((SurveyChallenges.Goal) goal);
    }

    public List<Part> parts(SurveyChallenges.Goal goal) {
        List<Part> parts = new ArrayList<>();
        if (goal.kind() == SurveyChallenges.Kind.BALANCE) {
            for (var cell : section.water()) parts.add(direct(cell.pos(), 0));
            return List.copyOf(parts);
        }
        Map<Long, Part> diversity = new LinkedHashMap<>();
        for (int x = goal.anchor().getX() - goal.radius(); x <= goal.anchor().getX() + goal.radius(); x++)
            for (int z = goal.anchor().getZ() - goal.radius();
                    z <= goal.anchor().getZ() + goal.radius();
                    z++) {
                long key = column(x, z);
                var cell = water.get(key);
                var bank = banks.get(key);
                if (cell != null && Math.abs(cell.pos().getY() - goal.anchor().getY()) <= 3) {
                    switch (goal.kind()) {
                        case CHANNEL -> {
                            if (cell.open() && cell.barrierEdges() <= 1) parts.add(direct(cell.pos(), 0));
                        }
                        case RIFFLE -> {
                            if (cell.depth() == 1 && cell.riffleBed()) parts.add(direct(cell.pos(), 0));
                        }
                        case DEEP_REFUGE -> {
                            if (cell.depth() >= 2 && cell.depth() <= 3) parts.add(direct(cell.pos(), 0));
                        }
                        case SIDE_POOL -> {
                            if (cell.depth() >= 1 && cell.depth() <= 2) parts.add(direct(cell.pos(), 0));
                        }
                        case AQUATIC_PLANTS -> addPlanted(parts, cell, RiverSection.AQUATIC);
                        case CANOPY -> addPlanted(parts, cell, RiverSection.CANOPY);
                        case PLANTED_MARGIN -> addPlanted(parts, cell, 15);
                        case BIODIVERSITY -> {
                            for (var source : sources(cell, 15)) mergeSource(diversity, source);
                        }
                        default -> {}
                    }
                }
                if (bank != null && Math.abs(bank.pos().getY() - goal.anchor().getY()) <= 5) {
                    switch (goal.kind()) {
                        case BRUSHWOOD -> {
                            if (bank.woodyCover()) parts.add(direct(bank.pos(), 0));
                        }
                        case FLOWER_BANK -> {
                            if ((bank.plantMask() & RiverSection.FLOWERS) != 0)
                                parts.add(direct(bank.pos(), RiverSection.FLOWERS));
                        }
                        case BIODIVERSITY -> {
                            if ((bank.plantMask() & 15) != 0)
                                mergeSource(diversity, direct(bank.pos(), bank.plantMask() & 15));
                        }
                        default -> {}
                    }
                }
            }
        return goal.kind() == SurveyChallenges.Kind.BIODIVERSITY ? List.copyOf(diversity.values()) : List.copyOf(parts);
    }

    public static int newContribution(
            SurveyChallenges.Kind kind, List<? extends EvidencePart> parts, Predicate<BlockPos> paid) {
        int count = 0, groups = 0;
        for (var part : parts) {
            if (paid.test(part.pos()) || part.sources().stream().allMatch(paid)) continue;
            count++;
            groups |= part.groups();
        }
        return kind == SurveyChallenges.Kind.BIODIVERSITY ? Integer.bitCount(groups & 15) : count;
    }

    private void addPlanted(List<Part> parts, RiverSection.WaterCell cell, int mask) {
        if ((cell.plantMask() & mask) == 0) return;
        var sources = sources(cell, mask);
        if (!sources.isEmpty())
            parts.add(new Part(
                    cell.pos(),
                    cell.plantMask() & mask,
                    sources.stream().map(Part::pos).toList()));
    }

    private List<Part> sources(RiverSection.WaterCell cell, int mask) {
        List<Part> result = new ArrayList<>();
        int intrinsic = cell.intrinsicPlantMask() & mask;
        if (intrinsic != 0) result.add(direct(cell.pos(), intrinsic));
        // This is exactly the scanner's three-column cardinal influence range.
        // Crediting its real sources prevents one plant paying again from another viewing angle.
        for (int d = 1; d <= 3; d++)
            for (int direction = 0; direction < 4; direction++) {
                int x = cell.pos().getX() + (direction == 0 ? d : direction == 1 ? -d : 0);
                int z = cell.pos().getZ() + (direction == 2 ? d : direction == 3 ? -d : 0);
                var neighbour = water.get(column(x, z));
                var bank = banks.get(column(x, z));
                if (neighbour != null && (neighbour.intrinsicPlantMask() & mask) != 0)
                    result.add(direct(neighbour.pos(), neighbour.intrinsicPlantMask() & mask));
                if (bank != null && (bank.plantMask() & mask) != 0)
                    result.add(direct(bank.pos(), bank.plantMask() & mask));
            }
        return result;
    }

    private static void mergeSource(Map<Long, Part> parts, Part source) {
        parts.merge(column(source.pos()), source, (a, b) -> direct(a.pos(), a.groups() | b.groups()));
    }

    private static Part direct(BlockPos pos, int groups) {
        return new Part(pos, groups, List.of(pos));
    }
}
