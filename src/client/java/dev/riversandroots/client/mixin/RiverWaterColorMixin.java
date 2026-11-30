package dev.riversandroots.client.mixin;

import dev.riversandroots.client.HabitatVisualEffects;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla and Fabric's default water handler both obtain their biome colour here. */
@Mixin(BiomeColors.class)
public abstract class RiverWaterColorMixin {
    @Inject(method = "getWaterColor", at = @At("RETURN"), cancellable = true)
    private static void riversandroots$riverCondition(
            BlockRenderView view, BlockPos pos, CallbackInfoReturnable<Integer> info) {
        info.setReturnValue(HabitatVisualEffects.waterColor(view, pos, info.getReturnValueI()));
    }
}
