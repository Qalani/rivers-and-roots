package dev.riversandroots.restoration.woodland;

import static dev.riversandroots.util.Columns.column;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.riversandroots.RiversAndRoots;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import org.jetbrains.annotations.Nullable;

/** Woodland quality from present physical evidence only, and the baseline recorded when a chunk is generated. */
public final class WoodlandEcology {
    /** Lattice neighbours of a cell: two blocks along x, one along z. */
    static final int[][] LATTICE = {{2, 0}, {-2, 0}, {0, 1}, {0, -1}};

    public static final int BASELINE_VERSION = 1;

    /**
     * The woodland a chunk had when it was generated.
     *
     * @param cells cells in the generated woodland mask
     * @param eligible the generated woodland mask: bit {@code (x & 15) / 2 + 8 * (z & 15)} of two longs
     */
    public record GeneratedBaseline(int version, int quality, int cells, List<Long> eligible, String form) {
        public static final Codec<GeneratedBaseline> CODEC = RecordCodecBuilder.create(i -> i.group(
                        Codec.intRange(1, BASELINE_VERSION).fieldOf("version").forGetter(GeneratedBaseline::version),
                        Codec.intRange(0, 100).fieldOf("quality").forGetter(GeneratedBaseline::quality),
                        Codec.intRange(0, 128).fieldOf("cells").forGetter(GeneratedBaseline::cells),
                        Codec.LONG
                                .listOf()
                                .validate(l -> l.size() == 2
                                        ? com.mojang.serialization.DataResult.success(l)
                                        : com.mojang.serialization.DataResult.error(() -> "eligible needs two longs"))
                                .fieldOf("eligible")
                                .forGetter(GeneratedBaseline::eligible),
                        Codec.STRING.fieldOf("form").forGetter(GeneratedBaseline::form))
                .apply(i, GeneratedBaseline::new));

        public GeneratedBaseline {
            eligible = List.copyOf(eligible);
        }

        public boolean contains(int x, int z) {
            int bit = cellBit(x, z);
            return (eligible.get(bit >>> 6) & (1L << (bit & 63))) != 0;
        }
    }

    private static final class Persistence {
        static final AttachmentType<GeneratedBaseline> BASELINE = AttachmentRegistry.createPersistent(
                RiversAndRoots.id("generated_woodland_baseline"), GeneratedBaseline.CODEC);
    }

    private WoodlandEcology() {}

    public static void initialize() {
        Objects.requireNonNull(Persistence.BASELINE);
        WoodlandForms.initialize();
    }

    /** A cell's bit, 0 to 127, in its chunk's woodland mask. */
    public static int cellBit(int x, int z) {
        return ((x & 15) >> 1) + ((z & 15) << 3);
    }

    public static Optional<GeneratedBaseline> generatedBaseline(Chunk chunk) {
        return Optional.ofNullable(chunk.getAttached(Persistence.BASELINE));
    }

    // Scoring

    /** One form group's score and its components, each 0 to 1 except the barrier penalty. */
    public record Breakdown(
            int cells,
            int canopyCells,
            double canopy,
            double understorey,
            double field,
            double ground,
            double mix,
            double deadWood,
            double structure,
            double edges,
            double barriers) {
        public double score() {
            return .20 * canopy
                    + .10 * understorey
                    + .08 * field
                    + .07 * ground
                    + .15 * mix
                    + .15 * deadWood
                    + .10 * structure
                    + .15 * edges
                    - .50 * barriers;
        }
    }

    /** Lattice-derived evidence for a set of cells: influence, veteran cover and edge softness. */
    static final class Derived {
        final Map<Long, WoodlandSection.Cell> cells = new HashMap<>();
        final Map<Long, WoodlandSection.EdgeCell> edges = new HashMap<>();
        final Set<Long> shrubbed = new HashSet<>(), dead = new HashSet<>(), veteranCover = new HashSet<>();
        /** Edge cells of the wood and their softness, 0, .5 or 1. */
        final Map<Long, Double> edgeSoftness = new LinkedHashMap<>();

