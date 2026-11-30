package dev.riversandroots.beaver;

import com.mojang.serialization.MapCodec;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import java.util.Locale;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.PillarBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

/** Only a fresh, finite gnaw stage arms a collectible. Mining drops ordinary stripped wood. */
public final class GnawedLogBlock extends PillarBlock {
    public static final MapCodec<GnawedLogBlock> CODEC = createCodec(GnawedLogBlock::new);

    public enum Wood implements StringIdentifiable {
        OAK,
        SPRUCE,
        BIRCH,
        JUNGLE,
        ACACIA,
        DARK_OAK,
        MANGROVE,
        CHERRY;

        @Override
        public String asString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Wood> WOOD = EnumProperty.of("wood", Wood.class);
    public static final IntProperty STAGE = IntProperty.of("gnaw", 1, 4);
    public static final BooleanProperty FRAGMENT = BooleanProperty.of("fragment");
    /** Cross-sections use vanilla model pixels; cache every shape instead of rebuilding it while rendering/pathing. */
    private static final double[][][] CUTS = {
        {{0, 5, 0}, {5, 6, .5}, {6, 7, 1}, {7, 9, 1.5}, {9, 10, 1}, {10, 11, .5}, {11, 16, 0}},
        {
            {0, 4, 0},
            {4, 5, .75},
            {5, 6, 1.5},
            {6, 7, 2.25},
            {7, 9, 3},
            {9, 10, 2.25},
            {10, 11, 1.5},
            {11, 12, .75},
            {12, 16, 0}
        },
        {
            {0, 3, 0},
            {3, 4, 1},
            {4, 5, 2},
            {5, 6, 3},
            {6, 7, 4},
            {7, 9, 4.5},
            {9, 10, 4},
            {10, 11, 3},
            {11, 12, 2},
            {12, 13, 1},
            {13, 16, 0}
        },
        {
            {0, 2, 0},
            {2, 3, 1},
            {3, 4, 2},
            {4, 5, 3},
            {5, 6, 4},
            {6, 7, 5},
            {7, 9, 6},
            {9, 10, 5},
            {10, 11, 4},
            {11, 12, 3},
            {12, 13, 2},
            {13, 14, 1},
            {14, 16, 0}
        }
    };

    private static final VoxelShape[][][] SHAPES = createShapes();

    public GnawedLogBlock(Settings settings) {
        super(settings.nonOpaque());
        setDefaultState(stateManager
                .getDefaultState()
                .with(AXIS, Direction.Axis.Y)
                .with(WOOD, Wood.OAK)
                .with(STAGE, 1)
                .with(FRAGMENT, true));
    }

    @Override
    public MapCodec<GnawedLogBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(WOOD, STAGE, FRAGMENT);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return shape(state);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return shape(state);
    }

    @Override
    protected VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return shape(state);
    }

    private static VoxelShape shape(BlockState state) {
        return SHAPES[state.get(STAGE) - 1][state.get(FRAGMENT) ? 1 : 0][
                state.get(AXIS).ordinal()];
    }

    private static VoxelShape[][][] createShapes() {
        VoxelShape[][][] result = new VoxelShape[4][2][3];
        for (int stage = 0; stage < 4; stage++)
            for (int fragment = 0; fragment < 2; fragment++)
                for (Direction.Axis axis : Direction.Axis.values()) {
                    VoxelShape shape = VoxelShapes.empty();
                    double deepest = 0;
                    for (double[] cut : CUTS[stage]) {
                        double inset = cut[2];
                        deepest = Math.max(deepest, inset);
                        shape = VoxelShapes.union(
                                shape, section(axis, inset, cut[0], inset, 16 - inset, cut[1], 16 - inset));
                    }
                    if (fragment != 0)
                        shape = VoxelShapes.union(shape, section(axis, 7.25, 7.25, deepest - .5, 8.75, 8.75, deepest));
                    result[stage][fragment][axis.ordinal()] = shape.simplify();
                }
        return result;
    }

    private static VoxelShape section(
            Direction.Axis axis, double x0, double y0, double z0, double x1, double y1, double z1) {
        // Match the saved blockstate model rotations: Y unchanged, Z x=90,
        // X x=90/y=90. The full-size log ends always follow the pillar axis.
        return switch (axis) {
            case Y -> createCuboidShape(x0, y0, z0, x1, y1, z1);
            case X -> createCuboidShape(y0, z0, x0, y1, z1, x1);
            case Z -> createCuboidShape(x0, z0, 16 - y1, x1, z1, 16 - y0);
        };
    }

    public static boolean eligible(ServerWorld world, BlockPos pos) {
        return eligible(world, pos, false);
    }

    public static boolean eligibleFresh(ServerWorld world, BlockPos pos) {
        return eligible(world, pos, true);
    }

    private static boolean eligible(ServerWorld world, BlockPos pos, boolean fresh) {
        if (!world.isChunkLoaded(pos)
                || !world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)
                || !(fresh ? BeaverEngineering.canGnawFresh(world, pos) : BeaverEngineering.canGnaw(world, pos)))
            return false;
        BlockState state = world.getBlockState(pos);
        // Gathering never waits for a player to collect a fragment. The single
        // uncollected chip remains available while finite gnaw stages advance.
        if (state.isOf(BeaverContent.GNAWED_LOG)) return true;
        if (!state.isIn(BlockTags.LOGS) || !state.contains(AXIS) || state.get(AXIS) != Direction.Axis.Y) return false;
        String id = Registries.BLOCK.getId(state.getBlock()).toString();
        for (Wood wood : Wood.values()) if (id.equals("minecraft:" + wood.asString() + "_log")) return true;
        return false;
    }

    public static boolean gnaw(ServerWorld world, BlockPos pos) {
        if (!eligibleFresh(world, pos)) return false;
        BlockState old = world.getBlockState(pos), next;
        // Four cuts retain a collectible trunk; the fifth commits a complete,
        // protected tree plan before any source block is removed.
        if (old.isOf(BeaverContent.GNAWED_LOG) && old.get(STAGE) == 4) return BeaverTreeFelling.fell(world, pos);
        if (old.isOf(BeaverContent.GNAWED_LOG))
            next = old.with(STAGE, old.get(STAGE) + 1).with(FRAGMENT, true);
        else {
            String id = Registries.BLOCK.getId(old.getBlock()).getPath();
            Wood wood = Wood.OAK;
            for (Wood v : Wood.values()) if (id.equals(v.asString() + "_log")) wood = v;
            next = BeaverContent.GNAWED_LOG.getDefaultState().with(WOOD, wood);
        }
        if (!world.setBlockState(pos, next, Block.NOTIFY_ALL)) return false;
        world.playSound(null, pos, SoundEvents.BLOCK_WOOD_BREAK, SoundCategory.NEUTRAL, .45f, 1.35f);
        return true;
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (world.isClient) return ActionResult.SUCCESS;
        if (!world.canPlayerModifyAt(player, pos) || !player.canModifyBlocks()) return ActionResult.FAIL;
        if (state.get(FRAGMENT)) {
            // Consume first: two same-tick interactions cannot collect the same chip.
            world.setBlockState(pos, state.with(FRAGMENT, false), Block.NOTIFY_ALL);
            ItemStack tooth = new ItemStack(BeaverContent.TOOTH_FRAGMENT);
            if (!player.getInventory().insertStack(tooth)) player.dropItem(tooth, false);
            player.sendMessage(Text.translatable("message.riversandroots.tooth_found"), true);
        } else player.sendMessage(Text.translatable("message.riversandroots.gnaw_empty"), true);
        return ActionResult.CONSUME;
    }
}
