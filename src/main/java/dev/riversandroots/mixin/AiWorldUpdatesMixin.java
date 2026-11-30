package dev.riversandroots.mixin;

import dev.riversandroots.performance.AiPerformance;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Observe successful changes after vanilla/performance mods apply them; never replace their logic. */
@Mixin(World.class)
public abstract class AiWorldUpdatesMixin {
    @Inject(
            method = "setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;II)Z",
            at = @At("RETURN"))
    private void riversandroots$invalidateAi(
            BlockPos pos, BlockState state, int flags, int depth, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && (Object) this instanceof ServerWorld world)
            AiPerformance.blockChanged(world, pos);
    }
}
