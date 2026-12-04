package dev.riversandroots.riverkeeper;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the timbers under Riverkeeper decks in step with the decks: legs down to the bed through up to
 * {@link DeckSpan#MAX_LEG} blocks of air or water, and lattice arches or brackets from those legs out over deeper
 * water. Supports are scenery: they cost nothing, drop nothing and are rebuilt whenever a deck nearby changes or its
 * chunk loads. A deck too far out over deep water to be carried is refused when placed.
 */
public final class DeckSupports {
    /** Deck refreshes per world tick; each also recomputes the decks in line with it. */
    private static final int BUDGET = 8;
    /** How far down a deck looks for the bed. Anything deeper is simply deep. */
    private static final int PROBE = 64;
    /** Cells under a deck that can hold its supports; stale supports further down than this are not looked for. */
    private static final int REACH = DeckSpan.MAX_LEG + 2;

    private static final Map<ServerWorld, LinkedHashSet<Long>> QUEUE = new WeakHashMap<>();
    private static boolean registered;

    private DeckSupports() {}

    /** What is under a deck: how many open cells down to the bed, and whether any of them is water. */
    record Probe(int depth, boolean wet) {
        boolean deep() {
            return depth > DeckSpan.MAX_LEG && wet;
        }

        /** Legs reach the bed, or the deck sits on it: an arch can spring from here. */
        boolean anchor() {
            return depth <= DeckSpan.MAX_LEG;
        }
    }

    /** How the deep decks either side of a deck end: how many there are, and whether legs stand beyond them. */
    private record End(int count, boolean anchored) {}

    /** The arch a deep deck sits on: across {@code deep} deep decks, the deck {@code index} from the legs end. */
    record Arch(Direction.Axis axis, int deep, boolean bracket, int index, boolean reverse) {
        int[] column() {
            int[] cells = DeckSpan.column(index, deep, bracket);
            if (reverse) for (int k = 0; k < cells.length; k++) cells[k] = DeckSpan.reversed(cells[k]);
            return cells;
        }

        boolean betterThan(Arch other) {
            if (bracket != other.bracket) return !bracket;
            return deep < other.deep;
        }
    }

    /** A sentinel for a deck whose line runs into an unloaded chunk: left as it is until that chunk loads. */
    private static final Arch UNKNOWN = new Arch(Direction.Axis.X, 0, false, 0, false);

    static void register() {
        if (registered) return;
        registered = true;
        ServerTickEvents.END_WORLD_TICK.register(DeckSupports::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> QUEUE.remove(world));
        ServerChunkEvents.CHUNK_LOAD.register(
                (world, chunk) -> world.getServer().execute(() -> retrofit(world, chunk)));
    }

    public static boolean isDeck(BlockState state) {
        if (state.isOf(RiverkeeperBuildings.BOARDWALK) || state.isOf(RiverkeeperBuildings.BOARDWALK_STEPS)) return true;
        return state.isOf(RiverkeeperBuildings.FOOTBRIDGE)
                && state.get(RiverkeeperFootbridgeBlock.PART) < RiverkeeperFootbridgeBlock.DECK_PARTS;
    }

    /** Cells supports can stand in: air, water and the kelp swaying in it, or supports already there. */
    static boolean open(BlockState state) {
        return state.isAir()
                || state.isOf(Blocks.WATER)
                || state.isOf(Blocks.KELP)
                || state.isOf(Blocks.KELP_PLANT)
                || state.isOf(RiverkeeperBuildings.DECK_SUPPORT);
    }

    /** Asks for the supports under and in line with {@code pos} to be brought up to date soon. */
    public static void queue(World world, BlockPos pos) {
        if (world instanceof ServerWorld server)
            QUEUE.computeIfAbsent(server, w -> new LinkedHashSet<>()).add(pos.asLong());
    }

    static boolean pending(ServerWorld world) {
        var queue = QUEUE.get(world);
        return queue != null && !queue.isEmpty();
    }

    private static void tick(ServerWorld world) {
        var queue = QUEUE.get(world);
        if (queue == null) return;
        for (int n = 0; n < BUDGET && !queue.isEmpty(); n++) {
            var first = queue.iterator();
            long pos = first.next();
            first.remove();
            refresh(world, BlockPos.fromLong(pos), queue);
        }
        if (queue.isEmpty()) QUEUE.remove(world);
    }

    /** Decks in a world saved before they had supports get them as their chunks load. */
    private static void retrofit(ServerWorld world, WorldChunk chunk) {
        if (world.getChunkManager().getWorldChunk(chunk.getPos().x, chunk.getPos().z) != chunk) return;
        var sections = chunk.getSectionArray();
        for (int section = 0; section < sections.length; section++) {
            var contents = sections[section];
            if (contents.isEmpty() || !contents.hasAny(DeckSupports::isDeck)) continue;
            int bottom = world.getBottomY() + section * 16;
            for (int x = 0; x < 16; x++)
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++)
                        if (isDeck(contents.getBlockState(x, y, z)))
                            queue(
                                    world,
                                    new BlockPos(
                                            chunk.getPos().getStartX() + x,
                                            bottom + y,
                                            chunk.getPos().getStartZ() + z));
        }
    }

    /** Rebuilds the supports under {@code pos} and under every deck in line with it that it could change. */
    static void refresh(ServerWorld world, BlockPos pos, Set<Long> pending) {
        if (!RiverkeeperStructureBlock.loaded(world, pos)) return;
        Map<Long, Probe> probes = new HashMap<>();
        Set<BlockPos> decks = new LinkedHashSet<>();
        decks.add(pos);
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos.Mutable at = pos.mutableCopy();
            for (int n = 0; n <= DeckSpan.MAX_SPAN + 1; n++) {
                at.move(direction);
                if (!RiverkeeperStructureBlock.loaded(world, at) || !isDeck(world.getBlockState(at))) break;
                decks.add(at.toImmutable());
            }
        }
        for (BlockPos deck : decks) {
            if (!deck.equals(pos)) pending.remove(deck.asLong());
            update(world, deck, probes);
        }
    }

    private static void update(ServerWorld world, BlockPos deck, Map<Long, Probe> probes) {
        BlockState state = world.getBlockState(deck);
        if (!isDeck(state)) {
            apply(world, deck, new int[0], Direction.Axis.X);
            return;
        }
        Direction.Axis along = state.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING)
                .getAxis();
        Probe probe = probe(world, deck, probes);
        if (probe.anchor()) {
            int[] legs = new int[probe.depth()];
            java.util.Arrays.fill(legs, DeckSpan.LEG);
            apply(world, deck, legs, along);
        } else if (probe.deep()) {
            Arch arch = arch(world, deck, probes, Set.of());
            if (arch == UNKNOWN) return;
            if (arch == null) apply(world, deck, new int[0], along);
            else apply(world, deck, arch.column(), arch.axis());
        } else apply(world, deck, new int[0], along);
    }

    static Probe probe(World world, BlockPos deck, Map<Long, Probe> probes) {
        Probe known = probes.get(deck.asLong());
        if (known != null) return known;
        int depth = 0;
        boolean wet = false;
        BlockPos.Mutable at = deck.mutableCopy();
        while (depth < PROBE) {
            at.move(Direction.DOWN);
            if (at.getY() < world.getBottomY()) break;
            BlockState state = world.getBlockState(at);
            if (!open(state)) break;
            wet |= state.getFluidState().isIn(FluidTags.WATER);
            depth++;
        }
        Probe probe = new Probe(depth, wet);
        probes.put(deck.asLong(), probe);
        return probe;
    }

    /**
     * The arch carrying a deep deck: a full arch where legs stand at both ends of its run of deep decks, else a bracket
     * from the legs at one end, along whichever axis spans less. Null when no run within reach touches legs, and
     * {@link #UNKNOWN} when finding out would mean reading an unloaded chunk. {@code planned} are decks about to be
     * placed, counted as already there.
     */
    static @Nullable Arch arch(World world, BlockPos deck, Map<Long, Probe> probes, Set<BlockPos> planned) {
        Arch best = null;
        for (Direction.Axis axis : new Direction.Axis[] {Direction.Axis.X, Direction.Axis.Z}) {
            End before = end(world, deck, Direction.from(axis, Direction.AxisDirection.NEGATIVE), probes, planned);
            End after = end(world, deck, Direction.from(axis, Direction.AxisDirection.POSITIVE), probes, planned);
            if (before == null || after == null) return UNKNOWN;
            int deep = before.count() + 1 + after.count();
            if (deep > DeckSpan.MAX_SPAN || !(before.anchored() || after.anchored())) continue;
            boolean bracket = !(before.anchored() && after.anchored());
            Arch arch = new Arch(
                    axis, deep, bracket, before.anchored() ? before.count() : after.count(), !before.anchored());
            if (best == null || arch.betterThan(best)) best = arch;
        }
        return best;
    }

    private static @Nullable End end(
            World world, BlockPos deck, Direction direction, Map<Long, Probe> probes, Set<BlockPos> planned) {
        BlockPos.Mutable at = deck.mutableCopy();
        for (int count = 0; ; count++) {
            at.move(direction);
            if (!RiverkeeperStructureBlock.loaded(world, at)) return null;
            if (!planned.contains(at) && !isDeck(world.getBlockState(at))) return new End(count, false);
            Probe probe = probe(world, at.toImmutable(), probes);
            if (!probe.deep()) return new End(count, probe.anchor());
            if (count >= DeckSpan.MAX_SPAN) return new End(count + 1, false);
        }
    }

    /**
     * Whether decks about to be placed at {@code planned} would all be carried: over deep water, each needs legs on the
     * bed within {@link DeckSpan#MAX_SPAN} decks along a line of decks. Tells the player why when not.
     */
    public static boolean reachable(World world, Set<BlockPos> planned, @Nullable PlayerEntity player) {
        Map<Long, Probe> probes = new HashMap<>();
        for (BlockPos deck : planned) {
            if (!probe(world, deck, probes).deep() || arch(world, deck, probes, planned) != null) continue;
            if (player instanceof ServerPlayerEntity server)
                server.sendMessage(Text.translatable("message.riversandroots.deck_too_far", DeckSpan.MAX_SPAN), true);
            return false;
        }
        return true;
    }

    /**
     * Sets the cells under a deck to {@code column}, top first, and clears any supports left below it. Only open cells
     * are touched, so supports never replace the bed, a plant or anything built.
     */
    private static void apply(ServerWorld world, BlockPos deck, int[] column, Direction.Axis axis) {
        BlockPos.Mutable at = deck.mutableCopy();
        int reach = Math.max(column.length, REACH);
        for (int k = 1; k <= reach; k++) {
            at.move(Direction.DOWN);
            if (at.getY() < world.getBottomY()) return;
            BlockState current = world.getBlockState(at);
            boolean support = current.isOf(RiverkeeperBuildings.DECK_SUPPORT);
            if (!support && !open(current)) return;
            int shape = k <= column.length ? column[k - 1] : -1;
            if (shape >= 0) {
                BlockState wanted = RiverkeeperBuildings.DECK_SUPPORT
                        .getDefaultState()
                        .with(RiverkeeperDeckSupportBlock.SHAPE, shape)
                        .with(RiverkeeperDeckSupportBlock.AXIS, axis)
                        .with(
                                RiverkeeperDeckSupportBlock.WATERLOGGED,
                                current.getFluidState().isIn(FluidTags.WATER));
                if (current != wanted) world.setBlockState(at, wanted, Block.NOTIFY_ALL);
            } else if (support) world.setBlockState(at, current.getFluidState().getBlockState(), Block.NOTIFY_ALL);
        }
    }
}
