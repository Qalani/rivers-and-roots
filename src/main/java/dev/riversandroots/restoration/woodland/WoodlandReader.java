package dev.riversandroots.restoration.woodland;

import dev.riversandroots.RiversAndRoots;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import org.jetbrains.annotations.Nullable;

/**
 * Reads one woodland cell: both columns' low bands, and each column from its canopy down to the ground. One read is
 * one bounded unit of survey work, normally 15 to 35 block reads and never more than about 120. Shared by surveys
 * and the generated baseline, so both see the same evidence.
 */
public final class WoodlandReader {
    public static final TagKey<Block> UNDERSTOREY = tag("woodland_understorey"),
            FIELD_LAYER = tag("woodland_field_layer"),
            GROUND_LAYER = tag("woodland_ground_layer"),
            DEAD_WOOD = tag("woodland_dead_wood"),
            BARRIERS = tag("woodland_barriers");
    private static final int WALK = 48;

    private WoodlandReader() {}

    private static TagKey<Block> tag(String path) {
        return TagKey.of(RegistryKeys.BLOCK, RiversAndRoots.id(path));
    }

    /** Where blocks can be read. A chunk this returns {@code null} for is unknown terrain. */
    public interface Access {
        @Nullable
        Chunk chunk(int chunkX, int chunkZ);

        int bottomY();
    }

    /**
     * One cell's evidence. {@code y} is the first block above the sample column's ground, or the water surface.
     *
     * @param scrub understorey, saplings, or a field layer other than short grass alone: enough to soften an edge
     */
    public record Reading(
            boolean water,
            int y,
            int canopy,
            String species,
            int understorey,
            boolean sapling,
            int field,
            boolean groundLayer,
            int deadWood,
            boolean veteran,
            boolean barrier,
            boolean scrub,
            RegistryEntry<Biome> biome) {}

    private static final class Column {
        final int x, z, top;
        final BlockState[] walked = new BlockState[WALK];
        int ground = Integer.MIN_VALUE;
        boolean water;
        int topLeaf = Integer.MIN_VALUE;
        boolean leafTop;
        String leafSpecies = "";

        Column(int x, int z, int top) {
            this.x = x;
            this.z = z;
            this.top = top;
        }

        @Nullable
        BlockState walked(int y) {
            int i = top - y;
            return i >= 0 && i < WALK ? walked[i] : null;
        }
    }

    /** The sample column of the cell whose even column is {@code x}: the member with an even x + z. */
    public static int sampleX(int x, int z) {
        return (x + z & 1) == 0 ? x : x + 1;
    }

