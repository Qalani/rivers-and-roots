package dev.riversandroots.content;

import dev.riversandroots.RiversAndRoots;
import java.util.List;
import net.minecraft.component.type.AttributeModifierSlot;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ShovelItem;
import net.minecraft.item.ToolMaterials;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** Normal shovel mining and drops, with an equipment-scoped underwater work bonus. */
public final class RiverbedSpadeItem extends ShovelItem {
    public RiverbedSpadeItem(Settings settings) {
        super(
                ToolMaterials.DIAMOND,
                settings.attributeModifiers(createAttributeModifiers(ToolMaterials.DIAMOND, 1.5F, -3.0F)
                        .with(
                                EntityAttributes.PLAYER_SUBMERGED_MINING_SPEED,
                                new EntityAttributeModifier(
                                        RiversAndRoots.id("riverbed_work"),
                                        .8,
                                        EntityAttributeModifier.Operation.ADD_VALUE),
                                AttributeModifierSlot.MAINHAND)));
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable("item.riversandroots.riverbed_spade.tip").formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("item.riversandroots.riverbed_spade.repair_tip")
                .formatted(Formatting.GRAY));
    }
}
