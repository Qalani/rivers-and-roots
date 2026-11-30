package dev.riversandroots.riverkeeper;

import dev.riversandroots.RiversAndRoots;
import java.util.List;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** A small, dyeable boat decoration. Its stack is owned by the hull, separately from the catch. */
public final class RiverkeeperPennants {
    public static final int DEFAULT_COLOR = 0x4D7464;
    public static final Item BOAT_PENNANT = Registry.register(
            Registries.ITEM, RiversAndRoots.id("riverkeeper_boat_pennant"), new Item(new Item.Settings().maxCount(16)) {
                @Override
                public void appendTooltip(
                        ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
                    tooltip.add(
                            Text.translatable(getTranslationKey() + ".tooltip").formatted(Formatting.GRAY));
                    tooltip.add(
                            Text.translatable(getTranslationKey() + ".dye_hint").formatted(Formatting.DARK_GREEN));
                }
            });

    private RiverkeeperPennants() {}

    public static void register() {}

    /** No default dye component: the first dye gives its own colour rather than mixing with green. */
    public static int color(ItemStack stack) {
        return DyedColorComponent.getColor(stack, DEFAULT_COLOR) & 0xFFFFFF;
    }
}
