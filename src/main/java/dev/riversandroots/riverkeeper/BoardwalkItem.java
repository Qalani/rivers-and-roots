package dev.riversandroots.riverkeeper;

import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * A boardwalk that builds out like scaffolding. Used on a boardwalk already placed, it walks along the line of
 * boardwalks in that direction and lays the next plank at the far end, however long the walkway already is: the
 * clicked side's direction for a side, the way the player faces for the top or bottom. Sneaking places it normally.
 * A plank laid on from another keeps its grain straight on, and turns with the walkway round a corner.
 */
public final class BoardwalkItem extends BlockItem {
    /** A walkway longer than this is surely a mistake; it also bounds the walk when nothing ends it sooner. */
    static final int MAX_RUN = 1024;

    public BoardwalkItem(Block block, Settings settings) {
        super(block, settings);
    }

    @Override
    public @Nullable ItemPlacementContext getPlacementContext(ItemPlacementContext context) {
        World world = context.getWorld();
        // As with scaffolding, a boardwalk in hand counts a boardwalk as replaceable, so this is the clicked plank.
        BlockPos from = context.getBlockPos();
        if (!world.getBlockState(from).isOf(getBlock())) return context;
        Direction side = context.getSide();
        if (context.shouldCancelInteraction()) {
            BlockPos next = from.offset(side);
            if (!world.isInBuildLimit(next)) return null;
            ItemPlacementContext beside = ItemPlacementContext.offset(context, next, side);
            return world.getBlockState(next).canReplace(beside) ? beside : null;
        }
        Direction direction = side.getAxis().isHorizontal() ? side : context.getHorizontalPlayerFacing();
        BlockPos.Mutable at = from.mutableCopy().move(direction);
        for (int step = 0; step < MAX_RUN; step++) {
            if (!world.isInBuildLimit(at) || !world.getWorldBorder().contains(at) || !world.isChunkLoaded(at))
                return null;
            BlockState state = world.getBlockState(at);
            if (!state.isOf(getBlock())) {
                ItemPlacementContext end = ItemPlacementContext.offset(context, at.toImmutable(), direction);
                return state.canReplace(end) ? end : null;
            }
            at.move(direction);
        }
        return null;
    }

    @Override
    protected @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        BlockState state = super.getPlacementState(context);
        if (state == null || !state.contains(RiverkeeperBoardwalkBlock.FACING)) return state;
        Direction along = context.getSide();
        BlockState previous =
                context.getWorld().getBlockState(context.getBlockPos().offset(along.getOpposite()));
        if (!previous.isOf(getBlock())) return state;
        return state.with(
                RiverkeeperBoardwalkBlock.FACING, facing(previous.get(RiverkeeperBoardwalkBlock.FACING), along));
    }

    /**
     * How a plank laid on from one facing {@code previous}, in direction {@code along}, faces: the same way straight on
     * or stacked, and back towards where it came from round a turn, as if laid walking out along the new arm.
     */
    static Direction facing(Direction previous, Direction along) {
        return !along.getAxis().isHorizontal() || along.getAxis() == previous.getAxis()
                ? previous
                : along.getOpposite();
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable(getBlock().getTranslationKey() + ".tip").formatted(Formatting.GRAY));
        tooltip.add(
                Text.translatable(getBlock().getTranslationKey() + ".extend").formatted(Formatting.GRAY));
    }
}