    /** Reads the cell whose even column is {@code x}, or returns {@code null} when its chunk is unknown. */
    @Nullable
    public static Reading read(Access access, int x, int z) {
        Chunk chunk = access.chunk(x >> 4, z >> 4);
        if (chunk == null) return null;
        Map<Long, BlockState> cache = new HashMap<>();
        int sample = sampleX(x, z);
        Column a = walk(chunk, access.bottomY(), sample, z), b = walk(chunk, access.bottomY(), sample ^ 1, z);
        if (a.water) {
            return new Reading(
                    true,
                    a.ground,
                    0,
                    "",
                    0,
                    false,
                    0,
                    false,
                    0,
                    false,
                    false,
                    false,
                    chunk.getBiomeForNoiseGen(sample >> 2, a.ground >> 2, z >> 2));
        }
        int understorey = 0, field = 0, dead = 0;
        boolean sapling = false, groundLayer = false, veteran = false, barrier = false, scrub = false;
        for (Column column : new Column[] {a, b}) {
            if (column.water) continue;
            int g = column.ground;
            BlockState groundState = state(access, chunk, cache, column, column.x, g, column.z);
            if (groundState != null) {
                groundLayer |= groundState.isIn(GROUND_LAYER);
                barrier |= groundState.isIn(BARRIERS);
                if (groundState.isIn(DEAD_WOOD)) dead |= WoodlandSection.OTHER_DEAD;
            }
            boolean bushLeaves = false, bandLog = false, highLeaves = false;
            for (int y = g + 1; y <= g + 4; y++) {
                BlockState s = state(access, chunk, cache, column, column.x, y, column.z);
                if (s == null || s.isAir()) continue;
                int up = y - g;
                if (s.isIn(BARRIERS)) barrier = true;
                if (s.isIn(BlockTags.LEAVES)) {
                    if (up <= 3) bushLeaves = true;
                    else highLeaves = true;
                    continue;
                }
                if (s.isIn(BlockTags.LOGS)) {
                    bandLog = true;
                    var axis = s.contains(Properties.AXIS) ? s.get(Properties.AXIS) : Direction.Axis.Y;
                    if (axis != Direction.Axis.Y && up <= 2) dead |= WoodlandSection.FALLEN;
                    continue;
                }
                if (up <= 3 && s.isIn(UNDERSTOREY)) {
                    understorey |= s.isOf(Blocks.AZALEA) || s.isOf(Blocks.FLOWERING_AZALEA)
                            ? WoodlandSection.AZALEA
                            : s.isOf(Blocks.SWEET_BERRY_BUSH) ? WoodlandSection.BERRY : WoodlandSection.OTHER_SHRUB;
                    continue;
                }
                if (up == 1 && s.isIn(BlockTags.SAPLINGS)) {
                    sapling = true;
                    continue;
                }
                if (up <= 2 && s.isIn(FIELD_LAYER)) {
                    field |= s.isOf(Blocks.FERN) || s.isOf(Blocks.LARGE_FERN)
                            ? WoodlandSection.FERN
                            : s.isIn(BlockTags.SMALL_FLOWERS)
                                            || s.isIn(BlockTags.TALL_FLOWERS)
                                            || s.isOf(Blocks.PINK_PETALS)
                                    ? WoodlandSection.FLOWER
                                    : WoodlandSection.GRASS;
                    if (!s.isOf(Blocks.SHORT_GRASS)) scrub = true;
                    continue;
                }
                if (up == 1 && s.isIn(GROUND_LAYER)) groundLayer = true;
                if (up <= 2 && s.isIn(DEAD_WOOD)) dead |= WoodlandSection.OTHER_DEAD;
                if ((s.isOf(Blocks.BROWN_MUSHROOM) || s.isOf(Blocks.RED_MUSHROOM))
                        && onWood(access, chunk, cache, column, column.x, y, column.z)) dead |= WoodlandSection.FUNGI;
            }
            if (bushLeaves && !bandLog && !highLeaves) understorey |= WoodlandSection.BUSH;
            int trunkTop = g;
            while (trunkTop - g < WALK) {
                BlockState s = state(access, chunk, cache, column, column.x, trunkTop + 1, column.z);
                if (s == null || !verticalLog(s)) break;
                trunkTop++;
            }
            int trunk = trunkTop - g;
            if (trunk >= 1) {
                if (trunk >= 11 || twoByTwo(access, chunk, cache, column.x, g + 1, column.z)) veteran = true;
                if (trunk >= 3 && snag(access, chunk, cache, column, trunkTop)) dead |= WoodlandSection.SNAG;
            }
        }
        scrub |= understorey != 0 || sapling;
        boolean canopy = a.leafTop && a.topLeaf >= a.ground + 4;
        int depth = 0;
        if (canopy)
            for (int y = a.topLeaf; y >= a.ground + 4; y--) {
                BlockState s = a.walked(y);
                if (s != null && s.isIn(BlockTags.LEAVES)) depth++;
            }
        return new Reading(
                false,
                a.ground + 1,
                canopy ? Math.max(1, depth) : 0,
                canopy ? a.leafSpecies : "",
                understorey,
                sapling,
                field,
                groundLayer,
                dead,
                veteran,
                barrier,
                scrub,
                chunk.getBiomeForNoiseGen(sample >> 2, (a.ground + 1) >> 2, z >> 2));
    }