        Derived(List<WoodlandSection.Cell> cells, List<WoodlandSection.EdgeCell> edges) {
            for (var c : cells) this.cells.put(column(c.pos()), c);
            for (var e : edges) this.edges.put(column(e.pos()), e);
            for (var c : cells) {
                int x = c.pos().getX(), z = c.pos().getZ();
                if (c.understorey() != 0) spread(shrubbed, x, z);
                if (c.deadWood() != 0) spread(dead, x, z);
                if (c.veteran())
                    for (int dx = -2; dx <= 2; dx += 2)
                        for (int dz = -3; dz <= 3; dz++) {
                            var near = this.cells.get(column(x + dx, z + dz));
                            if (near != null && near.hasCanopy()) veteranCover.add(column(x + dx, z + dz));
                        }
            }
            for (var c : cells) {
                int x = c.pos().getX(), z = c.pos().getZ();
                boolean edge = false;
                for (int[] d : LATTICE) edge |= this.edges.containsKey(column(x + d[0], z + d[1]));
                if (!edge) continue;
                int scrub = 0;
                boolean hard = c.barrier();
                for (int dx = -4; dx <= 4; dx += 2)
                    for (int dz = -2; dz <= 2; dz++) {
                        if (Math.abs(dx / 2) + Math.abs(dz) > 2 || dx == 0 && dz == 0) continue;
                        var outside = this.edges.get(column(x + dx, z + dz));
                        if (outside == null) continue;
                        if (outside.scrub()) scrub++;
                        hard |= outside.barrier();
                    }
                edgeSoftness.put(column(c.pos()), hard ? 0 : scrub >= 2 ? 1 : scrub == 1 ? .5 : 0);
            }
        }

        private void spread(Set<Long> into, int x, int z) {
            into.add(column(x, z));
            for (int[] d : LATTICE) {
                long key = column(x + d[0], z + d[1]);
                if (cells.containsKey(key)) into.add(key);
            }
        }
    }

    public static int quality(WoodlandSection section) {
        if (section.cells().isEmpty()) return 0;
        var derived = new Derived(section.cells(), section.edges());
        Map<String, List<WoodlandSection.Cell>> groups = new LinkedHashMap<>();
        for (var c : section.cells())
            groups.computeIfAbsent(c.form().id(), ignored -> new ArrayList<>()).add(c);
        double score = 0;
        int count = 0;
        for (var group : groups.values()) {
            score += breakdown(group, derived).score() * group.size();
            count += group.size();
        }
        return (int) Math.round(Math.clamp(score / Math.max(1, count), 0, 1) * 100);
    }

    /** The components of each form group, by form ID. */
    public static Map<String, Breakdown> breakdowns(WoodlandSection section) {
        var derived = new Derived(section.cells(), section.edges());
        Map<String, List<WoodlandSection.Cell>> groups = new LinkedHashMap<>();
        for (var c : section.cells())
            groups.computeIfAbsent(c.form().id(), ignored -> new ArrayList<>()).add(c);
        Map<String, Breakdown> result = new LinkedHashMap<>();
        groups.forEach((id, group) -> result.put(id, breakdown(group, derived)));
        return result;
    }

