package dev.riversandroots.restoration.survey;

import dev.riversandroots.beaver.engineering.BeaverDamOpeningBlock;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.ecology.RiverForm;
import dev.riversandroots.restoration.RestorationTier;
import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.WorldChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Connected-water fieldwork with a budget covering every phase, including cache
 * indexing, bank-queue construction and result assembly. One unit inspects one
 * bounded column, one frontier edge, or at most 29 in-memory neighbour entries.
 * No chunk tickets or forced terrain loading are created by this scanner.
 */
public final class ConnectedRiverScanner {
    public static final int MAX_WATER_CELLS = 98304;
    private static final int MAX_DEPTH = 8;
    private static final int[][] CARDINAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final TagKey<Block> BARRIERS =
            TagKey.of(RegistryKeys.BLOCK, Identifier.of("riversandroots", "watershed_barriers"));
    private static final TagKey<Block> SUBSTRATES =
            TagKey.of(RegistryKeys.BLOCK, Identifier.of("riversandroots", "reed_substrates"));

    private enum Phase {
        CACHE_WATER,
        CACHE_BANKS,
        SEED,
        WATER,
        QUEUE_BANKS,
        BANKS,
        FINAL_WATER,
        FINAL_BANKS,
        DONE
    }

    private final ServerWorld world;
    private final int range, waterCap, bankCap;
    private final boolean establishedSeed;
    private final boolean exactStartingSurface;

    @Nullable
    private BlockPos fieldCenter;

    private int fieldRadius;
    private final long priorSurveyTime;
    private final Iterator<RiverSection.WaterCell> priorWater;
    private final Iterator<RiverSection.BankCell> priorBanks;
    private final Map<Long, RiverSection.WaterCell> rememberedWater = new HashMap<>();
    private final Map<Long, RiverSection.BankCell> rememberedBanks = new HashMap<>();
    private final ArrayDeque<BlockPos> seedSearch = new ArrayDeque<>();
    private final ArrayDeque<Node> frontier = new ArrayDeque<>();
    private final ArrayDeque<BankProbe> bankQueue = new ArrayDeque<>();
    private final Set<Long> considered = new HashSet<>(), bankConsidered = new HashSet<>();
    private final Map<Long, Node> water = new LinkedHashMap<>();
    private final Map<Long, RiverSection.BankCell> banks = new LinkedHashMap<>();
    private final Map<Long, BlockPos> missing = new LinkedHashMap<>();
    private final Map<Long, RiverForm> forms = new HashMap<>();
    private final List<RiverSection.WaterCell> finalWater = new ArrayList<>();
    private final List<RiverSection.BankCell> finalBanks = new ArrayList<>();
    private Iterator<Node> nodeIterator;
    private Iterator<RiverSection.BankCell> bankIterator;
    private BlockPos seed;
    private Phase phase = Phase.CACHE_WATER;
    private boolean limited, capacityLimited;
    private int retainedWater, retainedBanks;
    private RiverSection result;

    public ConnectedRiverScanner(ServerWorld world, BlockPos table, @Nullable BlockPos previousSeed, int range) {
        this(world, table, previousSeed, range, null);
    }

    public ConnectedRiverScanner(
            ServerWorld world,
            BlockPos table,
            @Nullable BlockPos previousSeed,
            int range,
            @Nullable RiverSection retained) {
        this(world, table, previousSeed, range, retained, false);
    }
    /** A selected live entrance must not jump to an unrelated higher river in the same column. */
    public static ConnectedRiverScanner fromExactSurface(ServerWorld world, BlockPos water, int range) {
        return new ConnectedRiverScanner(world, water, water, range, null, true);
    }
    /** Transport uses the same scanner but must cover its existing 320-step range upgrade. */
    public static ConnectedRiverScanner forTransport(
            ServerWorld world, BlockPos hub, @Nullable BlockPos entrance, int range, @Nullable RiverSection retained) {
        return new ConnectedRiverScanner(world, hub, entrance, range, retained, entrance != null, 320);
    }
    /**
     * A small, independent field check. Previously verified river columns are its
     * entrances; new water must connect to one of them. Multiple entrances retain
     * both sides of a bend whose connection lies outside this small window. The
     * normal whole-reach survey still owns connectivity and reward verification.
     * Three extra columns provide the same bank/plant context as a full survey.
     */
    public static ConnectedRiverScanner forFieldwork(
            ServerWorld world, BlockPos center, int radius, List<BlockPos> entrances) {
        ConnectedRiverScanner scanner =
                new ConnectedRiverScanner(world, center, center, Math.max(8, (radius + 3) * 4), null, true);
        scanner.fieldCenter = center.toImmutable();
        scanner.fieldRadius = Math.clamp(radius, 1, 16) + 3;
        scanner.seedSearch.clear();
        entrances.stream()
                .filter(p -> scanner.within(p, scanner.range))
                .map(BlockPos::toImmutable)
                .forEach(scanner.seedSearch::add);
        return scanner;
    }

