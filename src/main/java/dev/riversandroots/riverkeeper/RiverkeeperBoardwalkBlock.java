package dev.riversandroots.riverkeeper;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Set;
import net.minecraft.block.*;
import net.minecraft.entity.ai.pathing.NavigationType;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

/** Water-level timber decks and four gentle quarter-block steps. */
public final class RiverkeeperBoardwalkBlock extends Block implements Waterloggable {
    public enum Style implements StringIdentifiable {
        STRAIGHT,
        CORNER,
        STEPS;
        public static final StringIdentifiable.EnumCodec<Style> CODEC = StringIdentifiable.createCodec(Style::values);

        @Override
        public String asString() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final MapCodec<RiverkeeperBoardwalkBlock> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(Style.CODEC.fieldOf("style").forGetter(block -> block.style), createSettingsCodec())
                    .apply(instance, RiverkeeperBoardwalkBlock::new));
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    private static final VoxelShape DECK = VoxelShapes.union(
                    createCuboidShape(0, 12, 0, 16, 16, 16),
                    createCuboidShape(1, 0, 1, 3, 12, 3),
                    createCuboidShape(13, 0, 1, 15, 12, 3),
                    createCuboidShape(1, 0, 13, 3, 12, 15),
                    createCuboidShape(13, 0, 13, 15, 12, 15))
            .simplify();
    private static final VoxelShape[] STEPS = RiverkeeperShapes.horizontal(VoxelShapes.union(
                    createCuboidShape(0, 0, 0, 16, 4, 4), createCuboidShape(0, 0, 4, 16, 8, 8),
                    createCuboidShape(0, 0, 8, 16, 12, 12), createCuboidShape(0, 0, 12, 16, 16, 16))
            .simplify());
    private final Style style;

    public RiverkeeperBoardwalkBlock(Style style, Settings settings) {
        super(settings);
        this.style = style;
        setDefaultState(
                stateManager.getDefaultState().with(FACING, Direction.NORTH).with(WATERLOGGED, false));
    }

    @Override
    public MapCodec<RiverkeeperBoardwalkBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, WATERLOGGED);
    }

    @Override
    public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        FluidState fluid = context.getWorld().getFluidState(context.getBlockPos());
        if (!fluid.isEmpty() && !(fluid.isIn(FluidTags.WATER) && fluid.isStill())) return null;
        if (style != Style.CORNER
                && !DeckSupports.reachable(context.getWorld(), Set.of(context.getBlockPos()), context.getPlayer()))
            return null;
        return getDefaultState()
                .with(FACING, context.getHorizontalPlayerFacing().getOpposite())
                .with(WATERLOGGED, fluid.isIn(FluidTags.WATER));
    }

    /** Like scaffolding: with a boardwalk in hand a boardwalk can be built past, so the item sees the clicked one. */
    @Override
    protected boolean canReplace(BlockState state, ItemPlacementContext context) {
        return style == Style.STRAIGHT && context.getStack().isOf(asItem());
    }

    /** Legs and arches follow the deck; see {@link DeckSupports}. */
    @Override
    protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState old, boolean notify) {
        super.onBlockAdded(state, world, pos, old, notify);
        if (!old.isOf(this) || old.get(FACING) != state.get(FACING)) DeckSupports.queue(world, pos);
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        if (!next.isOf(this) || next.get(FACING) != state.get(FACING)) DeckSupports.queue(world, pos);
        super.onStateReplaced(state, world, pos, next, moved);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return style == Style.STEPS ? STEPS[state.get(FACING).getHorizontal()] : DECK;
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState getStateForNeighborUpdate(
            BlockState state,
            Direction direction,
            BlockState neighbor,
            WorldAccess world,
            BlockPos pos,
            BlockPos neighborPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return super.getStateForNeighborUpdate(state, direction, neighbor, world, pos, neighborPos);
    }

    @Override
    protected BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.rotate(mirror.getRotation(state.get(FACING)));
    }

    @Override
    protected boolean canPathfindThrough(BlockState state, NavigationType type) {
        return false;
    }
}
