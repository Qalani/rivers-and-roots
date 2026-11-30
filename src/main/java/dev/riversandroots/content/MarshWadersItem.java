package dev.riversandroots.content;

import java.util.List;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ArmorMaterials;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** Sturdy leather boots; restoration reward stacks carry native Depth Strider III. */
public final class MarshWadersItem extends ArmorItem {
    public MarshWadersItem(Settings settings) {
        super(
                ArmorMaterials.LEATHER,
                Type.BOOTS,
                settings.maxDamage(260)
                        .component(DataComponentTypes.DYED_COLOR, new DyedColorComponent(0x4D7464, false)));
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("item.riversandroots.waders.tip").formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("item.riversandroots.waders.repair_tip").formatted(Formatting.GRAY));
    }
}
