package dev.riversandroots.ecology;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.*;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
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
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;

/** One physical-habitat interpretation shared by surveys, generation and watershed wildlife. */
public final class RiverEcology {
    private static final int[][] CARDINAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final TagKey<Block> BARRIERS =
            TagKey.of(RegistryKeys.BLOCK, RiversAndRoots.id("watershed_barriers"));
    private static final TagKey<Block> SUBSTRATES = TagKey.of(RegistryKeys.BLOCK, RiversAndRoots.id("reed_substrates"));
    public static final int BASELINE_VERSION = 1;

    public record GeneratedBaseline(int version, int quality, int waterColumns, RiverForm form) {
        public static final Codec<GeneratedBaseline> CODEC = RecordCodecBuilder.create(i -> i.group(
                        Codec.intRange(1, BASELINE_VERSION).fieldOf("version").forGetter(GeneratedBaseline::version),
                        Codec.intRange(0, 100).fieldOf("quality").forGetter(GeneratedBaseline::quality),
                        Codec.intRange(0, 256).fieldOf("water_columns").forGetter(GeneratedBaseline::waterColumns),
                        Codec.STRING
                                .xmap(RiverForm::fromId, RiverForm::id)
                                .fieldOf("form")
                                .forGetter(GeneratedBaseline::form))
                .apply(i, GeneratedBaseline::new));
    }

    private static final class Persistence {
        static final AttachmentType<GeneratedBaseline> BASELINE = AttachmentRegistry.createPersistent(
                RiversAndRoots.id("generated_river_baseline"), GeneratedBaseline.CODEC);
    }

    private RiverEcology() {}

    private record NoiseKey(ChunkGenerator generator, long seed) {}