    static Breakdown breakdown(List<WoodlandSection.Cell> group, Derived derived) {
        var t = group.getFirst().form().targets();
        int n = group.size(), canopyCells = 0, glades = 0, shrubCells = 0, saplingOnly = 0, saplings = 0;
        int fieldCells = 0, groundCells = 0, deadCells = 0, veteranCells = 0, barriers = 0, edgeCells = 0;
        int shrubTypes = 0, fieldTypes = 0, deadKinds = 0;
        double soft = 0;
        Map<String, Integer> species = new HashMap<>();
        for (var c : group) {
            long key = column(c.pos());
            if (c.hasCanopy()) {
                canopyCells++;
                if (!c.species().isEmpty()) species.merge(c.species(), 1, Integer::sum);
                if (derived.veteranCover.contains(key)) veteranCells++;
            }
            if (c.clearing() && c.field() != 0) glades++;
            boolean shrubbed = derived.shrubbed.contains(key);
            if (shrubbed) shrubCells++;
            if (c.sapling()) {
                saplings++;
                if (!shrubbed) saplingOnly++;
            }
            if (c.field() != 0) fieldCells++;
            if (c.groundLayer()) groundCells++;
            if (derived.dead.contains(key)) deadCells++;
            if (c.barrier()) barriers++;
            shrubTypes |= c.understorey();
            fieldTypes |= c.field();
            deadKinds |= c.deadWood();
            Double softness = derived.edgeSoftness.get(key);
            if (softness != null) {
                edgeCells++;
                soft += softness;
            }
        }
        double cover = canopyCells / (double) n;
        double band = cover < t.canopyMin()
                ? cover / t.canopyMin()
                : cover > t.canopyMax() ? 1 - .6 * (cover - t.canopyMax()) / (1 - t.canopyMax()) : 1;
        double canopy = .75 * band + .25 * Math.min(1, glades / (n * t.glades()));
        double saplingCredit = Math.min(.5 * saplingOnly, .5 * t.understorey() * n);
        double understorey = Math.min(1, (shrubCells + saplingCredit) / (n * t.understorey()))
                * (.75 + .25 * Math.min(1, Integer.bitCount(shrubTypes) / 2.0));
        double field = Math.min(1, fieldCells / (n * t.fieldLayer()))
                * (.75 + .25 * Math.min(1, Integer.bitCount(fieldTypes) / 2.0));
        double ground = Math.min(1, groundCells / (n * t.groundLayer()));
        double mix = 0;
        if (canopyCells > 0) {
            double meaningful = Math.max(.03, 1.0 / (6 * t.species())) * canopyCells;
            for (int count : species.values()) mix += Math.min(1, count / meaningful);
            mix = Math.min(1, mix / t.species());
        }
        double deadWood = .7 * Math.min(1, deadCells / (n * t.deadWood()))
                + .3 * Math.min(1, Integer.bitCount(deadKinds & 7) / 2.0);
        double structure = .7 * (canopyCells == 0 ? 0 : Math.min(1, veteranCells / (canopyCells * t.veteranTrees())))
                + .3 * Math.min(1, saplings / (.02 * n));
        double edges = edgeCells == 0 ? 1 : Math.min(1, soft / (edgeCells * t.softEdges()));
        return new Breakdown(
                n,
                canopyCells,
                canopy,
                understorey,
                field,
                ground,
                mix,
                deadWood,
                structure,
                edges,
                barriers / (double) n);
    }

    public static WoodlandForm dominantForm(WoodlandSection section) {
        return dominantForm(section.cells());
    }

    public static WoodlandForm dominantForm(List<WoodlandSection.Cell> cells) {
        Map<String, Integer> counts = new HashMap<>();
        WoodlandForm best = null;
        int bestCount = 0;
        for (var c : cells) {
            int count = counts.merge(c.form().id(), 1, Integer::sum);
            if (count > bestCount
                    || count == bestCount && best != null && c.form().id().compareTo(best.id()) < 0) {
                best = c.form();
                bestCount = count;
            }
        }
        return best == null ? WoodlandForms.fallback() : best;
    }

    /** Quality from one chunk's evidence: its cells and context, with influence and edges recomputed there. */
    public static int patchQuality(WoodlandSection section, ChunkPos patch) {
        return quality(clip(section, patch, section.cells()));
    }

    /** One chunk's slice of a section, keeping only the given cells of that chunk. */
    public static WoodlandSection clip(WoodlandSection section, ChunkPos patch, List<WoodlandSection.Cell> cells) {
        return new WoodlandSection(
                section.seed(),
                cells.stream().filter(c -> inChunk(c.pos(), patch)).toList(),
                section.edges().stream().filter(e -> inChunk(e.pos(), patch)).toList(),
                section.water().stream().filter(w -> inChunk(w.pos(), patch)).toList(),
                section.surveyedAt());
    }

    static boolean inChunk(BlockPos p, ChunkPos chunk) {
        return (p.getX() >> 4) == chunk.x && (p.getZ() >> 4) == chunk.z;
    }

