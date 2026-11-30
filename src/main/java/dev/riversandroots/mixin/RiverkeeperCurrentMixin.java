package dev.riversandroots.mixin;

import dev.riversandroots.content.RiverkeeperEquipment;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.fluid.Fluid;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Bracing affects water-current acceleration only, never player travel or lava movement. */
@Mixin(Entity.class)
public abstract class RiverkeeperCurrentMixin {
    @ModifyVariable(method = "updateMovementInFluid", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double riversandroots$braceWater(double speed, TagKey<Fluid> fluid, double originalSpeed) {
        return fluid.equals(FluidTags.WATER)
                        && (Object) this instanceof LivingEntity living
                        && RiverkeeperEquipment.bracesCurrent(living)
                ? 0.0
                : speed;
    }
}