    private static final ThreadLocal<LinkedHashMap<NoiseKey, NoiseConfig>> ALTERNATE_NOISE =
            ThreadLocal.withInitial(LinkedHashMap::new);
    /** Features honor their supplied generator, including bounded world-generation previews. */
    public static NoiseConfig generationNoise(ServerWorld world, ChunkGenerator generator, long seed) {
        if (generator == world.getChunkManager().getChunkGenerator() && seed == world.getSeed())
            return world.getChunkManager().getNoiseConfig();
        if (!(generator instanceof NoiseChunkGenerator noiseGenerator))
            return world.getChunkManager().getNoiseConfig();
        var cache = ALTERNATE_NOISE.get();
        var key = new NoiseKey(generator, seed);
        var found = cache.get(key);
        if (found != null) return found;
        var created = NoiseConfig.create(
                noiseGenerator.getSettings().value(),
                world.getRegistryManager().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS),
                seed);
        if (cache.size() >= 4) cache.remove(cache.keySet().iterator().next());
        cache.put(key, created);
        return created;
    }

    public static void initialize() {
        Objects.requireNonNull(Persistence.BASELINE);
    }
    /** Never loads terrain and never creates a baseline for an existing player-edited chunk. */
    public static Optional<GeneratedBaseline> generatedBaseline(ServerWorld world, ChunkPos pos) {
        var chunk = world.getChunkManager().getWorldChunk(pos.x, pos.z);
        return chunk == null ? Optional.empty() : Optional.ofNullable(chunk.getAttached(Persistence.BASELINE));
    }

    public static Optional<GeneratedBaseline> generatedBaseline(Chunk chunk) {
        return Optional.ofNullable(chunk.getAttached(Persistence.BASELINE));
    }

    /** Biome queries use the immutable generator sampler, not loaded terrain. */
    public static RiverForm form(ServerWorld world, BlockPos pos) {
        var generator = world.getChunkManager().getChunkGenerator();
        return form(world.getSeed(), pos, generator, world.getChunkManager().getNoiseConfig());
    }

    public static RiverForm form(long seed, BlockPos pos, ChunkGenerator generator, NoiseConfig noise) {
        var sampler = noise.getMultiNoiseSampler();
        boolean cold = false, dry = false, wetland = false, woodland = false;
        for (int[] d : new int[][] {{0, 0}, {12, 0}, {-12, 0}, {0, 12}, {0, -12}}) {
            var biome = generator
                    .getBiomeSource()
                    .getBiome((pos.getX() + d[0]) >> 2, pos.getY() >> 2, (pos.getZ() + d[1]) >> 2, sampler);
            cold |= biome.matchesKey(BiomeKeys.FROZEN_RIVER) || biome.value().getTemperature() < .15F;
            dry |= biome.value().getTemperature() >= 1.5F;
            wetland |= biome.matchesKey(BiomeKeys.SWAMP) || biome.matchesKey(BiomeKeys.MANGROVE_SWAMP);
            woodland |= biome.isIn(BiomeTags.IS_FOREST) || biome.isIn(BiomeTags.IS_TAIGA);
        }
        if (cold) return RiverForm.COLD;
        if (dry) return RiverForm.DRY;
        if (wetland) return RiverForm.WETLAND;
        if (woodland) return RiverForm.WOODLAND;
        return RiverLandscape.temperateForm(seed, pos.getX(), pos.getZ());
    }

    public static RiverForm dominantForm(RiverSection section) {
        int[] counts = new int[RiverForm.values().length];
        for (var c : section.water()) counts[c.form().ordinal()]++;
        int best = 0;
        for (int n = 1; n < counts.length; n++) if (counts[n] > counts[best]) best = n;
        return RiverForm.values()[best];
    }
    /** Condition does not enter this calculation. Every contribution is present physical habitat. */
    public static int quality(RiverSection section) {
        if (section.water().isEmpty()) return 0;
        Stats[] stats = new Stats[RiverForm.values().length];
        Arrays.setAll(stats, i -> new Stats());
        for (var c : section.water()) stats[c.form().ordinal()].add(c);
        double score = 0;
        int count = 0;
        for (var form : RiverForm.values())
            if (stats[form.ordinal()].water > 0) {
                Stats s = stats[form.ordinal()];
                score += s.score(form) * s.water;
                count += s.water;
            }
        return (int) Math.round(Math.clamp(score / Math.max(1, count), 0, 1) * 100);
    }
    /** Same chunk-clipped evidence as the original generation snapshot, independent of survey overlap. */
    public static int patchQuality(RiverSection section, ChunkPos patch) {
        return quality(clippedSection(section, patch));
    }

    public static RiverSection clippedSection(RiverSection section, ChunkPos patch) {
        List<RiverSection.WaterCell> selected =
                section.water().stream().filter(c -> inChunk(c.pos(), patch)).toList();
        List<RiverSection.BankCell> banks =
                section.banks().stream().filter(c -> inChunk(c.pos(), patch)).toList();
        return assemble(section.seed(), selected, banks, section.surveyedAt());
    }

    private static RiverSection assemble(
            BlockPos seed, List<RiverSection.WaterCell> water, List<RiverSection.BankCell> banks, long time) {
        Map<Long, RiverSection.WaterCell> byWater = new HashMap<>();
        Map<Long, RiverSection.BankCell> byBank = new HashMap<>();
        for (var c : water) byWater.put(column(c.pos()), c);
        for (var b : banks) byBank.put(column(b.pos()), b);
        List<RiverSection.WaterCell> assembled = new ArrayList<>(water.size());
        for (var c : water) {
            int mask = c.intrinsicPlantMask(), barriers = 0;
            boolean cover = false;
            for (int[] d : CARDINAL) {
                boolean blocked = false;
                for (int distance = 1; distance <= 3; distance++) {
                    long key = column(c.pos().getX() + d[0] * distance, c.pos().getZ() + d[1] * distance);
                    var adjacent = byWater.get(key);
                    if (adjacent != null) mask |= adjacent.intrinsicPlantMask();
                    var bank = byBank.get(key);
                    if (bank != null) {
                        mask |= bank.plantMask();
                        cover |= bank.woodyCover();
                        if (distance <= 2) blocked |= bank.barrier();
                    }
                }
                if (blocked) barriers++;
            }
            assembled.add(new RiverSection.WaterCell(
                    c.pos(),
                    c.pathDistance(),
                    c.depth(),
                    c.open(),
                    mask,
                    cover,
                    barriers,
                    c.riffleBed(),
                    c.observedAt(),
                    c.form(),
                    c.intrinsicPlantMask(),
                    c.generatedBaselineQuality(),
                    c.generatedWaterColumns()));
        }
        return new RiverSection(seed, assembled, banks, false, false, time);
    }
    /** Called only in the NEW chunk SPAWN generation stage, after neighboring features completed. */
    public static void captureGeneratedBaseline(ServerWorld world, Chunk chunk) {
        if (world.getRegistryKey() != World.OVERWORLD
                || !(chunk instanceof ProtoChunk)
                || chunk instanceof WrapperProtoChunk
                || chunk.hasBelowZeroRetrogen()
                || chunk.hasAttached(Persistence.BASELINE)) return;
        boolean candidate = false;
        int biomeY = (world.getSeaLevel() - 1) >> 2;
        for (int x = 0; x < 16 && !candidate; x += 4)
            for (int z = 0; z < 16; z += 4) {
                var biome = chunk.getBiomeForNoiseGen(
                        (chunk.getPos().getStartX() + x) >> 2,
                        biomeY,
                        (chunk.getPos().getStartZ() + z) >> 2);
                if (biome.isIn(BiomeTags.IS_RIVER)
                        || biome.matchesKey(BiomeKeys.SWAMP)
                        || biome.matchesKey(BiomeKeys.MANGROVE_SWAMP)) {
                    candidate = true;
                    break;
                }
            }
        if (!candidate) return;
        RiverSection section = sampleGeneratedChunk(world, chunk);
        if (section.water().size() < 4) return;
        boolean river = section.water().stream().anyMatch(c -> {
            var biome = chunk.getBiomeForNoiseGen(
                    c.pos().getX() >> 2, c.pos().getY() >> 2, c.pos().getZ() >> 2);
            return biome.isIn(BiomeTags.IS_RIVER)
                    || biome.matchesKey(BiomeKeys.SWAMP)
                    || biome.matchesKey(BiomeKeys.MANGROVE_SWAMP);
        });
        if (!river) return;
        chunk.setAttached(
                Persistence.BASELINE,
                new GeneratedBaseline(
                        BASELINE_VERSION, quality(section), section.water().size(), dominantForm(section)));
    }
    /** All evidence is inside this chunk, so neither sampling nor persistence touches a neighboring owner. */
    public static RiverSection sampleGeneratedChunk(ServerWorld world, Chunk chunk) {
        return sampleGeneratedChunk(
                world,
                chunk,
                world.getChunkManager().getChunkGenerator(),
                world.getSeed(),
                world.getChunkManager().getNoiseConfig());
    }

    public static RiverSection sampleGeneratedChunk(
            ServerWorld world, Chunk chunk, ChunkGenerator generator, long seed, NoiseConfig noise) {
        List<RiverSection.WaterCell> water = new ArrayList<>();
        List<RiverSection.BankCell> banks = new ArrayList<>();
        Map<Long, RiverForm> forms = new HashMap<>();
        int startX = chunk.getPos().getStartX(), startZ = chunk.getPos().getStartZ(), sea = generator.getSeaLevel() - 1;
        for (int x = startX; x < startX + 16; x++)
            for (int z = startZ; z < startZ + 16; z++) {
                int top = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
                int mask = 0;
                boolean wood = false, barrier = false, found = false;
                for (int y = Math.min(top + 1, world.getTopY() - 1); y >= Math.max(world.getBottomY(), top - 14); y--) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState state = chunk.getBlockState(p);
                    mask |= plantMask(state);
                    wood |= woody(state);
                    barrier |= state.isIn(BARRIERS);
                    if (state.getFluidState().isIn(FluidTags.WATER) && !state.isOf(Blocks.MUDDY_MANGROVE_ROOTS)) {
                        var biome = chunk.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2);
                        if (biome.isIn(BiomeTags.IS_OCEAN)) break;
                        int depth = 0, intrinsic = mask;
                        for (int d = 0; d < 8; d++) {
                            var wet = chunk.getBlockState(p.down(d));
                            if (!wet.getFluidState().isIn(FluidTags.WATER)) break;
                            depth++;
                            intrinsic |= plantMask(wet);
                        }
                        for (int up = 2; up <= 8 && y + up < world.getTopY(); up++)
                            intrinsic |= plantMask(chunk.getBlockState(p.up(up)));
                        BlockState above = chunk.getBlockState(p.up()),
                                bed = chunk.getBlockState(p.down(Math.max(1, depth)));
                        RiverForm localForm =
                                forms.computeIfAbsent(formKey(p), ignored -> form(seed, p, generator, noise));
                        water.add(new RiverSection.WaterCell(
                                p,
                                0,
                                Math.max(1, depth),
                                openWater(state, above, false),
                                intrinsic,
                                false,
                                0,
                                bed.isOf(Blocks.GRAVEL) || id(bed, "riffle_gravel"),
                                world.getTime(),
                                localForm,
                                intrinsic,
                                -1,
                                0));
                        found = true;
                        break;
                    }
                    if (state.isOf(Blocks.ICE)
                            || state.isOf(Blocks.SNOW)
                            || state.isIn(BlockTags.LEAVES)
                            || state.isAir()
                            || state.isReplaceable() && plantMask(state) != 0) continue;
                    if (!state.isReplaceable()) {
                        if (Math.abs(y - sea) <= 4) {
                            var above = chunk.getBlockState(p.up());
                            banks.add(new RiverSection.BankCell(
                                    p.up(),
                                    mask,
                                    wood,
                                    barrier,
                                    state.isIn(SUBSTRATES) && (above.isAir() || plantMask(above) != 0),
                                    world.getTime()));
                        }
                        break;
                    }
                }
            }
        BlockPos firstWater = water.isEmpty()
                ? new BlockPos(startX, sea, startZ)
                : water.getFirst().pos();
        return assemble(firstWater, water, banks, world.getTime());
    }

    public static boolean openWater(BlockState state, BlockState above, boolean covered) {
        return !covered
                && (state.isOf(Blocks.WATER) || id(state, "beaver_pool_water"))
                && (above.isAir() || above.isOf(Blocks.LILY_PAD) || above.isOf(Blocks.ICE));
    }

    public static int plantMask(BlockState state) {
        if (id(state, "reed_bed")
                || id(state, "rushes")
                || id(state, "riverkeeper_habitat_basket")
                || state.isOf(Blocks.SUGAR_CANE)) return RiverSection.REEDS;
        if (id(state, "marsh_iris") || state.isIn(BlockTags.FLOWERS)) return RiverSection.FLOWERS;
        if (state.isOf(Blocks.SEAGRASS)
                || state.isOf(Blocks.TALL_SEAGRASS)
                || state.isOf(Blocks.LILY_PAD)
                || state.isOf(Blocks.KELP)
                || state.isOf(Blocks.KELP_PLANT)) return RiverSection.AQUATIC;
        if (state.isIn(BlockTags.LEAVES)) return RiverSection.WOODY | RiverSection.CANOPY;
        if (state.isIn(BlockTags.SAPLINGS) || state.isOf(Blocks.VINE) || woody(state)) return RiverSection.WOODY;
        return 0;
    }

    public static boolean woody(BlockState state) {
        return id(state, "brushwood_bundle")
                || state.isIn(BlockTags.LOGS)
                || state.isOf(Blocks.MANGROVE_ROOTS)
                || state.isOf(Blocks.MUDDY_MANGROVE_ROOTS)
                || id(state, "beaver_lodge");
    }

    private static boolean id(BlockState state, String path) {
        return Registries.BLOCK.getId(state.getBlock()).equals(Identifier.of("riversandroots", path));
    }

    private static boolean inChunk(BlockPos p, ChunkPos chunk) {
        return (p.getX() >> 4) == chunk.x && (p.getZ() >> 4) == chunk.z;
    }

    private static long column(BlockPos p) {
        return column(p.getX(), p.getZ());
    }
    /** All climate and form region boundaries align to vanilla's four-block biome cells. */
    public static long formKey(BlockPos pos) {
        return BlockPos.asLong(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
    }

    private static long column(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private static final class Stats {
        int water, open, green, mask, shallow, deep, woody, barriers;
        final int[] groupCoverage = new int[4];

        void add(RiverSection.WaterCell c) {
            water++;
            if (c.open()) open++;
            if ((c.plantMask() & 15) != 0) green++;
            mask |= c.plantMask() & 15;
            for (int n = 0; n < 4; n++) if ((c.plantMask() & (1 << n)) != 0) groupCoverage[n]++;
            if (c.depth() == 1) shallow++;
            if (c.depth() >= 2 && c.depth() <= 5) deep++;
            if (c.woodyCover()) woody++;
            barriers += c.barrierEdges();
        }

        double score(RiverForm form) {
            double clear = Math.min(1, open / (water * .80)),
                    vegetation = Math.min(1, green / (water * form.greeneryTarget()));
            double represented = 0,
                    groupTarget = water * Math.max(.025, form.greeneryTarget() / (form.groupTarget() * 2.0));
            for (int count : groupCoverage) represented += Math.min(1, count / groupTarget);
            double diversity = Math.min(1, represented / form.groupTarget());
            double mosaic = .5 * Math.min(1, shallow / (water * form.shallowTarget()))
                    + .5 * Math.min(1, deep / (water * form.deepTarget()));
            double cover = form.woodyTarget() == 0 ? vegetation : Math.min(1, woody / (water * form.woodyTarget()));
            return .25 * clear
                    + .30 * vegetation
                    + .20 * diversity
                    + .15 * mosaic
                    + .10 * cover
                    - .25 * barriers / (water * 4.0);
        }
    }
}
