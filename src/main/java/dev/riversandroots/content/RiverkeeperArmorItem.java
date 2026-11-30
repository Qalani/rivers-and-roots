package dev.riversandroots.content;

import dev.riversandroots.RiversAndRoots;
import java.util.List;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifierSlot;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ArmorMaterials;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** Leather protection, durable field clothing and equipment-scoped river utilities. */
public final class RiverkeeperArmorItem extends ArmorItem {
    public RiverkeeperArmorItem(Type type, Settings settings) {
        super(
                ArmorMaterials.LEATHER,
                type,
                settings.maxDamage(type.getMaxDamage(20))
                        .component(DataComponentTypes.DYED_COLOR, new DyedColorComponent(0x4D7464, false)));
    }

    @Override
    public AttributeModifiersComponent getAttributeModifiers() {
        var attributes = super.getAttributeModifiers();
        return type == Type.HELMET
                ? attributes.with(
                        EntityAttributes.GENERIC_OXYGEN_BONUS,
                        new EntityAttributeModifier(
                                RiversAndRoots.id("riverkeeper_air"), 2.0, EntityAttributeModifier.Operation.ADD_VALUE),
                        AttributeModifierSlot.HEAD)
                : attributes;
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        tooltip.add(Text.translatable(getTranslationKey() + ".tip").formatted(Formatting.GRAY));
        tooltip.add(Text.translatable("item.riversandroots.riverkeeper_set.tip").formatted(Formatting.DARK_GREEN));
        tooltip.add(
                Text.translatable("item.riversandroots.riverkeeper_set.repair").formatted(Formatting.GRAY));
    }
}
