package dev.riversandroots.beaver;

import net.minecraft.block.BlockState;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.BlockStateComponent;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import org.jetbrains.annotations.Nullable;

/** One placeable log item; its saved block-state component selects the wood and cut. */
public final class GnawedLogItem extends BlockItem {
    public GnawedLogItem(Settings settings) {
        super(BeaverContent.GNAWED_LOG, settings);
    }

    public static ItemStack variant(GnawedLogBlock.Wood wood, int stage) {
        ItemStack stack = new ItemStack(BeaverContent.GNAWED_LOG_ITEM);
        stack.set(
                DataComponentTypes.BLOCK_STATE,
                BlockStateComponent.DEFAULT
                        .with(GnawedLogBlock.WOOD, wood)
                        .with(GnawedLogBlock.STAGE, Math.clamp(stage, 1, 4))
                        .with(GnawedLogBlock.FRAGMENT, false));
        return stack;
    }

    public static GnawedLogBlock.Wood wood(ItemStack stack) {
        var wood = stack.getOrDefault(DataComponentTypes.BLOCK_STATE, BlockStateComponent.DEFAULT)
                .getValue(GnawedLogBlock.WOOD);
        return wood == null ? GnawedLogBlock.Wood.OAK : wood;
    }

    public static int stage(ItemStack stack) {
        Integer stage = stack.getOrDefault(DataComponentTypes.BLOCK_STATE, BlockStateComponent.DEFAULT)
                .getValue(GnawedLogBlock.STAGE);
        return stage == null ? 1 : stage;
    }

    /** A single stable client predicate selects the same 32 existing block models. */
    public static float modelVariant(ItemStack stack) {
        return (wood(stack).ordinal() * 4 + stage(stack) - 1) / 31F;
    }

    @Override
    public Text getName(ItemStack stack) {
        return Text.translatable(
                "item.riversandroots.gnawed_log.variant",
                Text.translatable("block.minecraft." + wood(stack).asString() + "_log"),
                stage(stack));
    }

    @Override
    protected @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        BlockState state = super.getPlacementState(context);
        return state == null ? null : state.with(GnawedLogBlock.FRAGMENT, false);
    }
}
