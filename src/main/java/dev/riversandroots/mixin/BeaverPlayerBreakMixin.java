package dev.riversandroots.mixin;

import dev.riversandroots.beaver.engineering.BeaverEngineering;
import net.minecraft.server.network.ServerPlayerInteractionManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerInteractionManager.class)
public abstract class BeaverPlayerBreakMixin {
    @Shadow
    protected ServerWorld world;

    @Inject(method = "tryBreakBlock", at = @At("RETURN"))
    private void forgetRemovedPlacement(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()) BeaverEngineering.recordPlayerBreak(world, pos);
    }
}