    /** Walks down from the column's highest motion-blocking block to its ground or water surface. */
    private static Column walk(Chunk chunk, int bottom, int x, int z) {
        int top = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, x & 15, z & 15);
        Column column = new Column(x, z, top);
        var pos = new BlockPos.Mutable();
        boolean firstBlock = true;
        for (int y = top; y >= Math.max(bottom, top - WALK + 1); y--) {
            BlockState s = chunk.getBlockState(pos.set(x, y, z));
            column.walked[top - y] = s;
            if (s.isAir()) continue;
            if (s.isIn(BlockTags.LEAVES)) {
                if (firstBlock) {
                    column.leafTop = true;
                    column.topLeaf = y;
                    column.leafSpecies = species(s);
                }
                firstBlock = false;
                continue;
            }
            firstBlock = false;
            if (passThrough(s)) continue;
            if (s.isOf(Blocks.ICE)
                    || s.isOf(Blocks.PACKED_ICE)
                    || s.isOf(Blocks.BLUE_ICE)
                    || s.getFluidState().isIn(FluidTags.WATER)) {
                column.water = true;
                column.ground = y;
                return column;
            }
            if (ground(chunk, pos, s)) {
                column.ground = y;
                return column;
            }
        }
        // No ground within reach: treat the lowest block read as the ground, with no evidence above it.
        column.ground = Math.max(bottom, top - WALK + 1);
        return column;
    }

    /** Wood, roots and woody growth are passed through on the way down to the ground. */
    private static boolean passThrough(BlockState s) {
        return s.isIn(BlockTags.LOGS)
                || s.isOf(Blocks.MANGROVE_ROOTS)
                || s.isOf(Blocks.MUDDY_MANGROVE_ROOTS)
                || s.isOf(Blocks.BROWN_MUSHROOM_BLOCK)
                || s.isOf(Blocks.RED_MUSHROOM_BLOCK)
                || s.isOf(Blocks.MUSHROOM_STEM)
                || s.isOf(Blocks.BEE_NEST)
                || s.isOf(Blocks.VINE)
                || s.isOf(Blocks.COCOA);
    }

    private static boolean ground(Chunk chunk, BlockPos pos, BlockState s) {
        return s.isSideSolidFullSquare(chunk, pos, Direction.UP)
                || s.isOf(Blocks.DIRT_PATH)
                || s.isOf(Blocks.FARMLAND)
                || s.isOf(Blocks.MUD)
                || s.isOf(Blocks.SOUL_SAND);
    }

    private static boolean verticalLog(BlockState s) {
        return s.isIn(BlockTags.LOGS) && (!s.contains(Properties.AXIS) || s.get(Properties.AXIS) == Direction.Axis.Y);
    }

    /** A dead standing trunk: no leaves or continuing branch within two blocks of its top. */
    private static boolean snag(Access access, Chunk chunk, Map<Long, BlockState> cache, Column column, int top) {
        for (int up = 1; up <= 2; up++) {
            BlockState s = state(access, chunk, cache, column, column.x, top + up, column.z);
            if (s != null && (s.isIn(BlockTags.LEAVES) || s.isIn(BlockTags.LOGS))) return false;
        }
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int y = top; y <= top + 2; y++) {
                    BlockState s = read(access, chunk, cache, column.x + dx, y, column.z + dz);
                    if (s == null) continue;
                    if (s.isIn(BlockTags.LEAVES)) return false;
                    if (y > top && s.isIn(BlockTags.LOGS)) return false;
                }
            }
        return true;
    }

    private static boolean twoByTwo(Access access, Chunk chunk, Map<Long, BlockState> cache, int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx += 2)
            for (int dz = -1; dz <= 1; dz += 2)
                if (log(read(access, chunk, cache, x + dx, y, z))
                        && log(read(access, chunk, cache, x, y, z + dz))
                        && log(read(access, chunk, cache, x + dx, y, z + dz))) return true;
        return false;
    }

    private static boolean onWood(
            Access access, Chunk chunk, Map<Long, BlockState> cache, Column column, int x, int y, int z) {
        if (log(state(access, chunk, cache, column, x, y - 1, z))) return true;
        for (var d : Direction.Type.HORIZONTAL)
            if (log(read(access, chunk, cache, x + d.getOffsetX(), y, z + d.getOffsetZ()))) return true;
        return false;
    }

    private static boolean log(@Nullable BlockState s) {
        return s != null && s.isIn(BlockTags.LOGS);
    }

    @Nullable
    private static BlockState state(
            Access access, Chunk chunk, Map<Long, BlockState> cache, Column column, int x, int y, int z) {
        BlockState walked = column.walked(y);
        return walked != null ? walked : read(access, chunk, cache, x, y, z);
    }

    @Nullable
    private static BlockState read(Access access, Chunk home, Map<Long, BlockState> cache, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        if (cache.containsKey(key)) return cache.get(key);
        Chunk chunk = (x >> 4) == home.getPos().x && (z >> 4) == home.getPos().z ? home : access.chunk(x >> 4, z >> 4);
        BlockState state = chunk == null || y < access.bottomY() ? null : chunk.getBlockState(new BlockPos(x, y, z));
        cache.put(key, state);
        return state;
    }

    /**
     * A tree species from a leaf or log block: the block ID without {@code _leaves}, {@code _log}, {@code _wood},
     * {@code stripped_} or {@code flowering_}, so oak leaves and oak logs are one species. Other mods' trees count.
     */
    public static String species(BlockState state) {
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        String path = id.getPath()
                .replace("stripped_", "")
                .replace("flowering_", "")
                .replaceAll("_(leaves|log|wood|stem|hyphae)$", "");
        return id.getNamespace().equals("minecraft") ? path : id.getNamespace() + ":" + path;
    }
}
