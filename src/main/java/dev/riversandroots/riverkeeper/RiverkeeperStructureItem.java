package dev.riversandroots.riverkeeper;

import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Direction;

/** The normal BlockItem transaction, with one atomic footprint instead of one cell. */
final class RiverkeeperStructureItem extends BlockItem {
    RiverkeeperStructureItem(RiverkeeperStructureBlock block, Settings settings) {
        super(block, settings);
    }

    @Override
    protected boolean place(ItemPlacementContext context, BlockState state) {
        var block = (RiverkeeperStructureBlock) getBlock();
        Direction facing = state.get(RiverkeeperStructureBlock.FACING);
        return block.placeStructure(
                context.getWorld(), block.placementCore(context.getBlockPos(), facing), facing, context.getPlayer());
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable(getBlock().getTranslationKey() + ".tip").formatted(Formatting.GRAY));
    }
}