    /** Whether any loaded cell within {@code radius} blocks has canopy. */
    public static boolean canopyNear(ServerWorld world, BlockPos center, int radius) {
        WoodlandReader.Access access = new WoodlandReader.Access() {
            @Override
            public @Nullable Chunk chunk(int chunkX, int chunkZ) {
                return world.getChunkManager().getWorldChunk(chunkX, chunkZ);
            }

            @Override
            public int bottomY() {
                return world.getBottomY();
            }
        };
        for (int dz = -radius; dz <= radius; dz++)
            for (int x = (center.getX() - radius) & ~1; x <= center.getX() + radius; x += 2) {
                int dx = x - center.getX();
                if (dx * dx + dz * dz > radius * radius) continue;
                var reading = WoodlandReader.read(access, x, center.getZ() + dz);
                if (reading != null && reading.canopy() > 0) return true;
            }
        return false;
    }

    // The generated baseline

    /** Called only in the new chunk SPAWN generation stage, after the river capture. */
    public static void captureGeneratedBaseline(ServerWorld world, Chunk chunk) {
        if (world.getRegistryKey() != World.OVERWORLD
                || !(chunk instanceof ProtoChunk)
                || chunk instanceof WrapperProtoChunk
                || chunk.hasBelowZeroRetrogen()
                || chunk.hasAttached(Persistence.BASELINE)) return;
        if (!woodlandBiome(chunk)) return;
        var sample = sampleGeneratedChunk(world.getBottomY(), chunk, world.getTime());
        chunk.setAttached(Persistence.BASELINE, baseline(sample));
    }