    private ConnectedRiverScanner(
            ServerWorld world,
            BlockPos table,
            @Nullable BlockPos previousSeed,
            int range,
            @Nullable RiverSection retained,
            boolean exactStartingSurface) {
        this(world, table, previousSeed, range, retained, exactStartingSurface, 300);
    }

    private ConnectedRiverScanner(
            ServerWorld world,
            BlockPos table,
            @Nullable BlockPos previousSeed,
            int range,
            @Nullable RiverSection retained,
            boolean exactStartingSurface,
            int maximumRange) {
        this.world = world;
        this.range = Math.clamp(range, 8, maximumRange);
        this.establishedSeed = previousSeed != null;
        this.exactStartingSurface = exactStartingSurface;
        var tier = RestorationTier.fromRange(this.range);
        waterCap = tier.maxWaterCells();
        bankCap = Math.min(196608, waterCap * 2);
        priorSurveyTime = retained == null ? world.getTime() : retained.surveyedAt();
        priorWater = retained == null
                ? Collections.emptyIterator()
                : retained.water().iterator();
        priorBanks = retained == null
                ? Collections.emptyIterator()
                : retained.banks().iterator();
        seed = previousSeed == null ? table.toImmutable() : previousSeed.toImmutable();
        if (previousSeed != null) seedSearch.add(previousSeed.toImmutable());
        else {
            List<BlockPos> candidates = new ArrayList<>();
            for (int dx = -12; dx <= 12; dx++)
                for (int dz = -12; dz <= 12; dz++) if (dx * dx + dz * dz <= 144) candidates.add(table.add(dx, 0, dz));
            candidates.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(table)));
            seedSearch.addAll(candidates);
        }
    }

    /** Returns consumed work units, never exceeding the requested/capped budget. */
    public int step(int budget) {
        int used = 0, allowed = Math.clamp(budget, 0, 256);
        while (phase != Phase.DONE && used < allowed) {
            switch (phase) {
                case CACHE_WATER -> {
                    if (!priorWater.hasNext()) {
                        phase = Phase.CACHE_BANKS;
                        continue;
                    }
                    var c = priorWater.next();
                    used++;
                    if (within(c.pos(), range + 3) && rememberedWater.size() < waterCap) {
                        if (c.observedAt() < 0) c = c.observedAt(priorSurveyTime);
                        rememberedWater.put(column(c.pos()), c);
                    }
                }
                case CACHE_BANKS -> {
                    if (!priorBanks.hasNext()) {
                        phase = Phase.SEED;
                        continue;
                    }
                    var b = priorBanks.next();
                    used++;
                    if (within(b.pos(), range + 4) && rememberedBanks.size() < bankCap) {
                        if (b.observedAt() < 0)
                            b = new RiverSection.BankCell(
                                    b.pos(),
                                    b.plantMask(),
                                    b.woodyCover(),
                                    b.barrier(),
                                    b.plantable(),
                                    priorSurveyTime);
                        rememberedBanks.put(column(b.pos()), b);
                    }
                }
                case SEED -> {
                    BlockPos p = seedSearch.poll();
                    if (p == null) {
                        if (fieldCenter != null && !water.isEmpty()) phase = Phase.WATER;
                        else startAssembly();
                        continue;
                    }
                    used++;
                    Surface surface = surface(
                            p.getX(),
                            p.getZ(),
                            p.getY(),
                            fieldCenter != null ? 2 : exactStartingSurface ? 0 : 12,
                            establishedSeed);
                    if (surface == null) continue;
                    if (water.isEmpty()) seed = surface.pos;
                    long key = column(surface.pos);
                    if (!considered.add(key)) continue;
                    Node first = new Node(surface, 0);
                    water.put(key, first);
                    frontier.add(first);
                    if (fieldCenter == null) {
                        seedSearch.clear();
                        phase = Phase.WATER;
                    }
                }
                case WATER -> {
                    Node node = frontier.peek();
                    if (node == null) {
                        nodeIterator = water.values().iterator();
                        phase = Phase.QUEUE_BANKS;
                        continue;
                    }
                    used++;
                    if (node.direction >= 4) {
                        frontier.remove();
                        continue;
                    }
                    int[] direction = CARDINAL[node.direction++];
                    int x = node.surface.pos.getX() + direction[0], z = node.surface.pos.getZ() + direction[1];
                    long key = column(x, z);
                    if (!considered.add(key)) continue;
                    int distance = node.distance + 1;
                    if (distance > range || !within(new BlockPos(x, seed.getY(), z), range)) {
                        limited = true;
                        continue;
                    }
                    Surface next = surface(x, z, node.surface.pos.getY(), 2, true);
                    if (next == null || !connected(node.surface, next)) {
                        considered.remove(key);
                        continue;
                    }
                    if (water.size() >= waterCap) {
                        capacityLimited = true;
                        continue;
                    }
                    Node accepted = new Node(next, distance);
                    water.put(key, accepted);
                    frontier.add(accepted);
                }
                case QUEUE_BANKS -> {
                    if (!nodeIterator.hasNext()) {
                        phase = Phase.BANKS;
                        continue;
                    }
                    used++;
                    BlockPos p = nodeIterator.next().surface.pos;
                    for (int dx = -3; dx <= 3; dx++)
                        for (int dz = -3; dz <= 3; dz++) {
                            if (dx * dx + dz * dz > 9) continue;
                            int x = p.getX() + dx, z = p.getZ() + dz;
                            long key = column(x, z);
                            if (water.containsKey(key) || !bankConsidered.add(key)) continue;
                            if (bankConsidered.size() > bankCap) {
                                capacityLimited = true;
                                continue;
                            }
                            bankQueue.add(new BankProbe(x, z, p.getY()));
                        }
                }
                case BANKS -> {
                    BankProbe p = bankQueue.poll();
                    if (p == null) {
                        startAssembly();
                        continue;
                    }
                    used++;
                    RiverSection.BankCell b = bank(p.x, p.z, p.y);
                    if (b != null) banks.put(column(p.x, p.z), b);
                }
                case FINAL_WATER -> {
                    if (!nodeIterator.hasNext()) {
                        bankIterator = banks.values().iterator();
                        phase = Phase.FINAL_BANKS;
                        continue;
                    }
                    used++;
                    assemble(nodeIterator.next());
                }
                case FINAL_BANKS -> {
                    if (!bankIterator.hasNext()) {
                        finish();
                        continue;
                    }
                    used++;
                    var b = bankIterator.next();
                    finalBanks.add(b);
                    if (chunk(b.pos().getX(), b.pos().getZ()) == null) retainedBanks++;
                }
                default -> throw new IllegalStateException("Unknown scan phase");
            }
        }
        return used;
    }

    public boolean isDone() {
        return phase == Phase.DONE;
    }

    public RiverSection result() {
        if (!isDone()) throw new IllegalStateException("Connected survey is still running");
        return result;
    }

    public int visitedWaterCells() {
        return water.size();
    }

    public String phaseName() {
        return phase.name().toLowerCase(Locale.ROOT);
    }

    private boolean connected(Surface from, Surface to) {
        int difference = to.pos.getY() - from.pos.getY();
        if (Math.abs(difference) > 2) return false;
        if (difference == 0) return true;
        Surface higher = difference > 0 ? to : from;
        if (higher.cached != null) return higher.depth > Math.abs(difference);
        for (int y = higher.pos.getY() - 1; y >= Math.min(from.pos.getY(), to.pos.getY()); y--) {
            BlockPos p = new BlockPos(higher.pos.getX(), y, higher.pos.getZ());
            if (!passableWater(loaded(p.getX(), p.getY(), p.getZ()), p)) return false;
        }
        return true;
    }

    @Nullable
    private Surface surface(int x, int z, int referenceY, int vertical, boolean followingWater) {
        long key = column(x, z);
        WorldChunk chunk = chunk(x, z);
        if (chunk == null) {
            var cached = rememberedWater.get(key);
            if (cached != null) {
                missing.remove(key);
                if (Math.abs(cached.pos().getY() - referenceY) <= vertical)
                    return new Surface(
                            cached.pos(),
                            cached.depth(),
                            cached.open(),
                            cached.intrinsicPlantMask(),
                            cached.riffleBed(),
                            cached.observedAt(),
                            cached.form(),
                            cached.generatedBaselineQuality(),
                            cached.generatedWaterColumns(),
                            cached);
                // A known surface at another elevation is a failed edge, not
                // unknown terrain. Another wet approach can still reach it.
                return null;
            }
            if (rememberedBanks.containsKey(key)) {
                missing.remove(key);
                return null;
            }
            missing.putIfAbsent(key, new BlockPos(x, referenceY, z));
            return null;
        }
        missing.remove(key);
        int top = chunk.getHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES).get(x & 15, z & 15) - 1;
        int high = Math.min(world.getTopY() - 1, Math.min(top, referenceY + vertical)),
                low = Math.max(world.getBottomY(), referenceY - vertical);
        boolean covered = false;
        int roofBlocks = 0;
        for (int y = high; y >= low; y--) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState state = chunk.getBlockState(p);
            if (passableWater(state, p)) {
                BlockState above = loaded(x, y + 1, z);
                if (above == null || passableWater(above, p.up())) return null;
                var biome = chunk.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2);
                if (biome.isIn(BiomeTags.IS_OCEAN) || biome.isIn(BiomeTags.IS_NETHER) || biome.isIn(BiomeTags.IS_END))
                    return null;
                int depth = 0, plants = plantMask(state) | plantMask(above);
                BlockState bed = null;
                for (int d = 0; d < MAX_DEPTH; d++) {
                    BlockPos q = p.down(d);
                    BlockState wet = loaded(x, q.getY(), z);
                    if (!passableWater(wet, q)) {
                        bed = wet;
                        break;
                    }
                    depth++;
                    plants |= plantMask(wet);
                }
                if (bed == null) bed = loaded(x, y - depth, z);
                boolean riffle = bed != null && (id(bed, "riffle_gravel") || bed.isOf(Blocks.GRAVEL));
                for (int up = 2; up <= 8; up++) {
                    BlockState leaf = loaded(x, y + up, z);
                    if (leaf != null && leaf.isIn(BlockTags.LEAVES)) plants |= RiverSection.WOODY | RiverSection.CANOPY;
                }
                boolean open = RiverEcology.openWater(state, above, covered);
                var baseline = RiverEcology.generatedBaseline(chunk);
                RiverForm form = forms.computeIfAbsent(RiverEcology.formKey(p), ignored -> RiverEcology.form(world, p));
                return new Surface(
                        p,
                        Math.max(1, depth),
                        open,
                        plants,
                        riffle,
                        world.getTime(),
                        form,
                        baseline.map(RiverEcology.GeneratedBaseline::quality).orElse(-1),
                        baseline.map(RiverEcology.GeneratedBaseline::waterColumns)
                                .orElse(0),
                        null);
            }
            if (state.isOf(Blocks.ICE) || state.isOf(Blocks.SNOW)) continue;
            if (state.isIn(BARRIERS)) {
                covered = true;
                continue;
            }
            if (!state.isAir()
                    && plantMask(state) == 0
                    && !state.isIn(BlockTags.LEAVES)
                    && state.isSideSolidFullSquare(world, p, Direction.UP)) {
                if (followingWater && y >= referenceY - 1 && ++roofBlocks <= 2) {
                    covered = true;
                    continue;
                }
                return null;
            }
        }
        return null;
    }

    @Nullable
    private RiverSection.BankCell bank(int x, int z, int waterY) {
        long key = column(x, z);
        WorldChunk chunk = chunk(x, z);
        if (chunk == null) {
            var cached = rememberedBanks.get(key);
            if (cached != null) return cached;
            missing.putIfAbsent(key, new BlockPos(x, waterY + 1, z));
            return null;
        }
        missing.remove(key);
        int top = chunk.getHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES).get(x & 15, z & 15) - 1;
        int high = Math.min(top, waterY + 3), low = Math.max(world.getBottomY(), waterY - 2), plants = 0;
        boolean cover = false, barrier = false;
        for (int up = 2; up <= 8; up++) {
            BlockState leaf = loaded(x, waterY + up, z);
            if (leaf != null && leaf.isIn(BlockTags.LEAVES)) plants |= RiverSection.WOODY | RiverSection.CANOPY;
        }
        for (int y = high + 1; y >= low; y--) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState state = chunk.getBlockState(p);
            plants |= plantMask(state);
            cover |= woody(state);
            barrier |= state.isIn(BARRIERS);
            if (passableWater(state, p))
                return new RiverSection.BankCell(
                        new BlockPos(x, waterY + 1, z), 0, false, false, false, world.getTime());
            if (state.isSideSolidFullSquare(world, p, Direction.UP)) {
                BlockState above = loaded(x, y + 1, z);
                boolean plantable = state.isIn(SUBSTRATES) && above != null && (above.isAir() || plantMask(above) != 0);
                return new RiverSection.BankCell(p.up(), plants, cover, barrier, plantable, world.getTime());
            }
        }
        // Retain negative observations too: a previously inspected empty bank
        // or disconnected pond need not become an unknown frontier on unloading.
        return new RiverSection.BankCell(
                new BlockPos(x, waterY + 1, z), plants, cover, barrier, false, world.getTime());
    }

    private void startAssembly() {
        nodeIterator = water.values().iterator();
        phase = Phase.FINAL_WATER;
    }

    private void assemble(Node node) {
        Surface s = node.surface;
        if (s.cached != null) {
            retainedWater++;
            finalWater.add(s.cached.pathDistance(node.distance));
            return;
        }
        int plants = s.plants, blocked = 0;
        boolean cover = false;
        long observed = s.observedAt;
        for (int[] direction : CARDINAL) {
            boolean edge = false;
            for (int d = 1; d <= 3; d++) {
                int x = s.pos.getX() + direction[0] * d, z = s.pos.getZ() + direction[1] * d;
                Node neighbour = water.get(column(x, z));
                if (neighbour != null) {
                    plants |= neighbour.surface.plants;
                    observed = Math.min(observed, neighbour.surface.observedAt);
                }
                var b = banks.get(column(x, z));
                if (b == null) continue;
                plants |= b.plantMask();
                cover |= b.woodyCover();
                observed = Math.min(observed, b.observedAt());
                if (d <= 2) edge |= b.barrier();
            }
            if (edge) blocked++;
        }
        finalWater.add(new RiverSection.WaterCell(
                s.pos,
                node.distance,
                s.depth,
                s.open,
                plants,
                cover,
                blocked,
                s.riffle,
                observed,
                s.form,
                s.plants,
                s.generatedQuality,
                s.generatedWater));
    }

    private void finish() {
        List<BlockPos> targets = new ArrayList<>();
        Set<Long> chunks = new HashSet<>();
        for (var p : missing.values()) {
            long c = column(p.getX() >> 4, p.getZ() >> 4);
            if (chunks.add(c)) targets.add(p);
            if (targets.size() == 16) break;
        }
        result = new RiverSection(
                seed,
                finalWater,
                finalBanks,
                limited,
                !missing.isEmpty(),
                world.getTime(),
                capacityLimited,
                retainedWater,
                retainedBanks,
                missing.size(),
                targets);
        phase = Phase.DONE;
    }

    private boolean within(BlockPos p, int distance) {
        if (fieldCenter != null)
            return Math.abs(p.getX() - fieldCenter.getX()) <= fieldRadius
                    && Math.abs(p.getZ() - fieldCenter.getZ()) <= fieldRadius;
        long dx = (long) p.getX() - seed.getX(), dz = (long) p.getZ() - seed.getZ();
        return dx * dx + dz * dz <= (long) distance * distance;
    }

    @Nullable
    private WorldChunk chunk(int x, int z) {
        return world.getChunkManager().getWorldChunk(x >> 4, z >> 4);
    }

    @Nullable
    private BlockState loaded(int x, int y, int z) {
        if (y < world.getBottomY() || y >= world.getTopY()) return null;
        WorldChunk c = chunk(x, z);
        return c == null ? null : c.getBlockState(new BlockPos(x, y, z));
    }

    private boolean passableWater(@Nullable BlockState state, BlockPos p) {
        if (state == null || !state.getFluidState().isIn(FluidTags.WATER)) return false;
        // The outer top rim covers the UP face but leaves a real swimming
        // passage underneath. Solid waterlogged dam cells remain barriers.
        return state.getBlock() instanceof BeaverDamOpeningBlock
                || !state.isSideSolidFullSquare(world, p, Direction.UP);
    }

    private static boolean id(BlockState s, String p) {
        return Registries.BLOCK.getId(s.getBlock()).equals(Identifier.of("riversandroots", p));
    }

    private static boolean woody(BlockState s) {
        return RiverEcology.woody(s);
    }

    private static int plantMask(BlockState s) {
        return RiverEcology.plantMask(s);
    }

    private static long column(BlockPos p) {
        return column(p.getX(), p.getZ());
    }

    private static long column(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private record Surface(
            BlockPos pos,
            int depth,
            boolean open,
            int plants,
            boolean riffle,
            long observedAt,
            RiverForm form,
            int generatedQuality,
            int generatedWater,
            @Nullable RiverSection.WaterCell cached) {}

    private static final class Node {
        final Surface surface;
        final int distance;
        int direction;

        Node(Surface s, int d) {
            surface = s;
            distance = d;
        }
    }

    private record BankProbe(int x, int z, int y) {}
}
