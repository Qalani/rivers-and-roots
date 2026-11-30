package dev.riversandroots.mixin;

import dev.riversandroots.restoration.LiveFieldwork;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Placement, breaking, fluid changes and natural growth all invalidate live field observations. */
@Mixin(World.class)
public abstract class RestorationWorldUpdatesMixin {
    @Inject(
            method = "setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;II)Z",
            at = @At("RETURN"))
    private void riversandroots$fieldChanged(
            BlockPos pos, BlockState state, int flags, int maxUpdateDepth, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && (Object) this instanceof ServerWorld world)
            LiveFieldwork.blockChanged(world, pos);
    }
}