    /** Whether any surface biome sample of the chunk maps to a woodland form. */
    public static boolean woodlandBiome(Chunk chunk) {
        for (int x = 0; x < 16; x += 4)
            for (int z = 0; z < 16; z += 4) {
                int y = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) + 1;
                var biome = chunk.getBiomeForNoiseGen(
                        (chunk.getPos().getStartX() + x) >> 2,
                        y >> 2,
                        (chunk.getPos().getStartZ() + z) >> 2);
                if (WoodlandForms.classify(biome).isPresent()) return true;
            }
        return false;
    }

    /** The baseline of a chunk sample: its eligible woodland cells, scored with the chunk's own context. */
    public static GeneratedBaseline baseline(WoodlandSection sample) {
        long[] mask = new long[2];
        List<WoodlandSection.Cell> eligible = new ArrayList<>();
        for (var c : sample.cells())
            if (c.eligible()) {
                eligible.add(c);
                int bit = cellBit(c.pos().getX(), c.pos().getZ());
                mask[bit >>> 6] |= 1L << (bit & 63);
            }
        var section = new WoodlandSection(sample.seed(), eligible, sample.edges(), sample.water(), sample.surveyedAt());
        return new GeneratedBaseline(
                BASELINE_VERSION,
                quality(section),
                eligible.size(),
                List.of(mask[0], mask[1]),
                dominantForm(eligible).id());
    }

    /**
     * Every cell of one chunk, read from that chunk only. A cell belongs to the wood when it has canopy or lies
     * within its form's connection gap of canopy inside the chunk, so the generated mask is slightly conservative
     * at chunk borders. Enclosed clearings cannot be seen from one chunk and are left out.
     */
    public static WoodlandSection sampleGeneratedChunk(int bottomY, Chunk chunk, long time) {
        WoodlandReader.Access access = new WoodlandReader.Access() {
            @Override
            public @Nullable Chunk chunk(int chunkX, int chunkZ) {
                return chunkX == chunk.getPos().x && chunkZ == chunk.getPos().z ? chunk : null;
            }

            @Override
            public int bottomY() {
                return bottomY;
            }
        };
        int startX = chunk.getPos().getStartX(), startZ = chunk.getPos().getStartZ();
        Map<Long, WoodlandReader.Reading> land = new LinkedHashMap<>();
        Map<Long, WoodlandForm> forms = new HashMap<>();
        List<WoodlandSection.WaterCell> water = new ArrayList<>();
        for (int z = startZ; z < startZ + 16; z++)
            for (int x = startX; x < startX + 16; x += 2) {
                var reading = WoodlandReader.read(access, x, z);
                if (reading == null) continue;
                if (reading.water()) water.add(new WoodlandSection.WaterCell(new BlockPos(x, reading.y(), z), time));
                else land.put(column(x, z), reading);
            }
        // The widest slack wins: a canopy cell has its form's gap, and each lattice step spends its length.
        Map<Long, Integer> slack = new HashMap<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        for (var entry : land.entrySet()) {
            var form = WoodlandForms.classify(entry.getValue().biome()).orElse(null);
            if (form != null) forms.put(entry.getKey(), form);
            if (entry.getValue().canopy() > 0) {
                slack.put(entry.getKey(), (form == null ? WoodlandForms.fallback() : form).connectionGap());
                queue.add(entry.getKey());
            }
        }
        while (!queue.isEmpty()) {
            long key = queue.poll();
            int x = dev.riversandroots.util.Columns.columnX(key), z = dev.riversandroots.util.Columns.columnZ(key);
            int s = slack.get(key);
            for (int[] d : LATTICE) {
                long next = column(x + d[0], z + d[1]);
                var reading = land.get(next);
                if (reading == null || reading.canopy() > 0) continue;
                int left = s - Math.abs(d[0]) - Math.abs(d[1]);
                if (left < 0 || slack.getOrDefault(next, -1) >= left) continue;
                slack.put(next, left);
                queue.add(next);
            }
        }
        WoodlandForm fallback = forms.isEmpty() ? WoodlandForms.fallback() : dominant(forms.values());
        List<WoodlandSection.Cell> cells = new ArrayList<>();
        List<WoodlandSection.EdgeCell> edges = new ArrayList<>();
        for (var entry : land.entrySet()) {
            long key = entry.getKey();
            var r = entry.getValue();
            BlockPos pos = new BlockPos(
                    dev.riversandroots.util.Columns.columnX(key), r.y(), dev.riversandroots.util.Columns.columnZ(key));
            if (slack.containsKey(key)) {
                var form = forms.get(key);
                cells.add(cell(pos, 0, form == null ? fallback : form, r, false, form != null, -1, 0, time));
            } else if (nearWood(key, slack.keySet(), land.keySet()))
                edges.add(new WoodlandSection.EdgeCell(pos, r.scrub(), r.barrier(), time));
        }
        BlockPos seed = cells.isEmpty()
                ? new BlockPos(startX, bottomY, startZ)
                : cells.getFirst().pos();
        return new WoodlandSection(seed, cells, edges, water, time);
    }

    /** Open land within three lattice steps of the wood, reached through open land. */
    private static boolean nearWood(long key, Set<Long> wood, Set<Long> land) {
        int x = dev.riversandroots.util.Columns.columnX(key), z = dev.riversandroots.util.Columns.columnZ(key);
        for (int dx = -6; dx <= 6; dx += 2)
            for (int dz = -3; dz <= 3; dz++)
                if (Math.abs(dx / 2) + Math.abs(dz) <= 3 && wood.contains(column(x + dx, z + dz))) return true;
        return false;
    }

    static WoodlandForm dominant(Iterable<WoodlandForm> forms) {
        Map<String, Integer> counts = new HashMap<>();
        WoodlandForm best = null;
        int bestCount = 0;
        for (var form : forms) {
            int count = counts.merge(form.id(), 1, Integer::sum);
            if (count > bestCount
                    || count == bestCount && best != null && form.id().compareTo(best.id()) < 0) {
                best = form;
                bestCount = count;
            }
        }
        return best == null ? WoodlandForms.fallback() : best;
    }

    static WoodlandSection.Cell cell(
            BlockPos pos,
            int distance,
            WoodlandForm form,
            WoodlandReader.Reading r,
            boolean clearing,
            boolean eligible,
            int generatedQuality,
            int generatedCells,
            long time) {
        return new WoodlandSection.Cell(
                pos,
                distance,
                form,
                r.canopy(),
                r.species(),
                r.understorey(),
                r.sapling(),
                r.field(),
                r.groundLayer(),
                r.deadWood(),
                r.veteran(),
                r.barrier(),
                r.scrub(),
                clearing,
                eligible,
                generatedQuality,
                generatedCells,
                time);
    }
}
